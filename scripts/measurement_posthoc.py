#!/usr/bin/env python3
"""観測後のplayer.quit / survey.point / observer.interventionを既存JSONLへappendする。

動画採点で後付けする行を手編集させず、共通fieldはsession.metaから引き継ぐ。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import time
from pathlib import Path

UUID_RE = re.compile(r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b")
TERMINAL = {"session.end", "player.quit"}


def read_rows(path: Path) -> tuple[list[dict], bool]:
    raw = path.read_bytes()
    ends_newline = raw.endswith(b"\n") or not raw
    rows = []
    for line in raw.decode("utf-8", errors="replace").splitlines():
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(row, dict):
            rows.append(row)
    return rows, ends_newline


def validate_no_private_text(value) -> None:
    if isinstance(value, str):
        if UUID_RE.search(value):
            raise ValueError("raw UUID-like value is not allowed")
        if len(value) > 256:
            raise ValueError("free text is too long")
    elif isinstance(value, dict):
        for key, child in value.items():
            if key in {"player_name", "winner_name", "killer_name", "real_name", "discord_name", "chat_message", "last_message"}:
                raise ValueError(f"forbidden key: {key}")
            validate_no_private_text(child)
    elif isinstance(value, list):
        for child in value:
            validate_no_private_text(child)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("file", type=Path)
    parser.add_argument("event", choices=["player.quit", "survey.point", "observer.intervention"])
    parser.add_argument("--point", default="unknown")
    parser.add_argument("--mark", default="posthoc")
    parser.add_argument("--point-id")
    parser.add_argument("--phase", choices=["start", "end"])
    parser.add_argument("--kind")
    parser.add_argument("--target")
    parser.add_argument("--tick", type=int)
    parser.add_argument("--wall-ms", type=int)
    args = parser.parse_args()

    rows, ends_newline = read_rows(args.file)
    meta = next((row for row in rows if row.get("event") == "session.meta"), None)
    if meta is None:
        print("session.meta がないファイルへはappendしません", file=sys.stderr)
        return 1
    if any(not isinstance(meta.get(key), str) or not meta.get(key) for key in ("tester_id", "session_id", "build", "seed")):
        print("session.meta の tester/session/build/seed が不完全なファイルへはappendしません", file=sys.stderr)
        return 1
    already_terminal = any(row.get("event") in TERMINAL for row in rows)
    if already_terminal and args.event in TERMINAL:
        print("terminal event済みのsessionへは重ねて終端をappendしません", file=sys.stderr)
        return 1
    # 観測メモのposthoc行はterminal後でも許す。game eventのclosed抑制とは別扱い。
    last = rows[-1] if rows else meta
    tick = args.tick if args.tick is not None else int(last.get("ts", {}).get("tick", 0))
    wall_ms = args.wall_ms if args.wall_ms is not None else int(time.time() * 1000)

    data = {}
    if args.event == "player.quit":
        data = {"point": args.point, "mark": args.mark, "needs_reason_classification": True}
    elif args.event == "survey.point":
        if not args.point_id or not args.phase:
            print("survey.point には --point-id と --phase が必要です", file=sys.stderr)
            return 1
        if args.point_id not in {"F1", "F2", "F3", "F4"} or args.mark not in {"live_observer", "posthoc", "form_ts"}:
            print("survey.point の point_id/mark が正典値ではありません", file=sys.stderr)
            return 1
        data = {"point_id": args.point_id, "phase": args.phase, "mark": args.mark}
    else:
        if not args.kind or not args.target:
            print("observer.intervention には --kind と --target が必要です", file=sys.stderr)
            return 1
        if args.kind not in {"verbal", "hint", "operation"} or not re.fullmatch(r"none|[EATS]-[0-9]+", args.target):
            print("observer.intervention の kind/target が正典値ではありません", file=sys.stderr)
            return 1
        data = {"kind": args.kind, "target": args.target}
    data["posthoc"] = True
    data["source"] = "observer"
    if args.tick is None:
        data["tick_basis"] = "last_recorded"
    if args.wall_ms is None:
        data["wall_basis"] = "transcription_time"
    try:
        validate_no_private_text(data)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 1

    row = {
        "ts": {"tick": tick, "wall_ms": wall_ms},
        "event": args.event,
        "tester_id": meta.get("tester_id"),
        "session_id": meta.get("session_id"),
        "build": meta.get("build"),
        "seed": meta.get("seed"),
        "dim": last.get("dim"),
        "pos": last.get("pos"),
        "layer": "individual",
        "data": data,
    }
    validate_no_private_text(row)
    with args.file.open("a", encoding="utf-8") as output:
        if not ends_newline:
            output.write("\n")
        output.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
    print(f"appended {args.event} to {args.file}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
