"""Virtual CAN + ISO-TP ECU simulator for Kia Seltos OBDb JSON.

Each (hdr -> rax) pair in the OBDb JSON runs as an ECU thread on the same
python-can virtual bus (channel='obdb') inside the current process.
"""

from __future__ import annotations

import json
import logging
import os
import threading
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple, Union

import can
import isotp

LOG = logging.getLogger("ecu_sim")

DEFAULT_OBDB_PATH = (
    Path(__file__).resolve().parents[2] / "assets" / "obdb" / "kia_seltos.json"
)
DEFAULT_SCENARIO_PATH = Path(__file__).resolve().parent / "scenario.json"
DEFAULT_CHANNEL = "obdb"

# Allowed read-only services (aligned with 02-scope.md AC7 / ObdParse.isAllowedCommand)
READ_ONLY_SVCS = {0x22, 0x21, 0x19, 0x01, 0x09, 0x03}


def is_allowed_request(req: bytes) -> bool:
    """Return True iff the raw UDS/OBD request is in the read-only whitelist."""
    if not req:
        return False
    svc = req[0]
    if svc in READ_ONLY_SVCS:
        return True
    if svc == 0x10:
        return len(req) >= 2 and req[1] == 0x01
    if svc == 0x3E:
        return len(req) >= 2 and req[1] in (0x00, 0x80)
    return False


def _extract_raw_unsigned(fmt: Dict[str, Any], payload: bytes) -> Optional[int]:
    bix = int(fmt.get("bix", 0))
    bit_len = int(fmt.get("len", 8))
    if bit_len <= 0 or bix < 0 or bix + bit_len > len(payload) * 8:
        return None

    if fmt.get("blsb") and (bix % 8 == 0) and (bit_len % 8 == 0):
        start = bix // 8
        n_bytes = bit_len // 8
        return int.from_bytes(payload[start : start + n_bytes], byteorder="little", signed=False)

    raw_u = 0
    for i in range(bit_len):
        pos = bix + i
        byte_idx = pos // 8
        bit_in_byte = 7 - (pos % 8)
        bit = (payload[byte_idx] >> bit_in_byte) & 1
        raw_u = (raw_u << 1) | bit
    return raw_u


def decode_signal(fmt: Dict[str, Any], payload: bytes) -> Optional[Union[float, str]]:
    """Decode a signal from UDS payload (bytes AFTER 62+DID or 61+LID) per OBDb spec.

    Returns None if out of bounds, nullmin/nullmax hit, or outside [min, max].
    For `map` signals, returns the mapped string value (e.g. '3V+').
    """
    raw_u = _extract_raw_unsigned(fmt, payload)
    if raw_u is None:
        return None

    bit_len = int(fmt.get("len", 8))
    if fmt.get("sign") and (raw_u & (1 << (bit_len - 1))):
        raw = raw_u - (1 << bit_len)
    else:
        raw = raw_u

    if "map" in fmt and isinstance(fmt["map"], dict):
        entry = fmt["map"].get(str(raw))
        if entry is None:
            return None
        if isinstance(entry, dict):
            return entry.get("value")
        return str(entry)

    mul = float(fmt.get("mul", 1.0))
    div = float(fmt.get("div", 1.0))
    add = float(fmt.get("add", 0.0))
    val = (raw * mul / div) + add

    eps = 1e-9
    nullmin = fmt.get("nullmin")
    if nullmin is not None and val <= float(nullmin) + eps:
        return None
    nullmax = fmt.get("nullmax")
    if nullmax is not None and val >= float(nullmax) - eps:
        return None
    min_v = fmt.get("min")
    if min_v is not None and val < float(min_v) - eps:
        return None
    max_v = fmt.get("max")
    if max_v is not None and val > float(max_v) + eps:
        return None
    return val


def encode_signal(fmt: Dict[str, Any], value: Any, payload: bytearray) -> None:
    """Reverse-encode a scenario value into `payload` (in-place) per OBDb fmt."""
    bix = int(fmt.get("bix", 0))
    bit_len = int(fmt.get("len", 8))
    if bit_len <= 0 or bix < 0:
        return

    needed_bytes = (bix + bit_len + 7) // 8
    if len(payload) < needed_bytes:
        payload.extend(b"\x00" * (needed_bytes - len(payload)))

    if "map" in fmt and isinstance(fmt["map"], dict):
        raw: Optional[int] = None
        if isinstance(value, (int, float)):
            raw = int(round(value))
        else:
            s_val = str(value)
            for k, entry in fmt["map"].items():
                if k == s_val:
                    raw = int(k)
                    break
                if isinstance(entry, dict) and entry.get("value") == s_val:
                    raw = int(k)
                    break
        if raw is None:
            return
    else:
        mul = float(fmt.get("mul", 1.0))
        div = float(fmt.get("div", 1.0))
        add = float(fmt.get("add", 0.0))
        raw = int(round((float(value) - add) * div / mul))

    if fmt.get("sign"):
        lo = -(1 << (bit_len - 1))
        hi = (1 << (bit_len - 1)) - 1
        raw = max(lo, min(hi, raw))
        raw_u = raw & ((1 << bit_len) - 1)
    else:
        hi = (1 << bit_len) - 1
        raw_u = max(0, min(hi, raw))

    if fmt.get("blsb") and (bix % 8 == 0) and (bit_len % 8 == 0):
        start = bix // 8
        n_bytes = bit_len // 8
        payload[start : start + n_bytes] = raw_u.to_bytes(n_bytes, byteorder="little", signed=False)
        return

    for i in range(bit_len):
        bit = (raw_u >> (bit_len - 1 - i)) & 1
        pos = bix + i
        byte_idx = pos // 8
        bit_in_byte = 7 - (pos % 8)
        if bit:
            payload[byte_idx] |= 1 << bit_in_byte
        else:
            payload[byte_idx] &= ~(1 << bit_in_byte)


def _parse_bix_key(key: Union[str, int]) -> int:
    if isinstance(key, int):
        return key
    s = str(key).strip().lower()
    if s.startswith("bix"):
        s = s[3:]
    return int(s)


def _apply_raw_overrides(
    payload: bytearray,
    overrides: Dict[Any, Any],
) -> None:
    """Apply raw_override entries {bix_key: hex_str_or_int} onto payload."""
    for bix_key, raw_val in overrides.items():
        bix = _parse_bix_key(bix_key)
        if isinstance(raw_val, int):
            raw_bytes = bytes([raw_val & 0xFF])
        elif isinstance(raw_val, (bytes, bytearray)):
            raw_bytes = bytes(raw_val)
        elif isinstance(raw_val, str):
            s = raw_val.strip().lower()
            if s.startswith("0x"):
                s = s[2:]
            s = s.replace(" ", "")
            if len(s) % 2 == 1:
                s = "0" + s
            raw_bytes = bytes.fromhex(s)
        else:
            continue

        bit_len = len(raw_bytes) * 8
        needed = (bix + bit_len + 7) // 8
        if len(payload) < needed:
            payload.extend(b"\x00" * (needed - len(payload)))

        if bix % 8 == 0:
            start = bix // 8
            payload[start : start + len(raw_bytes)] = raw_bytes
        else:
            raw_u = int.from_bytes(raw_bytes, byteorder="big", signed=False)
            for i in range(bit_len):
                bit = (raw_u >> (bit_len - 1 - i)) & 1
                pos = bix + i
                byte_idx = pos // 8
                bit_in_byte = 7 - (pos % 8)
                if bit:
                    payload[byte_idx] |= 1 << bit_in_byte
                else:
                    payload[byte_idx] &= ~(1 << bit_in_byte)


def _normalize_override_key(key: str) -> Tuple[str, Optional[str], str]:
    """Parse override key like '7C6:22B002', '7C6 B002', '7C6:22:B002' -> (hdr, svc|None, did)."""
    cleaned = key.strip().upper().replace(":", " ")
    parts = [p for p in cleaned.split() if p]
    if len(parts) == 2:
        hdr, cmd_hex = parts
        if len(cmd_hex) == 6 and cmd_hex[:2] in ("22",):
            return hdr, "22", cmd_hex[2:]
        if len(cmd_hex) == 4 and cmd_hex[:2] in ("21",):
            return hdr, "21", cmd_hex[2:]
        return hdr, None, cmd_hex
    if len(parts) >= 3:
        return parts[0], parts[1], parts[2]
    return cleaned, None, ""


class VirtualEcu:
    """Single virtual ECU responding to UDS over ISO-TP on python-can virtual bus."""

    def __init__(
        self,
        hdr: str,
        rax: str,
        commands: Dict[Tuple[int, bytes], Dict[str, Any]],
        fleet: "EcuFleet",
        channel: str = DEFAULT_CHANNEL,
    ) -> None:
        self.hdr = hdr.upper()
        self.rax = rax.upper()
        self.rx_id = int(self.hdr, 16)
        self.tx_id = int(self.rax, 16)
        self.commands = commands
        self.fleet = fleet
        self.channel = channel

        self._stop = threading.Event()
        self._thread: Optional[threading.Thread] = None
        self._bus: Optional[can.BusABC] = None
        self._stack: Optional[isotp.CanStack] = None

    def start(self) -> None:
        self._bus = can.Bus(interface="virtual", channel=self.channel)
        addr = isotp.Address(
            isotp.AddressingMode.Normal_11bits,
            rxid=self.rx_id,
            txid=self.tx_id,
        )
        params = {
            "stmin": 0,
            "blocksize": 0,
            "tx_padding": 0x00,
            "tx_data_length": 8,
        }
        self._stack = isotp.CanStack(bus=self._bus, address=addr, params=params)
        self._thread = threading.Thread(
            target=self._run,
            name=f"ecu-{self.hdr}-{self.rax}",
            daemon=True,
        )
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=1.5)
            self._thread = None
        if self._bus is not None:
            try:
                self._bus.shutdown()
            except Exception:
                pass
            self._bus = None

    def _run(self) -> None:
        assert self._stack is not None
        while not self._stop.is_set():
            try:
                self._stack.process()
                while self._stack.available():
                    req = self._stack.recv()
                    if req:
                        resp = self.handle_request(bytes(req))
                        if resp is not None:
                            self._stack.send(resp)
            except Exception as exc:
                LOG.debug("ECU %s->%s error: %s", self.hdr, self.rax, exc)
            time.sleep(0.002)

    def _build_payload(self, svc: int, did_bytes: bytes, cmd_entry: Dict[str, Any]) -> bytes:
        signals = cmd_entry.get("signals", [])
        max_bit = 8
        for sig in signals:
            fmt = sig.get("fmt", {})
            end_bit = int(fmt.get("bix", 0)) + int(fmt.get("len", 8))
            if end_bit > max_bit:
                max_bit = end_bit
        payload = bytearray((max_bit + 7) // 8)

        sig_values = self.fleet.get_signal_values()
        for sig in signals:
            sid = sig.get("id")
            if sid in sig_values and sig_values[sid] is not None:
                encode_signal(sig.get("fmt", {}), sig_values[sid], payload)

        svc_hex = f"{svc:02X}"
        did_hex = did_bytes.hex().upper()
        overrides = self.fleet.get_overrides_for(self.hdr, svc_hex, did_hex)
        if overrides:
            _apply_raw_overrides(payload, overrides)

        return bytes(payload)

    def handle_request(self, req: bytes) -> Optional[bytes]:
        if not req:
            return None
        svc = req[0]

        if not is_allowed_request(req):
            self.fleet.record_forbidden(self.hdr, self.rax, req)
            return bytes([0x7F, svc, 0x11])

        # 3E 00 -> 7E 00; 3E 80 -> suppress positive response
        if svc == 0x3E:
            if len(req) >= 2 and req[1] == 0x80:
                return None
            return bytes([0x7E, 0x00])

        # 10 01 -> 50 01 00 32 01 F4
        if svc == 0x10:
            return bytes([0x50, 0x01, 0x00, 0x32, 0x01, 0xF4])

        # 19 02 [mask] -> 59 02 FF (no DTCs)
        if svc == 0x19:
            sub = req[1] if len(req) >= 2 else 0x02
            if sub == 0x02:
                return bytes([0x59, 0x02, 0xFF])
            if sub == 0x01:
                return bytes([0x59, 0x01, 0xFF, 0x00, 0x00, 0x00])
            return bytes([0x59, sub, 0xFF])

        # 22 <DID 2 bytes>
        if svc == 0x22:
            if len(req) < 3:
                return bytes([0x7F, 0x22, 0x13])
            did = req[1:3]
            cmd_entry = self.commands.get((0x22, did))
            if cmd_entry is None:
                return bytes([0x7F, 0x22, 0x31])
            payload = self._build_payload(0x22, did, cmd_entry)
            return bytes([0x62]) + did + payload

        # 21 <LID 1 byte>
        if svc == 0x21:
            if len(req) < 2:
                return bytes([0x7F, 0x21, 0x13])
            lid = req[1:2]
            cmd_entry = self.commands.get((0x21, lid))
            if cmd_entry is None:
                return bytes([0x7F, 0x21, 0x31])
            payload = self._build_payload(0x21, lid, cmd_entry)
            return bytes([0x61]) + lid + payload

        # Standard OBD-II read-only modes (01, 03, 09)
        if svc == 0x03:
            return bytes([0x43, 0x00])
        if svc == 0x01:
            pid = req[1] if len(req) >= 2 else 0x00
            if pid == 0x00:
                return bytes([0x41, 0x00, 0xBE, 0x3E, 0xB8, 0x13])
            return bytes([0x7F, 0x01, 0x31])
        if svc == 0x09:
            return bytes([0x7F, 0x09, 0x31])

        return bytes([0x7F, svc, 0x11])


class EcuFleet:
    """Manages all virtual ECUs parsed from an OBDb JSON file."""

    def __init__(
        self,
        obdb_path: Union[str, os.PathLike] = DEFAULT_OBDB_PATH,
        scenario_path: Optional[Union[str, os.PathLike]] = DEFAULT_SCENARIO_PATH,
        channel: str = DEFAULT_CHANNEL,
    ) -> None:
        self.obdb_path = Path(obdb_path)
        self.scenario_path = Path(scenario_path) if scenario_path else None
        self.channel = channel

        self._lock = threading.Lock()
        self._signal_values: Dict[str, Any] = {}
        self._raw_overrides: Dict[str, Dict[Any, Any]] = {}
        self.forbidden_seen: List[Dict[str, str]] = []

        self.obdb_data: Dict[str, Any] = {}
        self.ecus: Dict[Tuple[str, str], VirtualEcu] = {}

        self._load_obdb()
        if self.scenario_path and self.scenario_path.exists():
            self.load_scenario(self.scenario_path)

    def _load_obdb(self) -> None:
        with self.obdb_path.open("r", encoding="utf-8") as f:
            self.obdb_data = json.load(f)

        grouped: Dict[Tuple[str, str], Dict[Tuple[int, bytes], Dict[str, Any]]] = {}
        for cmd in self.obdb_data.get("commands", []):
            hdr = str(cmd.get("hdr", "")).upper()
            if not hdr:
                continue
            rax_raw = cmd.get("rax")
            rax = str(rax_raw).upper() if rax_raw else f"{int(hdr, 16) + 8:03X}"

            cmd_obj = cmd.get("cmd", {})
            if not isinstance(cmd_obj, dict) or not cmd_obj:
                continue

            ecu_cmds = grouped.setdefault((hdr, rax), {})
            for svc_hex, did_hex in cmd_obj.items():
                svc = int(str(svc_hex), 16)
                did_bytes = bytes.fromhex(str(did_hex))
                ecu_cmds[(svc, did_bytes)] = cmd

        for (hdr, rax), cmds in grouped.items():
            self.ecus[(hdr, rax)] = VirtualEcu(
                hdr=hdr,
                rax=rax,
                commands=cmds,
                fleet=self,
                channel=self.channel,
            )

    def load_scenario(self, path: Union[str, os.PathLike]) -> None:
        with Path(path).open("r", encoding="utf-8") as f:
            data = json.load(f)
        with self._lock:
            self._signal_values = dict(data.get("signals", {}))
            self._raw_overrides = {
                str(k): dict(v)
                for k, v in data.get("raw_override", {}).items()
                if isinstance(v, dict)
            }

    def set_signal(self, signal_id: str, value: Any) -> None:
        with self._lock:
            self._signal_values[signal_id] = value

    def get_signal_values(self) -> Dict[str, Any]:
        with self._lock:
            return dict(self._signal_values)

    def set_raw_override(self, cmd_key: str, bix: Union[int, str], raw_val: Any) -> None:
        with self._lock:
            self._raw_overrides.setdefault(cmd_key, {})[str(bix)] = raw_val

    def clear_raw_overrides(self) -> None:
        with self._lock:
            self._raw_overrides.clear()

    def get_overrides_for(self, hdr: str, svc_hex: str, did_hex: str) -> Dict[Any, Any]:
        merged: Dict[Any, Any] = {}
        with self._lock:
            for key, mapping in self._raw_overrides.items():
                k_hdr, k_svc, k_did = _normalize_override_key(key)
                if k_hdr == hdr and k_did == did_hex and (k_svc is None or k_svc == svc_hex):
                    merged.update(mapping)
        return merged

    def record_forbidden(self, hdr: str, rax: str, req: bytes) -> None:
        with self._lock:
            self.forbidden_seen.append(
                {"hdr": hdr, "rax": rax, "req": req.hex().upper()}
            )

    def clear_forbidden(self) -> None:
        with self._lock:
            self.forbidden_seen.clear()

    def start(self) -> None:
        for ecu in self.ecus.values():
            ecu.start()

    def stop(self) -> None:
        for ecu in self.ecus.values():
            ecu.stop()

    def find_command(self, hdr: str, svc_hex: str, did_hex: str) -> Optional[Dict[str, Any]]:
        hdr_u = hdr.upper()
        svc_i = int(svc_hex, 16)
        did_b = bytes.fromhex(did_hex)
        for (e_hdr, _), ecu in self.ecus.items():
            if e_hdr == hdr_u and (svc_i, did_b) in ecu.commands:
                return ecu.commands[(svc_i, did_b)]
        return None
