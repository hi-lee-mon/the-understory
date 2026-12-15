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

import measurement_contract

UUID_RE = re.compile(r"(?<![0-9a-fA-F])[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?![0-9a-fA-F])")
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
    meta = rows[0] if rows else None
    if meta is None or meta.get("event") != "session.meta":
        print("先頭の有効行が session.meta でないファイルへはappendしません", file=sys.stderr)
        return 1
    if meta.get("tester_id") == "SERVER" or meta.get("session_id") == "SERVER":
        print("SERVERログへはplayer観測行をappendしません", file=sys.stderr)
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
        if args.mark != "posthoc":
            print("posthoc scriptの player.quit mark は posthoc 固定です", file=sys.stderr)
            return 1
        if not re.fullmatch(r"[A-Za-z0-9:_.-]{1,64}", args.point):
            print("player.quit の point はzone id形式である必要があります", file=sys.stderr)
            return 1
        data = {"point": args.point, "mark": args.mark, "needs_reason_classification": True}
    elif args.event == "survey.point":
        if not args.point_id or not args.phase:
            print("survey.point には --point-id と --phase が必要です", file=sys.stderr)
            return 1
        if args.point_id not in {"F1", "F2", "F3", "F4"} or args.mark not in {"posthoc", "form_ts"}:
            print("posthoc scriptの survey.point は point_id=F1〜F4 mark=posthoc/form_ts です", file=sys.stderr)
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

    if last.get("dim") == "other":
        dimension_id = last.get("data", {}).get("dimension_id") if isinstance(last.get("data"), dict) else None
        if not dimension_id:
            print("dim=other の最終行から dimension_id を引き継げないためappendしません", file=sys.stderr)
            return 1
        data["dimension_id"] = dimension_id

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
    contract_errors = measurement_contract.validate_row(row, measurement_contract.load_contract(), "posthoc row")
    if contract_errors:
        for error in contract_errors:
            print(error, file=sys.stderr)
        return 1
    validate_no_private_text(row)
    with args.file.open("a", encoding="utf-8") as output:
        if not ends_newline:
            output.write("\n")
        output.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
    print(f"appended {args.event} to {args.file}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
