"""Pytest suite for virtual CAN + ISO-TP ECU simulator and ELM327 TCP emulator."""

from __future__ import annotations

import json
import socket
from pathlib import Path
from typing import Any, Dict

import pytest

from ecu_sim import DEFAULT_SCENARIO_PATH, decode_signal
from elm_emu import ElmEmulator, parse_elm_response


class ElmTcpClient:
    """Minimal blocking TCP client for ELM327 prompt-delimited sessions."""

    def __init__(self, host: str, port: int, timeout: float = 3.0) -> None:
        self.sock = socket.create_connection((host, port), timeout=timeout)
        self.sock.settimeout(timeout)

    def send(self, cmd: str) -> str:
        self.sock.sendall((cmd + "\r").encode("ascii"))
        chunks = bytearray()
        while True:
            data = self.sock.recv(4096)
            if not data:
                break
            chunks.extend(data)
            if b">" in data:
                break
        return chunks.decode("ascii", errors="ignore")

    def close(self) -> None:
        try:
            self.sock.close()
        except OSError:
            pass


@pytest.fixture(scope="module")
def emulator():
    emu = ElmEmulator(host="127.0.0.1", port=0, channel="obdb_test")
    host, port = emu.start()
    yield emu, host, port
    emu.stop()


@pytest.fixture(scope="module")
def scenario() -> Dict[str, Any]:
    with Path(DEFAULT_SCENARIO_PATH).open("r", encoding="utf-8") as f:
        return json.load(f)


def _decode_cmd_signals(emu: ElmEmulator, hdr: str, svc: str, did: str, raw_resp: bytes) -> Dict[str, Any]:
    cmd = emu.fleet.find_command(hdr, svc, did)
    assert cmd is not None, f"Command {hdr} {svc} {did} not found in OBDb JSON"
    prefix_len = 3 if svc == "22" else 2
    payload = raw_resp[prefix_len:]
    return {
        sig["id"]: decode_signal(sig["fmt"], payload)
        for sig in cmd.get("signals", [])
    }


def test_at_commands_and_7c6_b002_decode(emulator, scenario):
    emu, host, port = emulator
    emu.fleet.clear_forbidden()
    emu.fleet.clear_raw_overrides()

    cli = ElmTcpClient(host, port)
    try:
        assert "ELM327 v1.5" in cli.send("ATZ")
        for at in (
            "ATE0",
            "ATL0",
            "ATS1",
            "ATH0",
            "ATSP6",
            "ATDPN",
            "ATAT1",
            "ATST32",
            "ATSH 7C6",
            "ATCRA 7CE",
            "ATFCSH 7C6",
            "ATFCSD 300000",
            "ATFCSM 1",
        ):
            assert "OK" in cli.send(at), f"AT command failed: {at}"

        raw_text = cli.send("22B002")
        assert "0:" in raw_text and "1:" in raw_text, f"Expected multi-frame ELM output, got: {raw_text!r}"

        uds = parse_elm_response(raw_text)
        assert uds is not None
        assert uds[:3] == bytes.fromhex("62B002")

        decoded = _decode_cmd_signals(emu, "7C6", "22", "B002", uds)
        sigs = scenario["signals"]
        assert decoded["SELTOS_FLI_VOL"] == pytest.approx(sigs["SELTOS_FLI_VOL"], abs=0.01)
        assert decoded["SELTOS_VPWR"] == pytest.approx(sigs["SELTOS_VPWR"], abs=0.1)
        assert decoded["SELTOS_ODO_KM"] == pytest.approx(sigs["SELTOS_ODO_KM"], abs=0.01)
        assert decoded["SELTOS_ODO_MI"] == pytest.approx(sigs["SELTOS_ODO_MI"], abs=0.01)
        assert emu.fleet.forbidden_seen == []
    finally:
        cli.close()


def test_7c6_b002_raw_override_ff_returns_none(emulator):
    emu, host, port = emulator
    emu.fleet.set_raw_override("7C6:22B002", "bix32", "FF")

    cli = ElmTcpClient(host, port)
    try:
        cli.send("ATZ")
        cli.send("ATE0")
        cli.send("ATSH 7C6")
        cli.send("ATCRA 7CE")

        uds = parse_elm_response(cli.send("22B002"))
        assert uds is not None
        assert uds[3 + 4] == 0xFF  # bix 32 = byte 4 of payload after 62 B0 02
        decoded = _decode_cmd_signals(emu, "7C6", "22", "B002", uds)
        assert decoded["SELTOS_FLI_VOL"] is None
        assert emu.fleet.forbidden_seen == []
    finally:
        emu.fleet.clear_raw_overrides()
        cli.close()


def test_7e0_engine_blsb_and_signed(emulator, scenario):
    emu, host, port = emulator
    sigs = scenario["signals"]

    cli = ElmTcpClient(host, port)
    try:
        cli.send("ATZ")
        cli.send("ATE0")
        cli.send("ATSH 7E0")
        cli.send("ATCRA 7E8")

        # 7E0 22 E001: engine battery / intake / oil temp
        uds_e001 = parse_elm_response(cli.send("22E001"))
        assert uds_e001 is not None and uds_e001[:3] == bytes.fromhex("62E001")
        d_e001 = _decode_cmd_signals(emu, "7E0", "22", "E001", uds_e001)
        assert d_e001["SELTOS_BATTERY_V"] == pytest.approx(sigs["SELTOS_BATTERY_V"], abs=0.1)
        assert d_e001["SELTOS_BATTERY_SOC"] == pytest.approx(sigs["SELTOS_BATTERY_SOC"], abs=0.5)
        assert d_e001["SELTOS_EIT"] == pytest.approx(sigs["SELTOS_EIT"], abs=1.0)
        assert d_e001["SELTOS_EOT"] == pytest.approx(sigs["SELTOS_EOT"], abs=1.0)

        # 7E0 22 E005: blsb=True (little-endian 16-bit)
        uds_e005 = parse_elm_response(cli.send("22E005"))
        assert uds_e005 is not None and uds_e005[:3] == bytes.fromhex("62E005")
        d_e005 = _decode_cmd_signals(emu, "7E0", "22", "E005", uds_e005)
        assert d_e005["SELTOS_GDI_IT_A1"] == pytest.approx(sigs["SELTOS_GDI_IT_A1"], abs=0.05)

        # 7E0 22 E00A: sign=True (negative knock retard)
        uds_e00a = parse_elm_response(cli.send("22E00A"))
        assert uds_e00a is not None and uds_e00a[:3] == bytes.fromhex("62E00A")
        d_e00a = _decode_cmd_signals(emu, "7E0", "22", "E00A", uds_e00a)
        assert d_e00a["SELTOS_KNOCK_RETARD_1"] == pytest.approx(sigs["SELTOS_KNOCK_RETARD_1"], abs=0.2)

        assert emu.fleet.forbidden_seen == []
    finally:
        cli.close()


def test_7a0_map_signal_and_other_ecus(emulator, scenario):
    emu, host, port = emulator
    sigs = scenario["signals"]

    cli = ElmTcpClient(host, port)
    try:
        cli.send("ATZ")
        cli.send("ATE0")

        # 7A0 22 C00B: TPMS + map signal SELTOS_TB_FL / SELTOS_TB_FR
        cli.send("ATSH 7A0")
        cli.send("ATCRA 7A8")
        uds_tpms = parse_elm_response(cli.send("22C00B"))
        assert uds_tpms is not None and uds_tpms[:3] == bytes.fromhex("62C00B")
        d_tpms = _decode_cmd_signals(emu, "7A0", "22", "C00B", uds_tpms)
        assert d_tpms["SELTOS_TB_FL"] == sigs["SELTOS_TB_FL"]
        assert d_tpms["SELTOS_TB_FR"] == sigs["SELTOS_TB_FR"]
        assert d_tpms["SELTOS_TP_FL"] == pytest.approx(sigs["SELTOS_TP_FL"], abs=0.2)
        assert d_tpms["SELTOS_TT_FL"] == pytest.approx(sigs["SELTOS_TT_FL"], abs=1.0)

        # 7B3 22 0100: HVAC temps
        cli.send("ATSH 7B3")
        cli.send("ATCRA 7BB")
        uds_hvac = parse_elm_response(cli.send("220100"))
        assert uds_hvac is not None and uds_hvac[:3] == bytes.fromhex("620100")
        d_hvac = _decode_cmd_signals(emu, "7B3", "22", "0100", uds_hvac)
        assert d_hvac["SELTOS_TEMP_INT"] == pytest.approx(sigs["SELTOS_TEMP_INT"], abs=0.5)
        assert d_hvac["SELTOS_TEMP_EXT"] == pytest.approx(sigs["SELTOS_TEMP_EXT"], abs=0.5)

        # 770 22 BC03: BCM handbrake bit
        cli.send("ATSH 770")
        cli.send("ATCRA 778")
        uds_bcm = parse_elm_response(cli.send("22BC03"))
        assert uds_bcm is not None and uds_bcm[:3] == bytes.fromhex("62BC03")
        d_bcm = _decode_cmd_signals(emu, "770", "22", "BC03", uds_bcm)
        assert d_bcm["SELTOS_HANDBRAKE"] == sigs["SELTOS_HANDBRAKE"]

        # 7E1 22 01A0: TCU RPM & ATF temp
        cli.send("ATSH 7E1")
        cli.send("ATCRA 7E9")
        uds_tcu = parse_elm_response(cli.send("2201A0"))
        assert uds_tcu is not None and uds_tcu[:3] == bytes.fromhex("6201A0")
        d_tcu = _decode_cmd_signals(emu, "7E1", "22", "01A0", uds_tcu)
        assert d_tcu["SELTOS_RPM"] == pytest.approx(sigs["SELTOS_RPM"], abs=0.5)
        assert d_tcu["SELTOS_ATF_T"] == pytest.approx(sigs["SELTOS_ATF_T"], abs=1.0)

        assert emu.fleet.forbidden_seen == []
    finally:
        cli.close()


def test_standard_uds_and_unknown_did_and_timeout(emulator):
    emu, host, port = emulator

    cli = ElmTcpClient(host, port)
    try:
        cli.send("ATZ")
        cli.send("ATE0")
        cli.send("ATSH 7C6")
        cli.send("ATCRA 7CE")

        assert parse_elm_response(cli.send("3E00")) == bytes.fromhex("7E00")

        r10 = parse_elm_response(cli.send("1001"))
        assert r10 is not None and r10[:2] == bytes.fromhex("5001")

        assert parse_elm_response(cli.send("1902FF")) == bytes.fromhex("5902FF")

        assert parse_elm_response(cli.send("22FFFF")) == bytes.fromhex("7F2231")

        # Non-existent ECU -> NO DATA
        cli.send("ATST 10")
        cli.send("ATSH 7F0")
        assert "NO DATA" in cli.send("22B002")

        assert emu.fleet.forbidden_seen == []
    finally:
        cli.close()


def test_forbidden_services_rejected_and_logged(emulator):
    emu, host, port = emulator
    emu.fleet.clear_forbidden()

    cli = ElmTcpClient(host, port)
    try:
        cli.send("ATZ")
        cli.send("ATE0")
        cli.send("ATSH 7C6")
        cli.send("ATCRA 7CE")

        forbidden_cmds = [
            ("2EB00200", 0x2E),
            ("2FB00203", 0x2F),
            ("3101FF00", 0x31),
            ("2701", 0x27),
            ("1101", 0x11),
            ("14FFFFFF", 0x14),
            ("280301", 0x28),
            ("8502", 0x85),
            ("1002", 0x10),
            ("1003", 0x10),
        ]
        for hex_cmd, svc in forbidden_cmds:
            resp = parse_elm_response(cli.send(hex_cmd))
            assert resp == bytes([0x7F, svc, 0x11]), f"Expected 7F {svc:02X} 11 for {hex_cmd}, got {resp}"

        assert len(emu.fleet.forbidden_seen) == len(forbidden_cmds)
    finally:
        emu.fleet.clear_forbidden()
        cli.close()
