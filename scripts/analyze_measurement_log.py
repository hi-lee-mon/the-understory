#!/usr/bin/env python3
"""HG-0107h measurement JSONL aggregation。

複数player/sessionのappend-only JSONLを、物理行順ではなく `ts.wall_ms` で
全体およびsession内ソートして集計する。気づきや面白さの合否は自動決定せず、
docs/41 §7の判定票へ入れる実測値・分母・欠測だけを出す。
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path
from typing import Iterable

REPO_ROOT = Path(__file__).resolve().parents[1]
PICKUP_MAP = REPO_ROOT / "mod/src/main/resources/data/understory/measurement_item_pickup_map.json"
EVENT_CLASSIFICATION = REPO_ROOT / "work/measurement/event_classification.json"
SMALL_CHOICE_LABELS = {
    "left": "残す",
    "repicked": "拾い直す",
    "named": "名付ける",
}
SHADER_EXCLUDED_STATES = {"unknown", "missing", "not_implemented"}
CLIENT_HELLO_EXCLUDED_STATES = {"missing", "unsupported", "missing_disconnect"}
SHARED_EVENTS = {
    "boss.fight.start", "boss.fight.end", "boss.telegraph.shown", "boss.window.open", "boss.window.close",
    "attack.in_window", "sequence.step", "ending.first_bind", "moment.fired",
}
TERMINAL_EVENTS = {"session.end", "player.quit"}
MISSING_TOP_LEVEL_KEYS = {"build", "seed", "dim", "pos", "session_id", "tester_id", "ts", "event", "layer"}


def data_of(row: dict) -> dict:
    value = row.get("data")
    return value if isinstance(value, dict) else {}


def layer_of(row: dict) -> str:
    value = row.get("layer")
    return value if isinstance(value, str) else "unknown"


def wall_ms(row: dict) -> int | None:
    ts = row.get("ts")
    if not isinstance(ts, dict):
        return None
    value = ts.get("wall_ms")
    return value if isinstance(value, int) else None


def zone(row: dict) -> str | None:
    value = data_of(row).get("zone")
    return value if isinstance(value, str) and value else None


def tester(row: dict) -> str | None:
    value = row.get("tester_id")
    return value if isinstance(value, str) and value else None


def is_personal_row(row: dict) -> bool:
    value = tester(row)
    return value is not None and value != "SERVER"


def first_number(data: dict, *keys: str) -> float | None:
    for key in keys:
        value = number(data.get(key))
        if value is not None:
            return value
    return None


def session_id(row: dict) -> str | None:
    value = row.get("session_id")
    return value if isinstance(value, str) and value else None


def session_key(row: dict) -> tuple[str, str, str, str] | None:
    parts = (tester(row), session_id(row), row.get("build"), row.get("seed"))
    if not all(isinstance(part, str) and part for part in parts):
        return None
    return parts  # type: ignore[return-value]


def session_label(key: tuple[str, str, str, str] | None) -> str:
    return "/".join(key) if key is not None else "<missing>"


def number(value) -> float | None:
    return float(value) if isinstance(value, (int, float)) and not isinstance(value, bool) else None


def stats(values: Iterable[float | int | None]) -> dict:
    nums = sorted(float(value) for value in values if isinstance(value, (int, float)) and not isinstance(value, bool))
    if not nums:
        return {"count": 0, "min": None, "median": None, "p95": None, "max": None}

    def percentile(p: float) -> float:
        if len(nums) == 1:
            return nums[0]
        position = (len(nums) - 1) * p
        lower = math.floor(position)
        upper = math.ceil(position)
        if lower == upper:
            return nums[lower]
        ratio = position - lower
        return nums[lower] * (1 - ratio) + nums[upper] * ratio

    return {
        "count": len(nums),
        "min": nums[0],
        "median": percentile(0.5),
        "p95": percentile(0.95),
        "max": nums[-1],
    }


def rounded_stats(values: Iterable[float | int | None]) -> dict:
    result = stats(values)
    for key in ("min", "median", "p95", "max"):
        if result[key] is not None:
            result[key] = round(result[key], 3)
    return result


def sorted_counter(counter: Counter) -> dict:
    return {key: counter[key] for key in sorted(counter)}


def load_pickup_map(errors: list[str]) -> tuple[dict, dict[str, set[str]]]:
    try:
        data = json.loads(PICKUP_MAP.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"pickup mapを読めません: {PICKUP_MAP}: {exc}")
        return {}, {}
    entries = data.get("entries") if isinstance(data, dict) else None
    if not isinstance(entries, dict):
        errors.append("pickup mapのentries objectがありません")
        return {}, {}
    by_location: dict[str, set[str]] = defaultdict(set)
    valid_entries = {}
    invalid_rows = 0
    for placement_id, row in entries.items():
        if not isinstance(row, dict):
            invalid_rows += 1
            continue
        category = row.get("category")
        location = row.get("location_id")
        if isinstance(category, str) and category and isinstance(location, str) and location:
            by_location[location].add(category)
            valid_entries[placement_id] = row
        else:
            invalid_rows += 1
    if invalid_rows:
        errors.append(f"pickup mapにcategory/location欠損rowがあります count={invalid_rows}")
    return valid_entries, dict(by_location)


def load_deferred_capabilities(errors: list[str]) -> tuple[list[dict], list[str]]:
    try:
        data = json.loads(EVENT_CLASSIFICATION.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"event classificationを読めません: {EVENT_CLASSIFICATION}: {exc}")
        return [], []
    rows = data.get("deferred_capabilities") if isinstance(data, dict) else None
    if not isinstance(rows, list):
        errors.append("event classificationのdeferred_capabilities配列がありません")
        return [], []
    normalized = []
    effect_types: list[str] = []
    for row in rows:
        if not isinstance(row, dict) or not row.get("id"):
            continue
        normalized.append({
            "id": row.get("id"),
            "related_event": row.get("related_event"),
            "status": row.get("status") or "justified_deferred",
            "note": row.get("reason") or row.get("note") or "",
            **({"effect_types": row.get("effect_types")} if isinstance(row.get("effect_types"), list) else {}),
        })
        if row.get("id") == "unimplemented_molder_effect_types" and isinstance(row.get("effect_types"), list):
            effect_types = [item for item in row["effect_types"] if isinstance(item, str) and item]
    return normalized, effect_types


def collect_input_files(inputs: list[str]) -> tuple[list[Path], list[str]]:
    errors: list[str] = []
    files: list[Path] = []
    for raw in inputs:
        path = Path(raw)
        if not path.exists():
            errors.append(f"入力が見つかりません: {path}")
            continue
        if path.is_dir():
            files.extend(sorted(path.rglob("*.jsonl")))
        elif path.suffix == ".jsonl":
            files.append(path)
        else:
            errors.append(f"jsonlではない入力をskipします: {path}")
    unique = sorted(dict.fromkeys(path.resolve() for path in files))
    if not unique:
        errors.append("有効なmeasurement jsonl入力がありません")
    return unique, errors


def read_rows(files: list[Path]) -> tuple[list[dict], dict]:
    rows: list[dict] = []
    parse_errors: list[dict] = []
    partial_lines: list[dict] = []
    physical_lines = 0
    global_index = 0
    for path in files:
        try:
            raw = path.read_bytes()
        except Exception as exc:
            parse_errors.append({"file": str(path), "line": None, "kind": "read_error", "error": str(exc)})
            continue
        text = raw.decode("utf-8", errors="replace")
        lines = text.splitlines()
        newline_terminated = text.endswith("\n") or not text
        for line_index, line in enumerate(lines, start=1):
            physical_lines += 1
            global_index += 1
            is_partial = line_index == len(lines) and bool(line) and not newline_terminated
            if is_partial:
                partial_lines.append({"file": str(path), "line": line_index, "bytes": len(line.encode("utf-8"))})
                continue
            if not line.strip():
                continue
            try:
                row = json.loads(line)
            except json.JSONDecodeError as exc:
                parse_errors.append({
                    "file": str(path), "line": line_index, "kind": "invalid_json",
                    "error": str(exc), "prefix": line[:120],
                })
                continue
            if not isinstance(row, dict):
                parse_errors.append({"file": str(path), "line": line_index, "kind": "non_object"})
                continue
            row["_file"] = str(path)
            row["_line"] = line_index
            row["_input_order"] = global_index
            rows.append(row)
    return rows, {
        "files": len(files),
        "physical_lines": physical_lines,
        "valid_rows": len(rows),
        "parse_error_rows": len(parse_errors),
        "partial_line_rows": len(partial_lines),
        "parse_errors": parse_errors[:200],
        "partial_lines": partial_lines[:200],
    }


def missing_top_level_counts(rows: list[dict]) -> dict:
    counts: dict[str, int] = {key: 0 for key in sorted(MISSING_TOP_LEVEL_KEYS)}
    detail = {key: [] for key in sorted(MISSING_TOP_LEVEL_KEYS)}
    for row in rows:
        for key in sorted(MISSING_TOP_LEVEL_KEYS):
            if key not in row:
                counts[key] += 1
                if len(detail[key]) < 20:
                    detail[key].append({"file": row.get("_file"), "line": row.get("_line"), "event": row.get("event")})
    return {"counts": counts, "examples": detail}


def wall_order_key(row: dict):
    wall = wall_ms(row)
    ts = row.get("ts") if isinstance(row.get("ts"), dict) else {}
    tick = ts.get("tick") if isinstance(ts.get("tick"), int) else -1
    return (wall if wall is not None else 2**63 - 1, tick, row.get("_input_order", 0))


def sort_session_rows(rows: list[dict]) -> list[dict]:
    return sorted(rows, key=wall_order_key)


def count_physical_order_inversions(rows: list[dict]) -> int:
    count = 0
    by_file: dict[str, list[dict]] = defaultdict(list)
    for row in rows:
        by_file[str(row.get("_file"))].append(row)
    for file_rows in by_file.values():
        last_wall: int | None = None
        for row in sorted(file_rows, key=lambda item: item.get("_input_order", 0)):
            wall = wall_ms(row)
            if wall is None:
                continue
            if last_wall is not None and wall < last_wall:
                count += 1
            last_wall = wall
    return count


def active_wall_intervals(rows: list[dict]) -> list[tuple[int, int]]:
    intervals: list[tuple[int, int]] = []
    open_ms: int | None = None
    login_rows = 0
    walls = [wall_ms(row) for row in rows if wall_ms(row) is not None]
    last_wall = max(walls) if walls else None
    for row in rows:
        wall = wall_ms(row)
        if wall is None:
            continue
        event = row.get("event")
        if event == "session.login":
            if open_ms is None:
                open_ms = wall
            login_rows += 1
        elif event in {"session.logout", *TERMINAL_EVENTS} and open_ms is not None:
            if wall >= open_ms:
                intervals.append((open_ms, wall))
            open_ms = None
    if open_ms is not None and last_wall is not None and last_wall >= open_ms:
        intervals.append((open_ms, last_wall))
    if not login_rows and walls:
        first_wall = min(walls)
        if last_wall is not None and last_wall >= first_wall:
            intervals.append((first_wall, last_wall))
    return intervals


def session_times(rows: list[dict]) -> tuple[dict, list[dict]]:
    terminals: list[dict] = []
    open_ms: int | None = None
    connected_ms = 0
    login_segments = 0
    walls = [wall_ms(row) for row in rows if wall_ms(row) is not None]
    observed_span_ms = max(walls) - min(walls) if len(walls) >= 2 else 0
    overlapping_login_rows = 0
    unmatched_logout_rows = 0
    negative_duration_rows = 0
    for row in rows:
        event = row.get("event")
        wall = wall_ms(row)
        if wall is None:
            continue
        if event == "session.login":
            if open_ms is None:
                open_ms = wall
            else:
                overlapping_login_rows += 1
            login_segments += 1
        elif event == "session.logout":
            if open_ms is None:
                unmatched_logout_rows += 1
            elif wall >= open_ms:
                connected_ms += wall - open_ms
                open_ms = None
            else:
                negative_duration_rows += 1
        elif event in TERMINAL_EVENTS:
            terminals.append(row)
            if open_ms is not None and wall >= open_ms:
                connected_ms += wall - open_ms
                open_ms = None
            elif open_ms is not None:
                negative_duration_rows += 1
    open_ended = open_ms is not None
    if open_ended and walls:
        connected_ms += max(max(walls) - open_ms, 0)
    basis = "login_logout" if login_segments else "observed_span_fallback"
    duration = connected_ms if login_segments else observed_span_ms
    return {
        "connected_ms": connected_ms,
        "observed_span_ms": observed_span_ms,
        "session_time_ms": duration,
        "session_time_basis": basis,
        "login_segments": login_segments,
        "overlapping_login_rows": overlapping_login_rows,
        "unmatched_logout_rows": unmatched_logout_rows,
        "negative_duration_rows": negative_duration_rows,
        "open_ended_session": open_ended,
    }, terminals


def dedup_key(row: dict) -> tuple | None:
    broadcast_id = data_of(row).get("broadcast_id")
    if not isinstance(broadcast_id, str) or not broadcast_id:
        return None
    return (row.get("build"), row.get("seed"), row.get("event"), broadcast_id)


def broadcast_dedup(rows: list[dict]) -> tuple[dict, list[dict]]:
    groups: dict[tuple, list[dict]] = defaultdict(list)
    missing_by_event: Counter = Counter()
    event_id_misuse: Counter = Counter()
    event_id_examples: list[dict] = []
    for row in rows:
        event = str(row.get("event", ""))
        data = data_of(row)
        key = dedup_key(row)
        if key is not None:
            groups[key].append(row)
        if layer_of(row) == "shared" and key is None and event in SHARED_EVENTS:
            missing_by_event[event] += 1
        if event != "multi.event.sync" and "event_id" in data:
            event_id_misuse[event] += 1
            if len(event_id_examples) < 30:
                event_id_examples.append({
                    "file": row.get("_file"), "line": row.get("_line"),
                    "event": event, "session_id": row.get("session_id"), "tester_id": row.get("tester_id"),
                })
    summary = {
        "shared_rows_with_broadcast_id": sum(len(group) for group in groups.values()),
        "unique_shared_events": len(groups),
        "duplicate_rows_removed": sum(max(0, len(group) - 1) for group in groups.values()),
        "largest_copy_count": max((len(group) for group in groups.values()), default=0),
        "missing_broadcast_id_rows_by_event": sorted_counter(missing_by_event),
        "event_id_misuse_rows_by_event": sorted_counter(event_id_misuse),
        "event_id_misuse_examples": event_id_examples,
        "groups": [
            {
                "build": key[0], "seed": key[1], "event": key[2], "broadcast_id": key[3],
                "copy_count": len(group),
                "recipients": sorted({tester(row) or "<missing>" for row in group}),
            }
            for key, group in sorted(groups.items(), key=lambda item: (str(item[0][2]), str(item[0][3])))
        ],
    }
    unique_rows: list[dict] = []
    for group in groups.values():
        unique_rows.append(sorted(group, key=wall_order_key)[0])
    return summary, unique_rows


def pickup_analysis(rows: list[dict], pickup_entries: dict, location_categories: dict[str, set[str]]) -> dict:
    events = [row for row in rows if row.get("event") in {"item.pickup", "discard.repick", "foreign.discovered"}]
    by_event = Counter(str(row.get("event")) for row in events)
    by_category: Counter = Counter()
    by_location: Counter = Counter()
    by_item: Counter = Counter()
    own_discard = 0
    unresolved_rows: list[dict] = []
    mismatched_rows: list[dict] = []
    resolution_counts: Counter = Counter()
    for row in events:
        data = data_of(row)
        if row.get("event") != "item.pickup":
            resolution_counts["non_pickup_event"] += 1
            continue
        category = data.get("category") if isinstance(data.get("category"), str) else None
        location = data.get("location_id") if isinstance(data.get("location_id"), str) else None
        item_id = data.get("item_id") if isinstance(data.get("item_id"), str) else "<missing>"
        by_item[item_id] += 1
        if location:
            by_location[location] += 1
        if data.get("own_discard") is True:
            own_discard += 1
        resolution = "row_fields"
        candidates = location_categories.get(location or "", set())
        if data.get("own_discard") is True:
            resolution = "own_discard_row_fields" if category else "own_discard_missing_category"
        elif location and not candidates:
            resolution = "unknown_location"
        elif category and candidates and category not in candidates:
            resolution = "mismatched_category"
        elif not category and len(candidates) == 1:
            category = next(iter(candidates))
            resolution = "map_inferred"
        elif not category and len(candidates) > 1:
            resolution = "ambiguous_without_category"
        elif not category:
            resolution = "missing_category"
        resolution_counts[resolution] += 1
        if category:
            by_category[category] += 1
        else:
            by_category["<unresolved>"] += 1
        detail = {
            "file": row.get("_file"), "line": row.get("_line"), "session_id": row.get("session_id"),
            "tester_id": row.get("tester_id"), "item_id": item_id, "category": category,
            "location_id": location, "resolution": resolution,
        }
        if resolution in {"unknown_location", "mismatched_category", "ambiguous_without_category", "missing_category", "own_discard_missing_category"}:
            unresolved_rows.append(detail)
        if resolution == "mismatched_category":
            mismatched_rows.append(detail)
    return {
        "counts_by_event": sorted_counter(by_event),
        "item_pickup": {
            "by_category": sorted_counter(by_category),
            "by_location": sorted_counter(by_location),
            "by_item_id": sorted_counter(by_item),
            "own_discard_rows": own_discard,
            "resolution_counts": sorted_counter(resolution_counts),
            "unresolved_or_mismatched_rows": len(unresolved_rows),
            "unresolved_or_mismatched_examples": unresolved_rows[:80],
            "mismatched_category_rows": len(mismatched_rows),
        },
    }


def moment_analysis(rows: list[dict], sessions: dict) -> dict:
    moments = [row for row in rows if row.get("event") == "moment.fired"]
    by_moment: dict[str, dict] = {}
    for row in moments:
        moment_id = data_of(row).get("moment_id")
        if not isinstance(moment_id, str) or not moment_id:
            moment_id = "<missing>"
        entry = by_moment.setdefault(moment_id, {"rows": 0, "testers": set(), "first_rows": 0})
        entry["rows"] += 1
        if tester(row) and is_personal_row(row):
            entry["testers"].add(tester(row))
        if data_of(row).get("first") is True:
            entry["first_rows"] += 1
    normalized = {
        moment_id: {
            "rows": entry["rows"],
            "unique_testers": len(entry["testers"]),
            "tester_denominator": sorted(entry["testers"]),
            "first_rows": entry["first_rows"],
        }
        for moment_id, entry in sorted(by_moment.items())
    }
    first_view_rows = [row for row in rows if row.get("event") == "discard.first_view"]
    inspect_rows = [row for row in rows if row.get("event") == "inspect.lore"]
    attack_rows = [row for row in rows if row.get("event") == "attack.in_window"]
    return {
        "moments": normalized,
        "judgement_inputs": {
            "E3_awareness": {
                "discard_first_view_rows": len(first_view_rows),
                "discard_first_view_unique_testers": len({tester(row) for row in first_view_rows if tester(row) and is_personal_row(row)}),
                "inspect_lore_rows": len(inspect_rows),
                "inspect_lore_unique_testers": len({tester(row) for row in inspect_rows if tester(row) and is_personal_row(row)}),
                "attack_in_window_rows": len(attack_rows),
                "denominator_basis": "各moment_idを受け取ったtester_idのdistinct数。session/player分母ではない。",
                "notes": [
                    "気づきの合否は自動決定しない。docs/41 §7判定票で録画・聴取と突合する。",
                    "discard.first_viewは完全な視認証明ではなく、描画/注視/理解を証明しないproxy。",
                ],
            },
            "A2_shader_denominator": sessions.get("shader_denominator", {}),
        },
    }


def event_count_analysis(rows: list[dict]) -> dict:
    personal_rows = [row for row in rows if is_personal_row(row)]
    server_rows = [row for row in rows if tester(row) == "SERVER"]
    missing = [row for row in rows if tester(row) is None]
    return {
        "total_rows": len(rows),
        "personal_rows_excluding_server": len(personal_rows),
        "server_rows_excluded_from_personal_denominators": len(server_rows),
        "missing_tester_rows": len(missing),
        "by_event_all_rows": sorted_counter(Counter(str(row.get("event")) for row in rows)),
        "by_event_personal_rows": sorted_counter(Counter(str(row.get("event")) for row in personal_rows)),
        "by_event_server_rows": sorted_counter(Counter(str(row.get("event")) for row in server_rows)),
    }


def session_analysis(rows: list[dict], unimplemented_effect_types: list[str] | None = None) -> tuple[dict, list[str]]:
    unimplemented_effect_types = unimplemented_effect_types or []
    grouped: dict[tuple[str, str, str, str], list[dict]] = defaultdict(list)
    invalid_rows = []
    for row in rows:
        key = session_key(row)
        if key is None or tester(row) == "SERVER":
            invalid_rows.append(row)
            continue
        grouped[key].append(row)
    output: dict[str, dict] = {}
    warnings: list[str] = []
    shader_included: list[str] = []
    shader_excluded: list[dict] = []
    for key, original in sorted(grouped.items()):
        sorted_rows = sort_session_rows(original)
        label = "/".join(key)
        events = Counter(str(row.get("event")) for row in sorted_rows)
        times, terminals = session_times(sorted_rows)
        first_wall = next((wall_ms(row) for row in sorted_rows if wall_ms(row) is not None), None)
        last_wall = next((wall_ms(row) for row in reversed(sorted_rows) if wall_ms(row) is not None), None)
        terminal_events = sorted_counter(Counter(str(row.get("event")) for row in terminals))
        closed = bool(terminals)
        if not closed:
            warnings.append(f"unclosed_session: {label}")
        if len(terminals) > 1 or (len(terminals) == 1 and len(set(str(row.get("event")) for row in terminals)) > 1):
            warnings.append(f"multiple_terminal_events: {label}")
        if times["overlapping_login_rows"]:
            warnings.append(f"overlapping_login_without_logout: {label} rows={times['overlapping_login_rows']}")
        if times["unmatched_logout_rows"]:
            warnings.append(f"unmatched_logout_without_open_login: {label} rows={times['unmatched_logout_rows']}")
        if times["negative_duration_rows"]:
            warnings.append(f"negative_session_duration_rows: {label} rows={times['negative_duration_rows']}")
        meta = next((row for row in sorted_rows if row.get("event") == "session.meta"), None)
        config_rows = [row for row in sorted_rows if row.get("event") == "config.state"]
        config = config_rows[-1] if config_rows else meta
        config_data = data_of(config or {})
        config_states = []
        hello_states = []
        for config_row in config_rows:
            data = data_of(config_row)
            state = data.get("shader_state")
            hello = data.get("client_hello_state")
            config_states.append(state if isinstance(state, str) and state else "missing")
            hello_states.append(hello if isinstance(hello, str) and hello else "missing")
        explicit_states = sorted({state for state in config_states if state in {"on", "off"}})
        latest_state = config_data.get("shader_state")
        latest_state_text = latest_state if isinstance(latest_state, str) and latest_state else "missing"
        first_explicit_index = next((index for index, state in enumerate(config_states) if state in {"on", "off"}), None)
        uncertain_after_explicit = (
            first_explicit_index is not None
            and any(state in SHADER_EXCLUDED_STATES for state in config_states[first_explicit_index + 1:])
        )
        if len(explicit_states) == 1 and not uncertain_after_explicit:
            shader_state_text = explicit_states[0]
            shader_resolution = "single_explicit_state"
        elif len(explicit_states) == 1:
            shader_state_text = latest_state_text
            shader_resolution = "explicit_then_unknown"
        elif len(explicit_states) > 1:
            shader_state_text = latest_state_text
            shader_resolution = "mixed_explicit_states"
        else:
            shader_state_text = latest_state_text
            shader_resolution = "no_explicit_state"
        if "received" in hello_states:
            hello_state_text = "received"
        elif hello_states:
            hello_state_text = hello_states[-1]
        else:
            hello = config_data.get("client_hello_state")
            hello_state_text = hello if isinstance(hello, str) and hello else "missing"
        shader_denominator_excluded = len(explicit_states) != 1 or uncertain_after_explicit or hello_state_text in CLIENT_HELLO_EXCLUDED_STATES
        if shader_denominator_excluded:
            if len(explicit_states) > 1:
                exclusion_reason = "on/off両方へ遷移したためA-2の単一条件分母から除外"
            elif uncertain_after_explicit:
                exclusion_reason = "明示状態の後でshader_stateがunknown/missingへ戻ったためA-2分母から除外"
            elif hello_state_text in CLIENT_HELLO_EXCLUDED_STATES:
                exclusion_reason = "client hello未確認のためA-2分母から除外"
            else:
                exclusion_reason = "shader_state unknown/missing/not_implementedのためA-2分母から除外"
            shader_excluded.append({
                "session": label,
                "shader_state": shader_state_text,
                "client_hello_state": hello_state_text,
                "shader_states_seen": config_states,
                "reason": exclusion_reason,
            })
        else:
            shader_included.append(label)
        transfer_enter_zones = Counter(zone(row) or "<missing>" for row in sorted_rows if row.get("event") == "transit.enter")
        transfer_enter_routes = Counter(str(data_of(row).get("route") or "<missing>") for row in sorted_rows if row.get("event") == "transit.enter")
        transfer_exit_routes = Counter(str(data_of(row).get("route") or "<missing>") for row in sorted_rows if row.get("event") == "transit.exit")
        invite_routes = Counter(str(data_of(row).get("route") or "<missing>") for row in sorted_rows if row.get("event") == "invite.fired")
        isle_ids = Counter(str(data_of(row).get("isle_id") or zone(row) or "<missing>") for row in sorted_rows if row.get("event") == "isle.visit")
        isle_visit_kinds = Counter(str(data_of(row).get("visit_kind") or "<missing>") for row in sorted_rows if row.get("event") == "isle.visit")
        lost_start = [row for row in sorted_rows if row.get("event") == "navigation.lost.start"]
        lost_recover = [row for row in sorted_rows if row.get("event") == "navigation.lost.recover"]
        final_stage = [row for row in sorted_rows if row.get("event") == "navigation.lost.final_stage"]
        onset_values = [number(data_of(row).get("onset_ms")) for row in lost_start]
        lost_recover_durations = [number(data_of(row).get("duration_ms")) for row in lost_recover]
        lost_final_durations = [number(data_of(row).get("duration_ms")) for row in final_stage]
        lost_zone_id_counts = Counter(str(data_of(row).get("zone_id") or data_of(row).get("route_id") or "<missing>") for row in lost_start)
        lost_trigger_types = Counter(str(data_of(row).get("trigger_type") or "<missing>") for row in lost_start)
        lost_assist_rows = [row for row in sorted_rows if row.get("event") == "navigation.lost.final_stage"]
        assist_levels = Counter(str(data_of(row).get("lost_assist_level") or "<missing>") for row in lost_assist_rows)
        assist_missing = sum(
            1 for row in lost_assist_rows
            if not isinstance(data_of(row).get("lost_assist_level"), str)
            or data_of(row).get("lost_assist_level") in {"unknown", "missing", "not_implemented"}
        )
        pickup_rows = [row for row in sorted_rows if row.get("event") == "item.pickup"]
        repick_rows = [row for row in sorted_rows if row.get("event") == "discard.repick"]
        small_rows = [row for row in sorted_rows if row.get("event") == "choice.small"]
        small_machine = Counter(str(data_of(row).get("kind") or "<missing>") for row in small_rows)
        small_display = Counter()
        small_unknown = Counter()
        for kind, count in small_machine.items():
            if kind in SMALL_CHOICE_LABELS:
                small_display[SMALL_CHOICE_LABELS[kind]] += count
            else:
                small_unknown[kind] += count
        boss_end = [row for row in sorted_rows if row.get("event") == "boss.fight.end"]
        boss_durations = [number(data_of(row).get("duration_ms")) for row in boss_end]
        molder_rows = [row for row in sorted_rows if row.get("event") == "molder.value"]
        molder_values = [number(data_of(row).get("value")) for row in molder_rows]
        effect_rows = [row for row in sorted_rows if row.get("event") == "molder.effect"]
        decay_rows = [row for row in sorted_rows if row.get("event") == "item.decay"]
        login = events.get("session.login", 0)
        logout = events.get("session.logout", 0)
        perf_rows = [row for row in sorted_rows if row.get("event") == "perf.mspt"]
        fps_null = sum(1 for row in perf_rows if data_of(row).get("fps") is None)
        gen_rows = [row for row in sorted_rows if row.get("event") == "perf.gen"]
        ms_per_chunk_null = sum(1 for row in gen_rows if data_of(row).get("ms_per_chunk") is None)
        ui_open = [row for row in sorted_rows if row.get("event") == "ui.bind.open"]
        ui_close = [row for row in sorted_rows if row.get("event") == "ui.bind.close"]
        ending = next((row for row in sorted_rows if row.get("event") == "choice.ending"), None)
        output[label] = {
            "identity": {"tester_id": key[0], "session_id": key[1], "build": key[2], "seed": key[3]},
            "time": {
                **times,
                "first_wall_ms": first_wall,
                "last_wall_ms": last_wall,
                "terminal_events": terminal_events,
                "closed": closed,
                "unclosed_session_warning": not closed,
            },
            "environment": {
                "shader_state": shader_state_text,
                "shader_name": config_data.get("shader_name"),
                "client_hello_state": hello_state_text,
                "a11y_status": config_data.get("a11y_status"),
                "subtitles_enabled": config_data.get("subtitles_enabled"),
                "render_distance": config_data.get("render_distance"),
                "shader_denominator_excluded": shader_denominator_excluded,
                "shader_states_seen": config_states,
                "shader_state_resolution": shader_resolution,
                "config_state_rows": len(config_rows),
            },
            "events": {
                "counts": sorted_counter(events),
                "missing_wall_ms_rows": sum(1 for row in sorted_rows if wall_ms(row) is None),
            },
            "transfer": {
                "enter": events.get("transit.enter", 0),
                "exit": events.get("transit.exit", 0),
                "enter_zones": sorted_counter(transfer_enter_zones),
                "enter_routes": sorted_counter(transfer_enter_routes),
                "exit_routes": sorted_counter(transfer_exit_routes),
                "invite_routes": sorted_counter(invite_routes),
                "isle_visit_isles": sorted_counter(isle_ids),
                "isle_visit_kinds": sorted_counter(isle_visit_kinds),
                "isle_visit_count_max": max((value for value in (number(data_of(row).get("visit_count")) for row in sorted_rows if row.get("event") == "isle.visit") if value is not None), default=0),
                "deaths": events.get("player.death", 0),
                "respawn_points": events.get("respawn.point", 0),
                "invite_fired": events.get("invite.fired", 0),
            },
            "navigation": {
                "lost_start": len(lost_start),
                "lost_recover": len(lost_recover),
                "lost_final_stage": len(final_stage),
                "lost_zone_ids": sorted_counter(lost_zone_id_counts),
                "lost_trigger_types": sorted_counter(lost_trigger_types),
                "lost_onset_ms": rounded_stats(onset_values),
                "lost_onset_note": "start行にonset_msはない。dwell_90sの滞留条件はtrigger_typeで読み、疑似数値を捏造しない。",
                "lost_recover_duration_ms": rounded_stats(lost_recover_durations),
                "lost_recovery_via": sorted_counter(Counter(str(data_of(row).get("via") or "<missing>") for row in lost_recover)),
                "lost_final_stage_duration_ms": rounded_stats(lost_final_durations),
                "unresolved_lost_starts": max(0, len(lost_start) - len(lost_recover)),
                "lost_assist_levels": sorted_counter(assist_levels),
                "enhanced_lost_assist_missing_or_not_implemented_rows": assist_missing,
            },
            "pickup": {
                "item_pickup": len(pickup_rows),
                "discard_repick": len(repick_rows),
                "own_discard_pickup": sum(1 for row in pickup_rows if data_of(row).get("own_discard") is True),
            },
            "choice_small": {
                "machine_counts": sorted_counter(small_machine),
                "display_counts_ja": sorted_counter(small_display),
                "unknown_kind_counts": sorted_counter(small_unknown),
                "display_mapping": SMALL_CHOICE_LABELS,
            },
            "ui_and_ending": {
                "bind_open": len(ui_open),
                "bind_close": len(ui_close),
                "read_only_open": sum(1 for row in ui_open if data_of(row).get("read_only") is True),
                "close_dwell_ms": rounded_stats(number(data_of(row).get("dwell_ms")) for row in ui_close),
                "choice_ending": data_of(ending).get("choice") if ending else None,
                "choice_deliberation_ms": number(data_of(ending).get("deliberation_ms")) if ending else None,
            },
            "boss": {
                "starts": events.get("boss.fight.start", 0),
                "ends": len(boss_end),
                "results": sorted_counter(Counter(str(data_of(row).get("result") or "<missing>") for row in boss_end)),
                "fight_duration_ms": rounded_stats(boss_durations),
                "telegraph_rows": events.get("boss.telegraph.shown", 0),
                "window_open": events.get("boss.window.open", 0),
                "attack_in_window": events.get("attack.in_window", 0),
            },
            "molder": {
                "value_rows": len(molder_rows),
                "causes": sorted_counter(Counter(str(data_of(row).get("cause") or "<missing>") for row in molder_rows)),
                "final_value": number(data_of(molder_rows[-1]).get("value")) if molder_rows else None,
                "max_value": max((value for value in molder_values if value is not None), default=None),
                "effect_rows": len(effect_rows),
                "effect_types": sorted_counter(Counter(str(data_of(row).get("effect_type") or "<missing>") for row in effect_rows)),
                "effect_actions": sorted_counter(Counter(str(data_of(row).get("action") or "<missing>") for row in effect_rows)),
                "idle_ticks": events.get("idle.tick", 0),
                "item_decay_rows": len(decay_rows),
                "item_decay_causes": sorted_counter(Counter(str(data_of(row).get("cause") or "<missing>") for row in decay_rows)),
                "unimplemented_effect_types": unimplemented_effect_types,
                "unimplemented_effect_note": "未実装effectは架空発火させず、実測0ではなく未実装/欠測として扱う。",
            },
            "performance": {
                "mspt_rows": len(perf_rows),
                "server_mspt_ms": rounded_stats(number(data_of(row).get("mspt")) for row in perf_rows),
                "window_p95_mspt": rounded_stats(number(data_of(row).get("p95_mspt")) for row in perf_rows),
                "window_max_mspt": rounded_stats(number(data_of(row).get("max_mspt")) for row in perf_rows),
                "client_fps": rounded_stats(number(data_of(row).get("fps")) for row in perf_rows),
                "client_fps_missing_rows": fps_null,
                "perf_gen_rows": len(gen_rows),
                "perf_gen_wall_latency_ms": rounded_stats(first_number(data_of(row), "wall_latency_ms", "wall_ms") for row in gen_rows),
                "perf_gen_ms_per_chunk_null_rows": ms_per_chunk_null,
                "perf_gen_measurement_kind": sorted_counter(Counter(str(data_of(row).get("measurement_kind") or "<missing>") for row in gen_rows)),
            },
            "manual_events": {
                "observer_intervention": events.get("observer.intervention", 0),
                "survey_point": events.get("survey.point", 0),
                "player_quit": events.get("player.quit", 0),
            },
        }
    included_state_counts = Counter()
    for label in shader_included:
        included_state_counts[output[label]["environment"]["shader_state"]] += 1
    shader_denominator = {
        "included_sessions": shader_included,
        "included_count": len(shader_included),
        "included_by_shader_state": sorted_counter(included_state_counts),
        "excluded_sessions": shader_excluded,
        "excluded_count": len(shader_excluded),
        "exclusion_rule": "単一のshader_state=on/off かつ client hello確認済みだけをA-2分母へ入れ、unknown/missing/not_implementedとon/off混在sessionは除外する",
    }
    return {"sessions": output, "shader_denominator": shader_denominator}, warnings


def performance_analysis(rows: list[dict]) -> dict:
    server_rows = [row for row in rows if tester(row) == "SERVER"]
    personal_rows = [row for row in rows if is_personal_row(row)]
    server_perf = [row for row in server_rows if row.get("event") == "perf.mspt"]
    personal_perf = [row for row in personal_rows if row.get("event") == "perf.mspt"]
    gen_rows = [row for row in rows if row.get("event") == "perf.gen"]
    null_ms_per_chunk = [row for row in gen_rows if data_of(row).get("ms_per_chunk") is None]
    kind_counts = Counter(str(data_of(row).get("measurement_kind") or "<missing>") for row in gen_rows)
    return {
        "server_perf_mspt": {
            "rows": len(server_perf),
            "server_mspt_ms": rounded_stats(number(data_of(row).get("mspt")) for row in server_perf),
            "window_p95_mspt": rounded_stats(number(data_of(row).get("p95_mspt")) for row in server_perf),
            "window_max_mspt": rounded_stats(number(data_of(row).get("max_mspt")) for row in server_perf),
        },
        "personal_perf_mspt": {
            "rows": len(personal_perf),
            "server_mspt_ms": rounded_stats(number(data_of(row).get("mspt")) for row in personal_perf),
            "window_p95_mspt": rounded_stats(number(data_of(row).get("p95_mspt")) for row in personal_perf),
            "window_max_mspt": rounded_stats(number(data_of(row).get("max_mspt")) for row in personal_perf),
            "by_scene_tag": sorted_counter(Counter(str(data_of(row).get("scene_tag") or "<missing>") for row in personal_perf)),
            "note": "personal sessionのperf.msptはSERVERログではなく、そのplayer/scene条件つきのserver性能観測としてT-1分母へ使う。",
        },
        "client_fps": rounded_stats(number(data_of(row).get("fps")) for row in personal_perf),
        "client_fps_missing_rows": sum(1 for row in personal_perf if data_of(row).get("fps") is None),
        "perf_gen": {
            "rows": len(gen_rows),
            "wall_latency_ms": rounded_stats(first_number(data_of(row), "wall_latency_ms", "wall_ms") for row in gen_rows),
            "generation_wall_ms": rounded_stats(first_number(data_of(row), "wall_latency_ms", "wall_ms") for row in gen_rows if data_of(row).get("measurement_kind") != "transfer_burst_wall_latency"),
            "transfer_burst_wall_latency_ms": rounded_stats(first_number(data_of(row), "wall_latency_ms", "wall_ms") for row in gen_rows if data_of(row).get("measurement_kind") == "transfer_burst_wall_latency"),
            "measurement_kind": sorted_counter(kind_counts),
            "ms_per_chunk_null_rows": len(null_ms_per_chunk),
            "per_chunk_cpu_note": "ms_per_chunk=nullは厳密per-chunk CPU未実装の欠測であり、0msや成功値へ置き換えない。",
        },
    }


def writer_drop_analysis(rows: list[dict]) -> dict:
    terminal_rows = 0
    terminal_by_session: dict[tuple | str, int] = {}
    cumulative_state: dict[str, dict[str, int]] = defaultdict(lambda: {"last": 0, "total": 0, "resets": 0})
    max_by_tester: dict[str, int] = defaultdict(int)
    for row in sorted(rows, key=wall_order_key):
        dropped = data_of(row).get("writer_dropped_events")
        if not isinstance(dropped, int) or dropped < 0:
            continue
        source = str(row.get("tester_id") or "<missing>")
        state = cumulative_state[source]
        if dropped < state["last"]:
            state["total"] += state["last"]
            state["last"] = dropped
            state["resets"] += 1
        else:
            state["last"] = max(state["last"], dropped)
        max_by_tester[source] = max(max_by_tester[source], dropped)
        if row.get("event") in TERMINAL_EVENTS:
            key = session_key(row) or f"{source}/<missing-session>"
            terminal_by_session[key] = max(terminal_by_session.get(key, 0), dropped)
            terminal_rows += 1
    terminal_by_tester: Counter = Counter()
    for key, dropped in terminal_by_session.items():
        tester_id = key[0] if isinstance(key, tuple) else str(key).split("/", 1)[0]
        terminal_by_tester[tester_id] += dropped
    terminal_total = sum(terminal_by_session.values())
    estimated_by_tester = {}
    reset_counts = {}
    for source, state in cumulative_state.items():
        estimated_by_tester[source] = state["total"] + state["last"]
        reset_counts[source] = state["resets"]
    return {
        "terminal_rows_seen": terminal_rows,
        "writer_dropped_events_total": sum(estimated_by_tester.values()),
        "terminal_reported_total": terminal_total,
        "by_tester": sorted_counter(Counter(estimated_by_tester)),
        "max_observed_by_tester": sorted_counter(Counter(max_by_tester)),
        "generation_reset_counts": sorted_counter(Counter(reset_counts)),
        "terminal_by_tester": sorted_counter(terminal_by_tester),
        "note": "writer dropは欠測上限。dropが1以上のsessionはイベント欠損がある前提で判定票へ注記する。terminalがないsessionでもperf行の累計値から見て、再起動でカウンタが下がった場合は世代ごとの最終値を合算する。terminal報告はsessionごとの最大値を使い、複数terminal行で二重計上しない。",
    }


def boss_world_analysis(unique_shared_rows: list[dict], all_rows: list[dict]) -> dict:
    starts = [row for row in unique_shared_rows if row.get("event") == "boss.fight.start"]
    ends = [row for row in unique_shared_rows if row.get("event") == "boss.fight.end"]
    windows_open = [row for row in unique_shared_rows if row.get("event") == "boss.window.open"]
    attacks = [row for row in unique_shared_rows if row.get("event") == "attack.in_window"]
    telegraphs = [row for row in unique_shared_rows if row.get("event") == "boss.telegraph.shown"]
    boss_events = {"boss.fight.start", "boss.fight.end", "boss.telegraph.shown", "boss.window.open", "boss.window.close", "attack.in_window"}
    observed = [row for row in all_rows if is_personal_row(row) and row.get("event") in boss_events]
    undedupable = [row for row in observed if layer_of(row) == "shared" and dedup_key(row) is None]
    return {
        "basis": "broadcast_idでdedupしたworld共有行。personal行数へSERVERや受信者複写を混ぜない。broadcast_id欠損行はdedup不能として別計上する。",
        "fight_starts": len(starts),
        "fight_ends": len(ends),
        "observed_rows_before_dedup": sorted_counter(Counter(str(row.get("event")) for row in observed)),
        "undedupable_shared_rows": sorted_counter(Counter(str(row.get("event")) for row in undedupable)),
        "results": sorted_counter(Counter(str(data_of(row).get("result") or "<missing>") for row in ends)),
        "fight_duration_ms": rounded_stats(number(data_of(row).get("duration_ms")) for row in ends),
        "telegraph_shown": len(telegraphs),
        "telegraph_duration_ms": rounded_stats(number(data_of(row).get("duration_ms")) for row in telegraphs),
        "window_open": len(windows_open),
        "attack_in_window": len(attacks),
    }


def navigation_world_analysis(rows: list[dict]) -> dict:
    starts = [row for row in rows if row.get("event") == "navigation.lost.start" and is_personal_row(row)]
    recovers = [row for row in rows if row.get("event") == "navigation.lost.recover" and is_personal_row(row)]
    final = [row for row in rows if row.get("event") == "navigation.lost.final_stage" and is_personal_row(row)]
    by_zone = Counter(zone(row) or "<missing>" for row in starts)
    enhanced_missing = sum(
        1 for row in final
        if not isinstance(data_of(row).get("lost_assist_level"), str)
        or data_of(row).get("lost_assist_level") in {"unknown", "missing", "not_implemented"}
    )
    return {
        "lost_start": len(starts),
        "lost_recover": len(recovers),
        "lost_final_stage": len(final),
        "lost_onset_ms": rounded_stats(number(data_of(row).get("onset_ms")) for row in starts),
        "lost_onset_note": "start行にonset_msはない。dwell_90sの滞留条件はtrigger_typeで読み、疑似数値を捏造しない。",
        "lost_trigger_types": sorted_counter(Counter(str(data_of(row).get("trigger_type") or "<missing>") for row in starts)),
        "lost_recover_duration_ms": rounded_stats(number(data_of(row).get("duration_ms")) for row in recovers),
        "lost_recovery_via": sorted_counter(Counter(str(data_of(row).get("via") or "<missing>") for row in recovers)),
        "lost_final_stage_duration_ms": rounded_stats(number(data_of(row).get("duration_ms")) for row in final),
        "lost_zone_ids": sorted_counter(Counter(str(data_of(row).get("zone_id") or data_of(row).get("route_id") or "<missing>") for row in starts)),
        "lost_start_zones": sorted_counter(by_zone),
        "unresolved_lost_starts_lower_bound": max(0, len(starts) - len(recovers)),
        "lost_assist_levels": sorted_counter(Counter(str(data_of(row).get("lost_assist_level") or "<missing>") for row in final)),
        "enhanced_lost_assist_missing_or_not_implemented_rows": enhanced_missing,
        "enhanced_lost_assist_note": "enhanced迷子補助は未実装。180秒早発化や補助強化の効果はこの集計では実測できない。",
    }


def multi_sync_analysis(rows: list[dict]) -> dict:
    sync_rows = [row for row in rows if row.get("event") == "multi.event.sync" and is_personal_row(row)]
    missing_event_id = 0
    invalid_event_id = 0
    duplicate_rows = 0
    duplicate_examples: list[dict] = []
    seen_by_session: dict[tuple, set[str]] = defaultdict(set)
    for row in sync_rows:
        data = data_of(row)
        event_id = data.get("event_id")
        key = session_key(row)
        if event_id is None:
            missing_event_id += 1
            continue
        if not isinstance(event_id, int) or isinstance(event_id, bool) or event_id <= 0:
            invalid_event_id += 1
            continue
        event_id_text = str(event_id)
        if key is not None:
            if event_id_text in seen_by_session[key]:
                duplicate_rows += 1
                if len(duplicate_examples) < 30:
                    duplicate_examples.append({
                        "file": row.get("_file"), "line": row.get("_line"), "session": "/".join(key),
                        "event_id": event_id_text,
                    })
            seen_by_session[key].add(event_id_text)
    return {
        "rows": len(sync_rows),
        "marker_kinds": sorted_counter(Counter(str(data_of(row).get("marker_kind") or "<missing>") for row in sync_rows)),
        "recv_ts_sources": sorted_counter(Counter(str(data_of(row).get("recv_ts_source") or "<missing>") for row in sync_rows)),
        "missing_event_id_rows": missing_event_id,
        "invalid_event_id_rows": invalid_event_id,
        "duplicate_event_id_within_session_rows_observed": duplicate_rows,
        "duplicate_examples": duplicate_examples,
        "rtt_ms": rounded_stats(number(data_of(row).get("rtt_ms")) for row in sync_rows),
        "echo_round_trip_ms": rounded_stats(number(data_of(row).get("echo_round_trip_ms")) for row in sync_rows),
        "estimated_one_way_ms": rounded_stats(number(data_of(row).get("estimated_one_way_ms")) for row in sync_rows),
        "client_apply_delay_ms": rounded_stats(number(data_of(row).get("client_apply_delay_ms")) for row in sync_rows),
        "sync_error_bound_ms": rounded_stats(number(data_of(row).get("sync_error_bound_ms")) for row in sync_rows),
        "note": "event_idはmulti.event.sync専用。shared演出の受信者複写dedupには使わない。server再起動でevent_idは1へ戻りうるため、session内重複は欠測確定ではなく観測値として出す。",
    }


def analyze(inputs: list[str]) -> dict:
    files, input_errors = collect_input_files(inputs)
    rows, ingestion = read_rows(files)
    physical_inversions = count_physical_order_inversions(rows)
    rows = sorted(rows, key=wall_order_key)
    pickup_entries, location_categories = load_pickup_map(input_errors)
    deferred_capabilities, unimplemented_effect_types = load_deferred_capabilities(input_errors)
    event_counts = event_count_analysis(rows)
    broadcast, unique_shared_rows = broadcast_dedup(rows)
    session_result, warnings = session_analysis(rows, unimplemented_effect_types)
    warnings.extend(input_errors)
    missing_top = missing_top_level_counts(rows)
    posthoc_rows = [row for row in rows if data_of(row).get("posthoc") is True]
    manual_rows = [row for row in rows if row.get("event") in {"player.quit", "observer.intervention", "survey.point"}]
    missing_data = {
        "missing_top_level_counts": missing_top["counts"],
        "missing_top_level_examples": missing_top["examples"],
        "partial_line_rows": ingestion["partial_line_rows"],
        "parse_error_rows": ingestion["parse_error_rows"],
        "missing_wall_ms_rows": sum(1 for row in rows if wall_ms(row) is None),
        "unclosed_session_warning_count": sum(1 for warning in warnings if warning.startswith("unclosed_session:")),
        "notes": [
            "partial lineは不完全書込みとしてvalid rowsから外し、欠測へ数える。",
            "parse errorで集計全体は止めず、欠測として件数と先頭例だけを出す。",
        ],
    }
    navigation_result = navigation_world_analysis(rows)
    pickup_result = pickup_analysis(rows, pickup_entries, location_categories)
    moments_result = moment_analysis(rows, session_result)
    boss_result = boss_world_analysis(unique_shared_rows, rows)
    molder_rows = [row for row in rows if row.get("event") == "molder.value" and is_personal_row(row)]
    molder_by_session: dict[str, list[float]] = {}
    for row in molder_rows:
        value = number(data_of(row).get("value"))
        if value is not None:
            molder_by_session.setdefault(session_label(session_key(row)), []).append(value)
    molder_result = {
        "value_rows": len(molder_rows),
        "causes": sorted_counter(Counter(str(data_of(row).get("cause") or "<missing>") for row in molder_rows)),
        "session_final_values": rounded_stats(values[-1] for values in molder_by_session.values() if values),
        "session_max_values": rounded_stats(max(values) for values in molder_by_session.values() if values),
        "effect_rows": sum(1 for row in rows if row.get("event") == "molder.effect" and is_personal_row(row)),
        "effect_types": sorted_counter(Counter(str(data_of(row).get("effect_type") or "<missing>") for row in rows if row.get("event") == "molder.effect" and is_personal_row(row))),
        "effect_actions": sorted_counter(Counter(str(data_of(row).get("action") or "<missing>") for row in rows if row.get("event") == "molder.effect" and is_personal_row(row))),
        "item_decay_rows": sum(1 for row in rows if row.get("event") == "item.decay" and is_personal_row(row)),
        "item_decay_causes": sorted_counter(Counter(str(data_of(row).get("cause") or "<missing>") for row in rows if row.get("event") == "item.decay" and is_personal_row(row))),
        "unimplemented_effect_types": unimplemented_effect_types,
        "unimplemented_effect_note": "正典effectでgameplay未実装のものは架空発火させない。効果の実測ゼロと未実装を区別する。",
    }
    performance_result = performance_analysis(rows)
    multi_sync_result = multi_sync_analysis(rows)
    writer_drop_result = writer_drop_analysis(rows)
    session_time_values = [number(session.get("time", {}).get("session_time_ms")) for session in session_result["sessions"].values()]
    closed_sessions = sum(1 for session in session_result["sessions"].values() if session.get("time", {}).get("closed") is True)
    chapter_clear_rows = sum(1 for row in rows if row.get("event") == "chapter.clear" and is_personal_row(row))
    session_end_rows = sum(1 for row in rows if row.get("event") == "session.end" and is_personal_row(row))
    first_understory_enter_wall: dict[tuple[str, str, str], int] = {}
    ending_choice_wall: dict[tuple[str, str, str], int] = {}
    rows_by_person: dict[tuple[str, str, str], list[dict]] = defaultdict(list)
    lost_counts_by_session = {label: 0 for label in session_result["sessions"]}
    lost_counts_by_person: dict[tuple[str, str, str], int] = {}
    for session in session_result["sessions"].values():
        identity = session.get("identity", {})
        person_key = (str(identity.get("tester_id")), str(identity.get("build")), str(identity.get("seed")))
        lost_counts_by_person.setdefault(person_key, 0)
    final_stage_sessions: set[str] = set()
    lost_zone_occurrences: dict[tuple[str, str, str, str], int] = {}
    same_zone_repeat_rows = 0
    same_zone_repeat_zones: set[str] = set()
    for row in rows:
        key = session_key(row)
        if key is None or not is_personal_row(row):
            continue
        label = session_label(key)
        wall = wall_ms(row)
        event = row.get("event")
        person_key = (str(key[0]), str(key[2]), str(key[3]))
        rows_by_person[person_key].append(row)
        if event == "transit.enter" and wall is not None and person_key not in first_understory_enter_wall:
            first_understory_enter_wall[person_key] = wall
        elif event == "choice.ending" and wall is not None and person_key not in ending_choice_wall:
            ending_choice_wall[person_key] = wall
        elif event == "navigation.lost.start":
            lost_counts_by_session[label] = lost_counts_by_session.get(label, 0) + 1
            lost_counts_by_person[person_key] = lost_counts_by_person.get(person_key, 0) + 1
            zone_id = str(data_of(row).get("zone_id") or zone(row) or "<missing>")
            occurrence_key = (str(key[0]), str(key[2]), str(key[3]), zone_id)
            lost_zone_occurrences[occurrence_key] = lost_zone_occurrences.get(occurrence_key, 0) + 1
            if lost_zone_occurrences[occurrence_key] >= 2:
                same_zone_repeat_rows += 1
                same_zone_repeat_zones.add(zone_id)
        elif event == "navigation.lost.final_stage":
            final_stage_sessions.add(label)
    completion_durations = []
    completion_missing_persons = []
    for key in set(lost_counts_by_person) | set(first_understory_enter_wall) | set(ending_choice_wall):
        start_wall = first_understory_enter_wall.get(key)
        end_wall = ending_choice_wall.get(key)
        label = "/".join(key)
        if start_wall is None or end_wall is None or end_wall < start_wall:
            completion_missing_persons.append(label if start_wall is None or end_wall is None else label + ":wall_order_inverted")
            continue
        grouped_rows: dict[tuple[str, str, str, str], list[dict]] = defaultdict(list)
        for row in rows_by_person.get(key, []):
            row_session_key = session_key(row)
            if row_session_key is not None:
                grouped_rows[row_session_key].append(row)
        intervals: list[tuple[int, int]] = []
        for session_rows in grouped_rows.values():
            intervals.extend(active_wall_intervals(session_rows))
        merged: list[tuple[int, int]] = []
        for interval_start, interval_end in sorted(intervals):
            if merged and interval_start <= merged[-1][1]:
                merged[-1] = (merged[-1][0], max(merged[-1][1], interval_end))
            else:
                merged.append((interval_start, interval_end))
        active_ms = sum(max(0, min(end_wall, interval_end) - max(start_wall, interval_start)) for interval_start, interval_end in merged)
        if any(interval_start <= end_wall and interval_end >= start_wall for interval_start, interval_end in merged):
            completion_durations.append(active_ms)
        else:
            completion_missing_persons.append(label + ":outside_active_session")
    judgement_form_inputs = {
        "pass_fail": "not_determined_by_this_script",
        "E1_completion": {
            "measured": {
                "sessions_total": len(session_result["sessions"]),
                "closed_sessions": closed_sessions,
                "chapter_clear_rows": chapter_clear_rows,
                "session_end_rows": session_end_rows,
                "session_time_ms": rounded_stats(session_time_values),
            },
            "denominator": "personal session全件。SERVER行とtester欠損行を除く。",
            "missing": {
                "unclosed_session_warning_count": missing_data["unclosed_session_warning_count"],
                "writer_dropped_events_total": writer_drop_result["writer_dropped_events_total"],
            },
        },
        "E2_completion_time": {
            "measured": {
                "landing_to_ending_bind_ms": rounded_stats(completion_durations),
                "measured_persons": len(completion_durations),
                "missing_persons": sorted(completion_missing_persons),
                "session_time_ms": rounded_stats(session_time_values),
            },
            "denominator": "transit.enterとchoice.endingの両方があるtester/build/seed。複数sessionをまたぐ場合はlogin/logout/terminalからactive wall timeだけを合成し、offline gapを足さない。OP区間と結末後帰還はsession_time_msの補助内訳として分け、帯域判定はscriptではしない。",
        },
        "E3_awareness": moments_result["judgement_inputs"]["E3_awareness"],
        "E4_pickup_density": {
            "measured": pickup_result["item_pickup"],
            "denominator": {
                "mapped_production_placement_count": len(pickup_entries),
                "basis": "measurement_item_pickup_map.jsonの本番salvage配置。最終的な密度合否はdocs/38 N-ECO-601/602の設計分母と§7で突合する。",
            },
        },
        "E5_lost": {
            "measured": {
                "lost_start_count_per_session": rounded_stats(lost_counts_by_session.values()),
                "lost_start_count_per_person": rounded_stats(lost_counts_by_person.values()),
                "lost_start_rows": sum(lost_counts_by_session.values()),
                "final_stage_session_count": len(final_stage_sessions),
                "same_zone_second_or_later_rows": same_zone_repeat_rows,
                "same_zone_repeat_zone_count": len(same_zone_repeat_zones),
                "same_zone_repeat_zones": sorted(same_zone_repeat_zones),
                "lost_recover_duration_ms": navigation_result["lost_recover_duration_ms"],
                "lost_trigger_types": navigation_result["lost_trigger_types"],
            },
            "denominator": "personal session全件。同一zone二度目はtester/build/seed/zone_id単位で数え、最終段到達0人かの合否はscriptでは決めない。",
        },
        "A2_shader_off": {
            "measured": session_result["shader_denominator"],
            "denominator": "shader_state=off/onかつclient hello確認済みsession。unknown/missing/not_implementedは除外。",
        },
        "T1_performance": {
            "measured": performance_result,
            "denominator": "perf.mspt/perf.genのvalid行。ms_per_chunk=nullはper-chunk CPU欠測として数える。",
        },
        "T7_multi_sync": {
            "measured": multi_sync_result,
            "denominator": "echoが返ったmulti.event.sync行。未返信markerはここに出ないため、scene同期の欠測は別途writer/echo dropと録画で見る。",
        },
    }
    return {
        "analysis_schema_version": 1,
        "inputs": {
            "paths": [str(path) for path in files],
            **ingestion,
        },
        "ordering": {
            "sort_key": "全体およびsession内では ts.wall_ms, ts.tick, input order。物理行順は使わない。",
            "physical_order_wall_inversion_rows": physical_inversions,
            "posthoc_rows": len(posthoc_rows),
            "posthoc_note": "posthoc/manual rowは実時系列へ挿入して解釈し、追記位置では判断しない。",
        },
        "event_counts": event_counts,
        "sessions": session_result["sessions"],
        "shader_denominator": session_result["shader_denominator"],
        "transfers": {
            "personal_rows": len([row for row in rows if is_personal_row(row)]),
            "transit_enter": sum(1 for row in rows if row.get("event") == "transit.enter" and is_personal_row(row)),
            "transit_exit": sum(1 for row in rows if row.get("event") == "transit.exit" and is_personal_row(row)),
            "transit_enter_by_route": sorted_counter(Counter(str(data_of(row).get("route") or "<missing>") for row in rows if row.get("event") == "transit.enter" and is_personal_row(row))),
            "transit_exit_by_route": sorted_counter(Counter(str(data_of(row).get("route") or "<missing>") for row in rows if row.get("event") == "transit.exit" and is_personal_row(row))),
            "deaths": sum(1 for row in rows if row.get("event") == "player.death" and is_personal_row(row)),
            "respawn_points": sum(1 for row in rows if row.get("event") == "respawn.point" and is_personal_row(row)),
            "invite_fired_by_route": sorted_counter(Counter(str(data_of(row).get("route") or "<missing>") for row in rows if row.get("event") == "invite.fired" and is_personal_row(row))),
            "isle_visit_by_isle": sorted_counter(Counter(str(data_of(row).get("isle_id") or zone(row) or "<missing>") for row in rows if row.get("event") == "isle.visit" and is_personal_row(row))),
            "isle_visit_kinds": sorted_counter(Counter(str(data_of(row).get("visit_kind") or "<missing>") for row in rows if row.get("event") == "isle.visit" and is_personal_row(row))),
        },
        "navigation": navigation_result,
        "pickup": pickup_result,
        "moments_and_awareness": moments_result,
        "boss": boss_result,
        "molder": molder_result,
        "performance": performance_result,
        "multi_event_sync": multi_sync_result,
        "broadcast_dedup": broadcast,
        "writer_drops": writer_drop_result,
        "missing_data": missing_data,
        "manual_events": {
            "rows_by_event": sorted_counter(Counter(str(row.get("event")) for row in manual_rows)),
            "posthoc_rows": len(posthoc_rows),
            "note": "player.quit/observer.intervention/survey.pointは手動確定。自動生成として扱わない。",
        },
        "deferred_capabilities": deferred_capabilities,
        "warnings": sorted(set(warnings)),
        "judgement_form_inputs": judgement_form_inputs,
        "judgement_notes": [
            "このscriptは合否を決めない。docs/41 §7判定票へ入れる実測値・分母・欠測だけを出す。",
            "SERVERログは個人分母へ混ぜない。world共有量はbroadcast_id dedup後の行だけで見る。",
            "discard.first_viewはproxyであり、視認・注視・理解の完全な証明ではない。",
        ],
    }


def compact_text(summary: dict) -> str:
    lines = [
        "measurement analysis summary",
        f"input files={summary['inputs']['files']} valid_rows={summary['inputs']['valid_rows']} parse_errors={summary['inputs']['parse_error_rows']} partial_lines={summary['inputs']['partial_line_rows']}",
        f"sessions={len(summary['sessions'])} unclosed={summary['missing_data']['unclosed_session_warning_count']} shader_denominator={summary['shader_denominator']['included_count']} included/{summary['shader_denominator']['excluded_count']} excluded",
        f"broadcast unique={summary['broadcast_dedup']['unique_shared_events']} duplicate_rows_removed={summary['broadcast_dedup']['duplicate_rows_removed']} missing_broadcast_rows={sum(summary['broadcast_dedup']['missing_broadcast_id_rows_by_event'].values())}",
        f"writer_dropped_events={summary['writer_drops']['writer_dropped_events_total']}",
        f"lost start/recover/final={summary['navigation']['lost_start']}/{summary['navigation']['lost_recover']}/{summary['navigation']['lost_final_stage']}",
        f"item_pickup={sum(summary['pickup']['item_pickup']['by_category'].values())} unresolved_or_mismatched={summary['pickup']['item_pickup']['unresolved_or_mismatched_rows']}",
        f"boss starts/ends={summary['boss']['fight_starts']}/{summary['boss']['fight_ends']} results={summary['boss']['results']}",
        "notes: 合否は自動決定しない。discard.first_viewはproxy。SERVERログは個人分母へ混ぜない。",
    ]
    if summary["warnings"]:
        lines.append("warnings:")
        lines.extend(f"- {warning}" for warning in summary["warnings"][:30])
    return "\n".join(lines)


def selftest() -> int:
    fixture = REPO_ROOT / "work/fixtures/measurement_analysis/posthoc_reverse"
    if not fixture.exists():
        print(f"selftest fixtureがありません: {fixture}", file=sys.stderr)
        return 1
    import io
    import contextlib
    buffer = io.StringIO()
    with contextlib.redirect_stdout(buffer):
        code = main_with_args([str(fixture), "--format", "json"])
    if code != 0:
        print("selftest failed: fixture analysis returned non-zero\n" + buffer.getvalue(), file=sys.stderr)
        return 1
    summary = json.loads(buffer.getvalue())
    synthetic_active = active_wall_intervals([
        {"event": "session.login", "ts": {"wall_ms": 100}},
        {"event": "session.logout", "ts": {"wall_ms": 200}},
        {"event": "session.login", "ts": {"wall_ms": 300}},
        {"event": "session.end", "ts": {"wall_ms": 350}},
    ])
    minimal_session_row = {
        "ts": {"tick": 0, "wall_ms": 0},
        "event": "session.meta",
        "tester_id": "T",
        "session_id": "S",
        "build": "B",
        "seed": "seed",
        "dim": "overworld",
        "pos": None,
        "layer": "individual",
        "data": {},
    }
    default_result, _default_warnings = session_analysis([minimal_session_row], None)
    default_label = "/".join(("T", "S", "B", "seed"))
    checks = [
        (sum(end - start for start, end in synthetic_active) == 150, "active wall interval synthesis"),
        (default_result["sessions"][default_label]["molder"]["unimplemented_effect_types"] == [], "session analysis default deferred capability fallback"),
        (summary["inputs"]["partial_line_rows"] == 1, "partial line count"),
        (summary["inputs"]["parse_error_rows"] == 1, "parse error count"),
        (summary["ordering"]["physical_order_wall_inversion_rows"] >= 1, "posthoc physical inversion"),
        (summary["missing_data"]["unclosed_session_warning_count"] == 1, "unclosed session warning"),
        (summary["shader_denominator"]["included_count"] == 1, "shader denominator included"),
        (summary["shader_denominator"]["excluded_count"] == 2, "shader denominator excluded"),
        (any(session.get("environment", {}).get("shader_state_resolution") == "single_explicit_state" for session in summary["sessions"].values()), "unknown startup shader resolves to single explicit state"),
        (any(session.get("environment", {}).get("shader_state_resolution") == "mixed_explicit_states" for session in summary["sessions"].values()), "mixed shader states excluded"),
        (summary["broadcast_dedup"]["duplicate_rows_removed"] == 1, "broadcast dedup"),
        (summary["event_counts"]["server_rows_excluded_from_personal_denominators"] >= 1, "SERVER exclusion"),
        (summary["writer_drops"]["writer_dropped_events_total"] == 2, "writer drops"),
        (summary["pickup"]["item_pickup"]["resolution_counts"].get("map_inferred") == 1, "pickup map inference"),
        ("残す" in json.dumps(summary, ensure_ascii=False), "small choice Japanese mapping"),
        ("proxy" in json.dumps(summary["judgement_notes"], ensure_ascii=False), "first_view proxy note"),
        (summary["multi_event_sync"]["rows"] == 1, "multi sync rows"),
        (summary["multi_event_sync"]["sync_error_bound_ms"]["count"] == 1, "multi sync error stats"),
        (summary["broadcast_dedup"]["event_id_misuse_rows_by_event"].get("choice.small") == 1, "event_id misuse detection"),
        (summary["judgement_form_inputs"]["pass_fail"] == "not_determined_by_this_script", "judgement form non-automatic pass/fail"),
        (summary["judgement_form_inputs"]["E4_pickup_density"]["denominator"]["mapped_production_placement_count"] > 0, "judgement form pickup denominator"),
        (summary["judgement_form_inputs"]["E2_completion_time"]["measured"]["landing_to_ending_bind_ms"]["median"] == 775.0, "judgement form completion duration"),
        (len(summary["judgement_form_inputs"]["E2_completion_time"]["measured"]["missing_persons"]) == 2, "completion missing persons"),
        (summary["judgement_form_inputs"]["E5_lost"]["measured"]["lost_start_rows"] == 3, "judgement form lost rows"),
        (summary["judgement_form_inputs"]["E5_lost"]["measured"]["same_zone_second_or_later_rows"] == 1, "same-zone repeat count"),
        (summary["judgement_form_inputs"]["E5_lost"]["measured"]["final_stage_session_count"] == 2, "final-stage session count"),
        (summary["navigation"]["lost_recover_duration_ms"]["median"] == 45500.0, "lost recovery duration"),
        (summary["navigation"]["lost_zone_ids"].get("moon_forest:main_turn") == 2, "lost zone id aggregation"),
    ]
    failed = [name for ok, name in checks if not ok]
    if failed:
        print("selftest failed: " + ", ".join(failed), file=sys.stderr)
        print(json.dumps(summary, ensure_ascii=False, indent=2)[:6000], file=sys.stderr)
        return 1
    with contextlib.redirect_stdout(io.StringIO()):
        missing_code = main_with_args(["definitely-missing-measurement-input"])
    if missing_code == 0:
        print("selftest failed: missing input unexpectedly succeeded", file=sys.stderr)
        return 1
    print("measurement aggregation selftest passed: posthoc reverse order, partial line, unclosed session, shader exclusion, broadcast dedup, SERVER exclusion, pickup map, and choice mapping are verified")
    return 0


def main_with_args(argv: list[str]) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("inputs", nargs="+", help="measurement jsonlファイルまたはlogs/understory/measurementディレクトリ")
    parser.add_argument("--format", choices=("json", "text"), default="json")
    parser.add_argument("--pretty", action="store_true")
    args = parser.parse_args(argv)
    summary = analyze(args.inputs)
    if args.format == "json":
        print(json.dumps(summary, ensure_ascii=False, indent=2 if args.pretty else None, sort_keys=True))
    else:
        print(compact_text(summary))
    return 0 if summary["inputs"]["files"] > 0 else 2


def main() -> int:
    if len(sys.argv) > 1 and sys.argv[1] == "selftest":
        return selftest()
    return main_with_args(sys.argv[1:])


if __name__ == "__main__":
    raise SystemExit(main())
