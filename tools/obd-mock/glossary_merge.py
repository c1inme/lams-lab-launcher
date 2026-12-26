#!/usr/bin/env python3
"""Gộp overlay.json (xác nhận từ Mac/box) vào CSV glossary gốc.

Quy tắc:
- Chỉ áp status 'confirmed' hoặc 'rejected' (và thêm dòng mới nếu signal_id chưa có trong CSV).
- KHÔNG BAO GIỜ ghi đè dòng đang có status == 'confirmed' trong CSV gốc.
- Giữ nguyên BOM utf-8-sig và thứ tự cột gốc.
- Luôn tạo bản sao .bak trước khi ghi đè CSV.

Cách dùng:
  python glossary_merge.py overlay.json [--csv path/to/kia_seltos_glossary.csv]
"""
from __future__ import annotations

import argparse
import csv
import json
import shutil
import sys
from pathlib import Path
from typing import Any, Dict, List

DEFAULT_CSV = (
    Path(__file__).resolve().parents[2]
    / "assets"
    / "obdb"
    / "kia_seltos_glossary.csv"
)

DEFAULT_COLUMNS = [
    "car",
    "module_guess",
    "tx",
    "rx",
    "request",
    "signal_id",
    "name",
    "group",
    "bit_index",
    "bit_len",
    "signed",
    "formula",
    "unit",
    "min",
    "max",
    "poll_s",
    "status",
    "description",
]

ALLOWED_STATUSES = ("confirmed", "rejected")


def _fmt_request(req: Any) -> str:
    s = str(req or "").strip().upper()
    if len(s) == 6 and s.startswith("22") and " " not in s:
        return f"22 {s[2:]}"
    if len(s) == 4 and s.startswith("21") and " " not in s:
        return f"21 {s[2:]}"
    return s


def merge_overlay(overlay_path: str | Path, csv_path: str | Path = DEFAULT_CSV) -> Dict[str, Any]:
    """Áp overlay.json vào CSV glossary. Trả dict thống kê."""
    overlay_p = Path(overlay_path)
    csv_p = Path(csv_path)

    with overlay_p.open("r", encoding="utf-8") as f:
        overlay = json.load(f)
    if not isinstance(overlay, dict):
        raise ValueError("overlay.json phải là JSON object {signal_id: {...}}")

    with csv_p.open("r", encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        fieldnames: List[str] = list(reader.fieldnames or DEFAULT_COLUMNS)
        rows: List[Dict[str, str]] = [dict(r) for r in reader]

    by_id: Dict[str, int] = {}
    for idx, row in enumerate(rows):
        sid = (row.get("signal_id") or "").strip()
        if sid:
            by_id[sid] = idx

    updated = 0
    added = 0
    skipped_confirmed = 0
    skipped_other = 0

    for sid, entry in overlay.items():
        if not isinstance(entry, dict):
            skipped_other += 1
            continue
        status = str(entry.get("status", "")).strip().lower()
        if status not in ALLOWED_STATUSES:
            skipped_other += 1
            continue

        bix = entry.get("bix") if entry.get("bix") is not None else entry.get("bit_index")
        blen = entry.get("len") if entry.get("len") is not None else entry.get("bit_len")
        note = entry.get("note") if entry.get("note") is not None else entry.get("description")

        if sid in by_id:
            row = rows[by_id[sid]]
            cur_status = (row.get("status") or "").strip().lower()
            if cur_status == "confirmed":
                skipped_confirmed += 1
                continue
            row["status"] = status
            if entry.get("tx"):
                row["tx"] = str(entry["tx"]).strip().upper()
            if entry.get("rx"):
                row["rx"] = str(entry["rx"]).strip().upper()
            if entry.get("request"):
                row["request"] = _fmt_request(entry["request"])
            if bix is not None and str(bix) != "":
                row["bit_index"] = str(bix)
            if blen is not None and str(blen) != "":
                row["bit_len"] = str(blen)
            if entry.get("formula") is not None and str(entry["formula"]) != "":
                row["formula"] = str(entry["formula"])
            if entry.get("name"):
                row["name"] = str(entry["name"])
            if entry.get("group"):
                row["group"] = str(entry["group"])
            if entry.get("unit"):
                row["unit"] = str(entry["unit"])
            if note is not None and str(note) != "":
                row["description"] = str(note)
            updated += 1
        else:
            new_row = {col: "" for col in fieldnames}
            new_row["car"] = str(entry.get("car") or "Kia Seltos")
            new_row["module_guess"] = str(entry.get("module_guess") or "?")
            new_row["tx"] = str(entry.get("tx") or "").strip().upper()
            new_row["rx"] = str(entry.get("rx") or "").strip().upper()
            new_row["request"] = _fmt_request(entry.get("request") or "")
            new_row["signal_id"] = sid
            new_row["name"] = str(entry.get("name") or sid)
            new_row["group"] = str(entry.get("group") or "")
            new_row["bit_index"] = "" if bix is None else str(bix)
            new_row["bit_len"] = "" if blen is None else str(blen)
            new_row["signed"] = str(entry.get("signed") if entry.get("signed") is not None else "False")
            new_row["formula"] = str(entry.get("formula") or "")
            new_row["unit"] = str(entry.get("unit") or "")
            new_row["min"] = "" if entry.get("min") is None else str(entry["min"])
            new_row["max"] = "" if entry.get("max") is None else str(entry["max"])
            new_row["poll_s"] = "" if entry.get("poll_s") is None else str(entry["poll_s"])
            new_row["status"] = status
            new_row["description"] = "" if note is None else str(note)
            rows.append(new_row)
            by_id[sid] = len(rows) - 1
            added += 1

    backup_p = Path(str(csv_p) + ".bak")
    shutil.copy2(csv_p, backup_p)

    with csv_p.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)

    return {
        "updated": updated,
        "added": added,
        "skipped_confirmed": skipped_confirmed,
        "skipped_other": skipped_other,
        "backup": str(backup_p),
        "csv": str(csv_p),
    }


def main(argv: List[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Gộp overlay.json vào CSV glossary (giữ confirmed & BOM utf-8-sig).")
    parser.add_argument("overlay", help="Đường dẫn tới overlay.json")
    parser.add_argument("--csv", default=str(DEFAULT_CSV), help="Đường dẫn tới CSV glossary gốc")
    args = parser.parse_args(argv)

    res = merge_overlay(args.overlay, args.csv)
    print(
        f"Đã gộp {args.overlay} → {res['csv']} (backup: {res['backup']}): "
        f"updated={res['updated']} added={res['added']} skipped_confirmed={res['skipped_confirmed']}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
