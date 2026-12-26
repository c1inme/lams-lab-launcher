"""Pytest suite cho T04: glossary_merge.py + obd_mac.py (whitelist, confirm, diff, --tcp mock)."""

from __future__ import annotations

import asyncio
import csv
import importlib.util
import json
import socket
import subprocess
import sys
from pathlib import Path

import pytest

TOOLS_DIR = Path(__file__).resolve().parent
REPO_ROOT = TOOLS_DIR.parents[3]
OBD_MAC_PATH = REPO_ROOT / "del" / "20261217-obd-mac" / "obd_mac.py"

import glossary_merge  # noqa: E402


def _load_obd_mac():
    spec = importlib.util.spec_from_file_location("obd_mac", OBD_MAC_PATH)
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


obd_mac = _load_obd_mac()


# ---------------------------------------------------------------------------
# 1. glossary_merge.py: không ghi đè confirmed, giữ BOM utf-8-sig, .bak
# ---------------------------------------------------------------------------


def test_glossary_merge_preserves_confirmed_bom_columns_and_backup(tmp_path: Path):
    cols = glossary_merge.DEFAULT_COLUMNS
    csv_path = tmp_path / "glossary.csv"
    initial_rows = [
        {
            "car": "Kia Seltos",
            "module_guess": "Cluster",
            "tx": "7C6",
            "rx": "7CE",
            "request": "22 B002",
            "signal_id": "SELTOS_FUEL_L",
            "name": "Fuel level L",
            "group": "Fuel",
            "bit_index": "32",
            "bit_len": "8",
            "signed": "False",
            "formula": "raw/2",
            "unit": "liters",
            "min": "0",
            "max": "50",
            "poll_s": "2",
            "status": "confirmed",
            "description": "đã đo thực tế",
        },
        {
            "car": "Kia Seltos",
            "module_guess": "IBU",
            "tx": "770",
            "rx": "778",
            "request": "22 BC03",
            "signal_id": "SELTOS_TRUNK",
            "name": "Trunk open?",
            "group": "Doors",
            "bit_index": "32",
            "bit_len": "1",
            "signed": "False",
            "formula": "raw",
            "unit": "noyes",
            "min": "",
            "max": "1",
            "poll_s": "1",
            "status": "debug",
            "description": "",
        },
        {
            "car": "Kia Seltos",
            "module_guess": "AWD",
            "tx": "740",
            "rx": "748",
            "request": "22 01A1",
            "signal_id": "SELTOS_AWD_CLU_DUTY",
            "name": "4WD clutch duty",
            "group": "Engine",
            "bit_index": "72",
            "bit_len": "16",
            "signed": "True",
            "formula": "raw/10",
            "unit": "percent",
            "min": "-3276.8",
            "max": "100",
            "poll_s": "0.25",
            "status": "ok (năm {'to': 2019, 'from': 2026})",
            "description": "",
        },
    ]
    with csv_path.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=cols)
        w.writeheader()
        w.writerows(initial_rows)
    original_bytes = csv_path.read_bytes()

    overlay_path = tmp_path / "overlay.json"
    overlay_data = {
        # Cố tình thử ghi đè dòng đang confirmed -> PHẢI bị bỏ qua
        "SELTOS_FUEL_L": {
            "status": "rejected",
            "bix": 99,
            "len": 16,
            "formula": "raw*999",
            "note": "không được phép ghi đè",
        },
        # Cập nhật dòng debug -> confirmed
        "SELTOS_TRUNK": {
            "status": "confirmed",
            "bix": 32,
            "len": 1,
            "formula": "raw",
            "note": "mở cốp = 1",
        },
        # Đánh dấu rejected cho dòng chưa confirmed
        "SELTOS_AWD_CLU_DUTY": {
            "status": "rejected",
            "note": "xe 2WD không có hộp 740",
        },
        # Thêm signal mới chưa có trong CSV
        "SELTOS_CUSTOM_NEW": {
            "status": "confirmed",
            "tx": "7C6",
            "rx": "7CE",
            "request": "22B003",
            "bix": 16,
            "len": 8,
            "formula": "raw",
            "note": "dò mới trên xe",
        },
    }
    overlay_path.write_text(json.dumps(overlay_data, ensure_ascii=False), encoding="utf-8")

    res = glossary_merge.merge_overlay(overlay_path, csv_path)
    assert res["skipped_confirmed"] == 1
    assert res["updated"] == 2
    assert res["added"] == 1

    # Bản sao .bak tồn tại và khớp nguyên bản trước khi gộp
    bak_path = Path(str(csv_path) + ".bak")
    assert bak_path.exists()
    assert bak_path.read_bytes() == original_bytes

    # File kết quả giữ BOM utf-8-sig
    merged_bytes = csv_path.read_bytes()
    assert merged_bytes.startswith(b"\xef\xbb\xbf")

    with csv_path.open("r", encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        assert reader.fieldnames == cols
        rows = {r["signal_id"]: r for r in reader}

    # Dòng confirmed KHÔNG bị thay đổi gì
    assert rows["SELTOS_FUEL_L"]["status"] == "confirmed"
    assert rows["SELTOS_FUEL_L"]["bit_index"] == "32"
    assert rows["SELTOS_FUEL_L"]["formula"] == "raw/2"
    assert rows["SELTOS_FUEL_L"]["description"] == "đã đo thực tế"

    # Dòng debug -> confirmed
    assert rows["SELTOS_TRUNK"]["status"] == "confirmed"
    assert rows["SELTOS_TRUNK"]["description"] == "mở cốp = 1"

    # Dòng AWD -> rejected
    assert rows["SELTOS_AWD_CLU_DUTY"]["status"] == "rejected"
    assert rows["SELTOS_AWD_CLU_DUTY"]["description"] == "xe 2WD không có hộp 740"

    # Dòng mới được thêm vào với request định dạng "22 B003"
    assert rows["SELTOS_CUSTOM_NEW"]["status"] == "confirmed"
    assert rows["SELTOS_CUSTOM_NEW"]["tx"] == "7C6"
    assert rows["SELTOS_CUSTOM_NEW"]["rx"] == "7CE"
    assert rows["SELTOS_CUSTOM_NEW"]["request"] == "22 B003"
    assert rows["SELTOS_CUSTOM_NEW"]["bit_index"] == "16"
    assert rows["SELTOS_CUSTOM_NEW"]["bit_len"] == "8"


# ---------------------------------------------------------------------------
# 2. Whitelist obd_mac.allowed() (AC7)
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    "cmd",
    [
        "2E0100",
        "2E F1 90 00",
        "2F0100",
        "31010203",
        "3400",
        "3500",
        "3601",
        "37",
        "3B01",
        "2701",
        "1101",
        "14FFFFFF",
        "2803",
        "8502",
        "1002",
        "10 02",
        "1003",
        "10 03",
        "1004",
        "04",
        "3E01",
        "19",
        "191",
        "22B002\r14",
        "",
        "A" * 25,
    ],
)
def test_whitelist_blocks_forbidden_commands(cmd: str):
    assert obd_mac.allowed(cmd) is False, f"Expected blocked: {cmd!r}"


@pytest.mark.parametrize(
    "cmd",
    [
        "1001",
        "10 01",
        "3E00",
        "3E 80",
        "1902",
        "1902FF",
        "22B002",
        "22 B0 02",
        "2101",
        "010C",
        "0902",
        "03",
        "ATZ",
        "ATSH 7C6",
        "ATCRA 7CE",
        "ATFCSH 744",
        "ATFCSD 300000",
        "ATFCSM 1",
    ],
)
def test_whitelist_allows_read_only_commands(cmd: str):
    assert obd_mac.allowed(cmd) is True, f"Expected allowed: {cmd!r}"


def test_is_read_did_cmd_only_allows_22_and_21():
    assert obd_mac.is_read_did_cmd("22B002") is True
    assert obd_mac.is_read_did_cmd("2101") is True
    assert obd_mac.is_read_did_cmd("03") is False
    assert obd_mac.is_read_did_cmd("04") is False
    assert obd_mac.is_read_did_cmd("1001") is False
    assert obd_mac.is_read_did_cmd("2E0100") is False


# ---------------------------------------------------------------------------
# 3. confirm_signal, diff_snapshots, suggest_signals, glossary
# ---------------------------------------------------------------------------


def test_confirm_refuses_existing_confirmed_in_overlay(tmp_path: Path):
    overlay_path = tmp_path / "overlay.json"
    csv_path = tmp_path / "empty.csv"
    csv_path.write_text(",".join(glossary_merge.DEFAULT_COLUMNS) + "\n", encoding="utf-8-sig")

    entry = obd_mac.confirm_signal(
        "SELTOS_TEST_SIG",
        "confirmed",
        overlay_path=str(overlay_path),
        csv_path=str(csv_path),
        bix=32,
        bit_len=8,
        formula="raw/2",
        note="ok",
    )
    assert entry["status"] == "confirmed"
    assert entry["bix"] == 32

    with pytest.raises(ValueError, match="confirmed"):
        obd_mac.confirm_signal(
            "SELTOS_TEST_SIG",
            "rejected",
            overlay_path=str(overlay_path),
            csv_path=str(csv_path),
        )


def test_diff_and_suggest_signals():
    snap_a = {"22BC03": bytes.fromhex("0000000000")}
    # byte[4] bit 2 (MSB=0 -> 0x20) -> bix = 4*8 + 2 = 34
    snap_b = {"22BC03": bytes.fromhex("0000000020")}
    diffs = obd_mac.diff_snapshots(snap_a, snap_b)
    assert len(diffs) == 1
    assert diffs[0]["byte_idx"] == 4
    assert diffs[0]["bits"] == [2]

    sugs = obd_mac.suggest_signals(diffs)
    assert any(s["bix"] == 34 and s["len"] == 1 for s in sugs)


def test_load_obdb_groups_2023():
    groups = obd_mac.load_obdb_groups(overlay_json=None, model_year=2023)
    assert len(groups) > 0
    statuses = {g["status"] for g in groups}
    assert "ok" in statuses and "suspected" in statuses


# ---------------------------------------------------------------------------
# 4. obd_mac --tcp đọc 7C6 22B002 từ mock (bỏ qua nếu mock không chạy)
# ---------------------------------------------------------------------------


def _port_open(host: str, port: int) -> bool:
    try:
        with socket.create_connection((host, port), timeout=0.5):
            return True
    except OSError:
        return False


@pytest.fixture(scope="module")
def mock_tcp_endpoint():
    """Khởi động ElmEmulator in-process (port=0); fallback sang 127.0.0.1:35000 hoặc skip."""
    try:
        from elm_emu import ElmEmulator

        emu = ElmEmulator(host="127.0.0.1", port=0, channel="obdb_tools_test")
        host, port = emu.start()
        yield f"{host}:{port}"
        emu.stop()
        return
    except Exception:
        pass

    if _port_open("127.0.0.1", 35000):
        yield "127.0.0.1:35000"
    else:
        pytest.skip("Mock ELM327 TCP server không chạy (và không khởi tạo được ElmEmulator)")


def test_obd_mac_tcp_reads_7c6_22b002_from_mock(mock_tcp_endpoint: str):
    proc = subprocess.run(
        [sys.executable, str(OBD_MAC_PATH), "--tcp", mock_tcp_endpoint, "read", "7C6", "22B002"],
        capture_output=True,
        text=True,
        timeout=15,
        check=False,
    )
    assert proc.returncode == 0, f"stderr={proc.stderr!r} stdout={proc.stdout!r}"
    norm_out = obd_mac.norm(proc.stdout)
    assert "62B002" in norm_out, f"Expected 62B002 in output, got: {proc.stdout!r}"


def test_obd_mac_tcp_blocks_forbidden_before_sending(mock_tcp_endpoint: str):
    async def _run():
        e = obd_mac.Elm(tcp=mock_tcp_endpoint)
        await e.connect()
        try:
            with pytest.raises(ValueError, match="bị chặn"):
                await e.cmd("2E0100")
        finally:
            await e.close()

    asyncio.run(_run())
