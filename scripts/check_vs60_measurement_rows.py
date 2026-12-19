#!/usr/bin/env python3
"""VS-60 measurement jsonlのChapter2音・M-02-18・港sceneを検査する。"""
from __future__ import annotations

import json
import sys
from pathlib import Path

EXPECTED_SCENES = {
    "T60A": "chapter02_fog_max",
    "T60B": "chapter02_cargo_mountain",
    "T60C": "chapter02_ship",
}
REQUIRED_SOUNDS = {
    "understory:ambient.wave_harbor.bed",
    "understory:world.whistle.far",
    "understory:world.paper.drift",
    "understory:music.theme.02",
}


def rows_by_tester(directory: Path) -> dict[str, list[dict]]:
    rows: dict[str, list[dict]] = {}
    for path in sorted(directory.glob("*.jsonl")):
        for line in path.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            row = json.loads(line)
            rows.setdefault(row.get("tester_id", ""), []).append(row)
    return rows


def validate(directory: Path) -> list[str]:
    errors: list[str] = []
    rows = rows_by_tester(directory)
    for tester, scene in EXPECTED_SCENES.items():
        tester_rows = rows.get(tester, [])
        if not tester_rows:
            errors.append(f"{tester}: measurement行がありません")
            continue
        meta = next((row for row in tester_rows if row.get("event") == "session.meta"), None)
        data = meta.get("data", {}) if meta else {}
        if data.get("shader_state") != "off" or data.get("shader_name") not in (None, ""):
            errors.append(f"{tester}: shader OFF証跡がありません shader={data.get('shader_state')}/{data.get('shader_name')}")
        if data.get("subtitles_enabled") is not True:
            errors.append(f"{tester}: subtitles_enabled=trueのclient hello証跡がありません")
        if not any(row.get("event") == "perf.mspt" and row.get("data", {}).get("scene_tag") == scene for row in tester_rows):
            errors.append(f"{tester}: perf.msptへ{scene}がありません")

    for tester in ("T60A", "T60B"):
        if not any(row.get("event") == "moment.fired" and row.get("data", {}).get("moment_id") == "M-02-18" for row in rows.get(tester, [])):
            errors.append(f"{tester}: M-02-18のmoment.firedがありません")

    sorting_rows = rows.get("T60A", [])
    for sound in sorted(REQUIRED_SOUNDS):
        if not any(row.get("event") == "se.server_fired" and row.get("data", {}).get("sound_id") == sound for row in sorting_rows):
            errors.append(f"T60A: se.server_firedへ{sound}がありません")
    return errors


def main() -> int:
    if len(sys.argv) != 2:
        print("使い方: scripts/check_vs60_measurement_rows.py <measurement-dir>", file=sys.stderr)
        return 2
    errors = validate(Path(sys.argv[1]))
    if errors:
        for error in errors:
            print(f"FAIL {error}", file=sys.stderr)
        return 1
    print("VS-60 measurement rows PASS: shader OFF/subtitles/3 scenes/M-02-18/4 sounds")
    return 0


if __name__ == "__main__":
    sys.exit(main())
