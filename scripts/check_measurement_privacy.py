#!/usr/bin/env python3
"""計測JSONLのprivacy lint。UUID・既知player名・長文/free text・禁止keyを検出する。"""

from __future__ import annotations

import argparse
import json
import re
import sys
import tempfile
from pathlib import Path

UUID_RE = re.compile(r"(?<![0-9a-fA-F])[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?![0-9a-fA-F])")
FORBIDDEN_KEYS = {
    "player_name",
    "winner_name",
    "killer_name",
    "real_name",
    "discord_name",
    "last_message",
    "chat_message",
}
MAX_STRING_LENGTH = 256
CONTROLLED_VALUE_KEYS = {
    "event", "tester_id", "session_id", "build", "seed", "dim", "layer",
    "source", "zone", "broadcast_id", "dimension_id", "point", "mark", "kind", "target",
    "phase", "point_id", "client_hello_state", "connection_type", "reason", "exit_dimension",
    "a11y_status", "shader_state", "tick_basis", "wall_basis",
    "trigger_type", "zone_id", "via",
    "route", "owner_relation", "from", "to", "device_type", "cause", "killer", "killer_kind",
    "isle_id", "visit_kind", "site_id", "discovery_basis",
    "moment_id", "item_id", "category", "location_id", "origin_match", "origin_type", "owner_kind",
    "owner", "sound_id", "scene_tag", "scene", "measurement_kind", "marker_kind", "recv_ts_source", "completion_state",
    "interval", "band", "effect_type", "scope", "direction", "action",
}
CANONICAL_SHADER_NAMES = {"", "other", "complementary-reimagined", "bsl", "sildurs-vibrant"}


def is_name_part(char: str) -> bool:
    return char.isalnum() or char == "_"


def contains_name_token(value: str, name: str) -> bool:
    start = 0
    while True:
        index = value.find(name, start)
        if index < 0:
            return False
        before = index - 1
        after = index + len(name)
        if (before < 0 or not is_name_part(value[before])) and (after >= len(value) or not is_name_part(value[after])):
            return True
        start = index + 1


def walk(value, path, errors, player_names, key=None):
    if isinstance(value, str):
        if UUID_RE.search(value):
            errors.append(f"{path}: raw UUID-like value")
        if len(value) > MAX_STRING_LENGTH:
            errors.append(f"{path}: string too long ({len(value)})")
        if key == "shader_name":
            if value not in CANONICAL_SHADER_NAMES:
                errors.append(f"{path}: non-canonical shader name")
            return
        for name in player_names:
            if name and key not in CONTROLLED_VALUE_KEYS and contains_name_token(value, name):
                errors.append(f"{path}: known player name appears")
    elif isinstance(value, list):
        for index, child in enumerate(value):
            walk(child, f"{path}[{index}]", errors, player_names, key)
    elif isinstance(value, dict):
        for key, child in value.items():
            if key in FORBIDDEN_KEYS and child not in (None, ""):
                errors.append(f"{path}.{key}: forbidden free-text/name key")
            walk(child, f"{path}.{key}", errors, player_names, key)


def lint_file(path: Path, player_names: list[str]) -> list[str]:
    errors: list[str] = []
    try:
        raw = path.read_bytes()
    except OSError as exc:
        return [f"{path}: cannot read: {exc}"]
    if not raw:
        return [f"{path}: empty file"]
    ends_newline = raw.endswith(b"\n")
    text = raw.decode("utf-8", errors="replace")
    lines = text.splitlines()
    if not ends_newline and lines:
        lines = lines[:-1]
    first_valid_event = None
    for number, line in enumerate(lines, 1):
        if not line.strip():
            continue
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            errors.append(f"{path}:{number}: malformed complete JSONL row")
            continue
        if first_valid_event is None and isinstance(row, dict) and isinstance(row.get("event"), str):
            first_valid_event = row["event"]
        walk(row, f"{path}:{number}", errors, player_names)
    if first_valid_event != "session.meta":
        errors.append(f"{path}: first valid row is not session.meta")
    return errors


def selftest() -> int:
    bad = {
        "ts": {"tick": 1, "wall_ms": 1},
        "event": "session.meta",
        "tester_id": "T01",
        "session_id": "T01-S1",
        "build": "dev",
        "seed": "1",
        "dim": "minecraft:overworld",
        "pos": None,
        "layer": "reality",
        "data": {"player_name": "TestA", "zone": "foreign:foreign_personal_9f037e09-c0cb-3564-9bb9-efaa6e53acce"},
    }
    good = dict(bad)
    good["event"] = "session.meta"
    good["data"] = {
        "shader_state": "unknown",
        "phase": "end",
        "zone": "reality",
        "trigger_type": "loop_silt",
        "zone_id": "moon_forest:moon_view_hut",
        "via": "env_represent",
    }
    with tempfile.TemporaryDirectory() as td:
        bad_path = Path(td) / "bad.jsonl"
        uuid_bad = dict(bad)
        uuid_bad["data"] = {"zone": "foreign:foreign_personal_9f037e09-c0cb-3564-9bb9-efaa6e53acce"}
        uuid_bad_path = Path(td) / "uuid-bad.jsonl"
        shader_bad = dict(bad)
        shader_bad["data"] = {"shader_name": "end"}
        shader_bad_path = Path(td) / "shader-bad.jsonl"
        good_path = Path(td) / "good.jsonl"
        bad_path.write_text(json.dumps(bad) + "\n", encoding="utf-8")
        uuid_bad_path.write_text(json.dumps(uuid_bad) + "\n", encoding="utf-8")
        shader_bad_path.write_text(json.dumps(shader_bad) + "\n", encoding="utf-8")
        good_path.write_text(json.dumps(good) + "\n", encoding="utf-8")
        if not lint_file(bad_path, []):
            print("privacy lint selftest FAIL: forbidden name row was accepted", file=sys.stderr)
            return 1
        if not lint_file(uuid_bad_path, []):
            print("privacy lint selftest FAIL: UUID row was accepted", file=sys.stderr)
            return 1
        if not lint_file(shader_bad_path, []):
            print("privacy lint selftest FAIL: non-canonical shader row was accepted", file=sys.stderr)
            return 1
        if lint_file(good_path, ["end", "loop_silt", "moon_view_hut", "env_represent"]):
            print("privacy lint selftest FAIL: good row was rejected", file=sys.stderr)
            return 1
    print("privacy lint selftest PASS")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("paths", nargs="*", help="JSONL file or directory")
    parser.add_argument("--player-name", action="append", default=[], help="known player name to reject")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args()
    if args.selftest:
        return selftest()
    files: list[Path] = []
    for raw in args.paths:
        path = Path(raw)
        if path.is_dir():
            files.extend(sorted(path.glob("*.jsonl")))
        elif path.is_file():
            files.append(path)
    if not files:
        print("privacy lint: no JSONL files", file=sys.stderr)
        return 1
    errors: list[str] = []
    for path in files:
        errors.extend(lint_file(path, args.player_name))
    if errors:
        for error in errors:
            print(error, file=sys.stderr)
        return 1
    print(f"privacy lint PASS files={len(files)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
