"""ELM327 TCP emulator backed by virtual CAN + ISO-TP ECUs (ecu_sim.py).

Listens on 127.0.0.1:35000 by default and starts EcuFleet in threads within
the same process (required for python-can virtual bus).
"""

from __future__ import annotations

import argparse
import logging
import re
import socket
import socketserver
import threading
import time
from dataclasses import dataclass
from typing import List, Optional

import can
import isotp

from ecu_sim import (
    DEFAULT_CHANNEL,
    DEFAULT_OBDB_PATH,
    DEFAULT_SCENARIO_PATH,
    EcuFleet,
)

LOG = logging.getLogger("elm_emu")

HEX_RE = re.compile(r"^[0-9A-Fa-f]+$")


@dataclass
class ElmState:
    hdr: str = "7E0"
    rax: Optional[str] = None
    echo: bool = True
    linefeeds: bool = False
    spaces: bool = True
    headers: bool = False
    fc_sh: Optional[str] = None
    fc_sd: Optional[str] = None
    fc_sm: int = 0
    timeout_s: float = 1.0

    def reset(self) -> None:
        self.hdr = "7E0"
        self.rax = None
        self.echo = True
        self.linefeeds = False
        self.spaces = True
        self.headers = False
        self.fc_sh = None
        self.fc_sd = None
        self.fc_sm = 0
        self.timeout_s = 1.0

    def target_ids(self) -> tuple[int, int]:
        tx_id = int(self.hdr, 16)
        rx_id = int(self.rax, 16) if self.rax else tx_id + 8
        return tx_id, rx_id


def format_elm_payload(
    resp: bytes,
    rx_id: int,
    *,
    spaces: bool = True,
    headers: bool = False,
) -> List[str]:
    """Format UDS response bytes as ELM327 lines (single-frame or multi-frame)."""
    sep = " " if spaces else ""

    if len(resp) <= 7:
        body = sep.join(f"{b:02X}" for b in resp)
        if headers:
            prefix = f"{rx_id:03X}{sep}{len(resp):02X}{sep}"
            return [prefix + body]
        return [body]

    lines: List[str] = []
    if headers:
        ff_pci_hi = 0x10 | ((len(resp) >> 8) & 0x0F)
        ff_pci_lo = len(resp) & 0xFF
        first_chunk = resp[:6]
        lines.append(
            f"{rx_id:03X}{sep}{ff_pci_hi:02X}{sep}{ff_pci_lo:02X}{sep}"
            + sep.join(f"{b:02X}" for b in first_chunk)
        )
        seq = 1
        offset = 6
        while offset < len(resp):
            chunk = resp[offset : offset + 7]
            cf_pci = 0x20 | (seq & 0x0F)
            lines.append(
                f"{rx_id:03X}{sep}{cf_pci:02X}{sep}"
                + sep.join(f"{b:02X}" for b in chunk)
            )
            seq += 1
            offset += 7
        return lines

    # Standard ELM327 ATH0 ISO-TP multi-frame format:
    # 00F
    # 0: 62 B0 02 ...
    # 1: ...
    lines.append(f"{len(resp):03X}")
    first_chunk = resp[:6]
    lines.append(f"0:{sep}" + sep.join(f"{b:02X}" for b in first_chunk))
    seq = 1
    offset = 6
    while offset < len(resp):
        chunk = resp[offset : offset + 7]
        lines.append(f"{seq & 0x0F:X}:{sep}" + sep.join(f"{b:02X}" for b in chunk))
        seq += 1
        offset += 7
    return lines


def parse_elm_response(text: str) -> Optional[bytes]:
    """Reassemble an ELM327 ATH0 single-frame or multi-frame response into raw UDS bytes."""
    raw_lines = [ln.strip() for ln in text.replace("\r", "\n").split("\n")]
    lines = [ln for ln in raw_lines if ln and ln != ">"]
    if not lines:
        return None
    if any("NO DATA" in ln.upper() for ln in lines):
        return None

    # Multi-frame format ("0: ..." / "1: ...")
    mf_lines = [ln for ln in lines if re.match(r"^[0-9A-Fa-f]:", ln)]
    if mf_lines:
        expected_len: Optional[int] = None
        for ln in lines:
            if re.match(r"^[0-9A-Fa-f]{3}$", ln):
                expected_len = int(ln, 16)
                break
        buf = bytearray()
        for ln in mf_lines:
            hex_part = ln.split(":", 1)[1].replace(" ", "")
            if hex_part and HEX_RE.match(hex_part) and len(hex_part) % 2 == 0:
                buf.extend(bytes.fromhex(hex_part))
        if expected_len is not None and len(buf) >= expected_len:
            return bytes(buf[:expected_len])
        return bytes(buf)

    # Single-frame format
    for ln in lines:
        compact = ln.replace(" ", "")
        if compact and HEX_RE.match(compact) and len(compact) % 2 == 0:
            return bytes.fromhex(compact)
    return None


# --- Mode 01 (SAE J1979) giả lập xe đang chạy: số biến thiên theo thời gian (dùng khi chụp giả lập) ---
import math as _m, time as _t
_T0 = _t.time()
_MODE01_PIDS = [0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1F, 0x2F, 0x33, 0x42, 0x46, 0x5C, 0x5E]


def _mode01_mask(base: int) -> bytes:
    bits = 0
    for p in _MODE01_PIDS + [0x20, 0x40]:
        if base < p <= base + 0x20:
            bits |= 1 << (32 - (p - base))
    return bits.to_bytes(4, "big")


def mode01_response(pid: int) -> Optional[bytes]:
    t = _t.time() - _T0
    kmh = max(0.0, 32 + 14 * _m.sin(t / 9.0))
    rpm = 750 + kmh * 32 + 120 * _m.sin(t / 2.3)
    if pid in (0x00, 0x20, 0x40):
        return bytes([0x41, pid]) + _mode01_mask(pid)
    vals = {
        0x04: [int(40 * 255 / 100)],
        0x05: [84 + 40],
        0x0B: [45],
        0x0C: list(int(rpm * 4).to_bytes(2, "big")),
        0x0D: [int(kmh)],
        0x0F: [40 + 40],
        0x10: list(int(800 + kmh * 12).to_bytes(2, "big")),
        0x11: [int(18 * 255 / 100)],
        0x1F: list(int(t).to_bytes(2, "big")),
        0x2F: [int(47 * 255 / 100)],
        0x33: [101],
        0x42: list(14000 .to_bytes(2, "big")),
        0x46: [34 + 40],
        0x5C: [90 + 40],
        0x5E: list(int((1.2 + kmh / 25.0) * 20).to_bytes(2, "big")),
    }
    v = vals.get(pid)
    return None if v is None else bytes([0x41, pid] + v)


class ElmCommandProcessor:
    """Handles ELM327 AT commands and ISO-TP hex requests for a single client."""

    def __init__(self, channel: str = DEFAULT_CHANNEL) -> None:
        self.channel = channel
        self.state = ElmState()

    def process_line(self, raw_line: str) -> str:
        cmd = raw_line.strip()
        eol = "\r\n" if self.state.linefeeds else "\r"
        echo_prefix = f"{cmd}{eol}" if (self.state.echo and cmd) else ""

        if not cmd:
            return f"{eol}>"

        upper = cmd.upper()
        compact = upper.replace(" ", "")

        if compact.startswith("AT"):
            reply_lines = self._handle_at(compact)
        else:
            reply_lines = self._handle_hex(compact)

        eol = "\r\n" if self.state.linefeeds else "\r"
        body = eol.join(reply_lines)
        return f"{echo_prefix}{body}{eol}{eol}>"

    def _handle_at(self, compact: str) -> List[str]:
        if compact == "ATZ":
            self.state.reset()
            return ["ELM327 v1.5"]
        if compact in ("ATI", "ATWS"):
            return ["ELM327 v1.5"]
        if compact == "ATE0":
            self.state.echo = False
            return ["OK"]
        if compact == "ATE1":
            self.state.echo = True
            return ["OK"]
        if compact == "ATL0":
            self.state.linefeeds = False
            return ["OK"]
        if compact == "ATL1":
            self.state.linefeeds = True
            return ["OK"]
        if compact == "ATS0":
            self.state.spaces = False
            return ["OK"]
        if compact == "ATS1":
            self.state.spaces = True
            return ["OK"]
        if compact == "ATH0":
            self.state.headers = False
            return ["OK"]
        if compact == "ATH1":
            self.state.headers = True
            return ["OK"]
        if compact.startswith("ATSH"):
            arg = compact[4:]
            if arg and HEX_RE.match(arg):
                self.state.hdr = arg.zfill(3)[-3:]
                self.state.rax = None
                return ["OK"]
            return ["?"]
        if compact.startswith("ATCRA"):
            arg = compact[5:]
            if not arg:
                self.state.rax = None
                return ["OK"]
            if HEX_RE.match(arg):
                self.state.rax = arg.zfill(3)[-3:]
                return ["OK"]
            return ["?"]
        if compact.startswith("ATFCSH"):
            arg = compact[6:]
            if arg and HEX_RE.match(arg):
                self.state.fc_sh = arg.zfill(3)[-3:]
                return ["OK"]
            return ["?"]
        if compact.startswith("ATFCSD"):
            arg = compact[6:]
            if arg and HEX_RE.match(arg):
                self.state.fc_sd = arg
                return ["OK"]
            return ["?"]
        if compact.startswith("ATFCSM"):
            arg = compact[6:]
            if arg and HEX_RE.match(arg):
                self.state.fc_sm = int(arg, 16)
                return ["OK"]
            return ["?"]
        if compact.startswith("ATST"):
            arg = compact[4:]
            if arg and HEX_RE.match(arg):
                # ELM327 ATST unit is ~4 ms; keep a reasonable floor for virtual bus
                ms = int(arg, 16) * 4
                self.state.timeout_s = max(0.3, ms / 1000.0)
                return ["OK"]
            return ["OK"]
        if (
            compact.startswith("ATSP")
            or compact.startswith("ATAT")
            or compact.startswith("ATCAF")
            or compact in ("ATDPN", "ATDP", "ATAL", "ATD", "ATPC", "ATBI", "ATCEA")
        ):
            return ["OK"]
        return ["OK"]

    def _handle_hex(self, compact: str) -> List[str]:
        if not HEX_RE.match(compact) or len(compact) % 2 != 0:
            return ["?"]

        req = bytes.fromhex(compact)
        tx_id, rx_id = self.state.target_ids()
        if req[:1] == b"\x01" and len(req) >= 2:
            r01 = mode01_response(req[1])
            if r01 is None:
                return ["NO DATA"]
            return format_elm_payload(r01, 0x7E8, spaces=self.state.spaces, headers=self.state.headers)
        resp = self._isotp_exchange(tx_id, rx_id, req, self.state.timeout_s)
        if resp is None:
            return ["NO DATA"]
        return format_elm_payload(
            resp,
            rx_id,
            spaces=self.state.spaces,
            headers=self.state.headers,
        )

    def _isotp_exchange(
        self,
        tx_id: int,
        rx_id: int,
        req: bytes,
        timeout_s: float,
    ) -> Optional[bytes]:
        if not (0 <= tx_id <= 0x7FF and 0 <= rx_id <= 0x7FF):
            return None
        with can.Bus(interface="virtual", channel=self.channel) as bus:
            addr = isotp.Address(
                isotp.AddressingMode.Normal_11bits,
                txid=tx_id,
                rxid=rx_id,
            )
            params = {
                "stmin": 0,
                "blocksize": 0,
                "tx_padding": 0x00,
                "tx_data_length": 8,
            }
            stack = isotp.CanStack(bus=bus, address=addr, params=params)
            stack.send(req)
            deadline = time.monotonic() + timeout_s
            while time.monotonic() < deadline:
                stack.process()
                if stack.available():
                    data = stack.recv()
                    if data is not None:
                        return bytes(data)
                time.sleep(0.002)
            return None


class _ElmTcpHandler(socketserver.BaseRequestHandler):
    def handle(self) -> None:
        server: ElmTcpServer = self.server  # type: ignore[assignment]
        proc = ElmCommandProcessor(channel=server.channel)
        buf = bytearray()
        self.request.settimeout(0.5)

        while not server.stop_event.is_set():
            try:
                chunk = self.request.recv(1024)
            except socket.timeout:
                continue
            except OSError:
                break
            if not chunk:
                break
            buf.extend(chunk)
            while True:
                idx_r = buf.find(b"\r")
                idx_n = buf.find(b"\n")
                idxs = [i for i in (idx_r, idx_n) if i != -1]
                if not idxs:
                    break
                cut = min(idxs)
                line_bytes = bytes(buf[:cut])
                # Skip trailing \n after \r
                next_pos = cut + 1
                if cut == idx_r and next_pos < len(buf) and buf[next_pos] == 0x0A:
                    next_pos += 1
                del buf[:next_pos]

                line = line_bytes.decode("ascii", errors="ignore")
                reply = proc.process_line(line)
                try:
                    self.request.sendall(reply.encode("ascii"))
                except OSError:
                    return


class ElmTcpServer(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], channel: str) -> None:
        self.channel = channel
        self.stop_event = threading.Event()
        super().__init__(server_address, _ElmTcpHandler)


class ElmEmulator:
    """Runs EcuFleet + ElmTcpServer together in the same process."""

    def __init__(
        self,
        host: str = "127.0.0.1",
        port: int = 35000,
        obdb_path=DEFAULT_OBDB_PATH,
        scenario_path=DEFAULT_SCENARIO_PATH,
        channel: str = DEFAULT_CHANNEL,
    ) -> None:
        self.host = host
        self.port = port
        self.channel = channel
        self.fleet = EcuFleet(
            obdb_path=obdb_path,
            scenario_path=scenario_path,
            channel=channel,
        )
        self.server: Optional[ElmTcpServer] = None
        self._server_thread: Optional[threading.Thread] = None

    def start(self) -> tuple[str, int]:
        self.fleet.start()
        self.server = ElmTcpServer((self.host, self.port), channel=self.channel)
        actual_host, actual_port = self.server.server_address[:2]
        self.port = int(actual_port)
        self._server_thread = threading.Thread(
            target=self.server.serve_forever,
            kwargs={"poll_interval": 0.1},
            name="elm-tcp-server",
            daemon=True,
        )
        self._server_thread.start()
        return str(actual_host), self.port

    def stop(self) -> None:
        if self.server is not None:
            self.server.stop_event.set()
            self.server.shutdown()
            self.server.server_close()
            self.server = None
        if self._server_thread is not None:
            self._server_thread.join(timeout=1.5)
            self._server_thread = None
        self.fleet.stop()


def main() -> None:
    parser = argparse.ArgumentParser(
        description="ELM327 TCP emulator + Kia Seltos virtual ECUs"
    )
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=35000)
    parser.add_argument("--obdb", default=str(DEFAULT_OBDB_PATH))
    parser.add_argument("--scenario", default=str(DEFAULT_SCENARIO_PATH))
    parser.add_argument("--channel", default=DEFAULT_CHANNEL)
    args = parser.parse_args()

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(name)s %(message)s")
    emu = ElmEmulator(
        host=args.host,
        port=args.port,
        obdb_path=args.obdb,
        scenario_path=args.scenario,
        channel=args.channel,
    )
    host, port = emu.start()
    print(
        f"ELM327 mock listening on {host}:{port} "
        f"({len(emu.fleet.ecus)} virtual ECUs on channel '{args.channel}')",
        flush=True,
    )
    try:
        while True:
            time.sleep(0.5)
    except KeyboardInterrupt:
        print("\nStopping ELM327 mock...", flush=True)
    finally:
        emu.stop()


if __name__ == "__main__":
    main()
