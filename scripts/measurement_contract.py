#!/usr/bin/env python3
"""measurement JSONL contractの共有validator。

`work/measurement/event_contract.json` を権威として、event行の共通top-level、
data required/optional/未知field、primitive型、nullable、enumを検査する。
"""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]
CONTRACT_PATH = REPO_ROOT / "work/measurement/event_contract.json"
ALLOWED_TYPES = {"string", "integer", "number", "boolean", "object", "array", "any"}


def load_contract(path: Path = CONTRACT_PATH) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def json_type(value: Any) -> str:
    if isinstance(value, bool):
        return "boolean"
    if isinstance(value, int):
        return "integer"
    if isinstance(value, float):
        return "number"
    if isinstance(value, str):
        return "string"
    if isinstance(value, dict):
        return "object"
    if isinstance(value, list):
        return "array"
    if value is None:
        return "null"
    return "unknown"


def type_matches(value: Any, expected: str) -> bool:
    actual = json_type(value)
    if expected == "any":
        return actual != "null"
    if expected == "number":
        return actual in {"integer", "number"}
    return actual == expected


def resolve_spec(contract: dict, key: str, spec: Any, label: str, errors: list[str]) -> dict:
    fields = contract.get("fields", {})
    if key not in fields:
        errors.append(f"{label}: field registryに{key}がありません")
        return {"type": "any"}
    base = fields[key]
    if not isinstance(base, dict):
        errors.append(f"{label}: field registry {key} がobjectではありません")
        return {"type": "any"}
    if spec is None:
        spec = {}
    if isinstance(spec, str):
        spec = {"type": spec}
    if not isinstance(spec, dict):
        errors.append(f"{label}: {key} specがobjectではありません")
        return {"type": "any"}
    merged = dict(base)
    merged.update(spec)
    return merged


_CHAPTER_CHOICE_CACHE: list[str] | None = None


def chapter_ending_choices() -> list[str]:
    """HG-0108g：internal_choiceのenumを章schemaから動的に引く。
    本番chaptersとVERIFY時のchapters_test overrideの両方を畳み込み、章IDのhardcodeを持たない。"""
    global _CHAPTER_CHOICE_CACHE
    if _CHAPTER_CHOICE_CACHE is not None:
        return _CHAPTER_CHOICE_CACHE
    choices: set[str] = set()
    content_root = Path("mod/src/main/resources/data/understory/understory_content")
    for root_name in ("chapters", "chapters_test"):
        root = content_root / root_name
        if not root.is_dir():
            continue
        for path in sorted(root.rglob("*.json")):
            try:
                data = json.loads(path.read_text(encoding="utf-8"))
            except Exception:
                continue
            ending = data.get("ending")
            if isinstance(ending, dict):
                for choice in ending.get("choices", []) if isinstance(ending.get("choices"), list) else []:
                    if isinstance(choice, dict) and isinstance(choice.get("id"), str):
                        choices.add(choice["id"])
    _CHAPTER_CHOICE_CACHE = sorted(choices)
    return _CHAPTER_CHOICE_CACHE


def validate_value(value: Any, spec: dict, label: str, errors: list[str]) -> None:
    if value is None:
        if not spec.get("nullable", False):
            errors.append(f"{label}: null不可です")
        return
    expected = spec.get("type", "any")
    if expected not in ALLOWED_TYPES:
        errors.append(f"{label}: 未知typeです: {expected}")
        return
    if not type_matches(value, expected):
        errors.append(f"{label}: type不一致 expected={expected} actual={json_type(value)}")
        return
    enum = spec.get("enum")
    if enum is None and spec.get("enum_source") == "chapter_ending_choices":
        enum = chapter_ending_choices()
    if enum is not None and value not in enum:
        errors.append(f"{label}: enum外です value={value!r} allowed={enum!r}")
    pattern = spec.get("pattern")
    if pattern is not None:
        if not isinstance(value, str):
            errors.append(f"{label}: pattern検査にはstringが必要です")
        elif not re.fullmatch(pattern, value):
            errors.append(f"{label}: pattern外です value={value!r} pattern={pattern!r}")
    object_fields = spec.get("object_fields")
    if expected == "object" and object_fields is not None and isinstance(value, dict):
        if not isinstance(object_fields, dict):
            errors.append(f"{label}: object_fieldsはobjectが必要です")
            return
        for nested_key in sorted(set(value) - set(object_fields)):
            errors.append(f"{label}: 未知object fieldです: {nested_key}")
        for nested_key, nested_spec in sorted(object_fields.items()):
            if nested_key not in value:
                errors.append(f"{label}: object field {nested_key} がありません")
                continue
            if not isinstance(nested_spec, dict):
                errors.append(f"{label}.{nested_key}: object field specはobjectが必要です")
                continue
            validate_value(value.get(nested_key), nested_spec, f"{label}.{nested_key}", errors)


def validate_spec_shape(spec: dict, label: str, errors: list[str]) -> None:
    nullable = spec.get("nullable")
    if nullable is not None and not isinstance(nullable, bool):
        errors.append(f"{label}: nullableはbooleanが必要です")
    enum = spec.get("enum")
    if enum is not None and not isinstance(enum, list):
        errors.append(f"{label}: enumは配列が必要です")
    pattern = spec.get("pattern")
    if pattern is not None:
        try:
            if not isinstance(pattern, str):
                raise TypeError("pattern is not a string")
            re.compile(pattern)
        except (TypeError, re.error) as exc:
            errors.append(f"{label}: patternが不正です: {exc}")
    object_fields = spec.get("object_fields")
    if object_fields is not None:
        if spec.get("type") != "object" or not isinstance(object_fields, dict):
            errors.append(f"{label}: object_fieldsはobject typeのfieldへobjectで定義してください")
        else:
            for nested_key, nested_spec in object_fields.items():
                if not isinstance(nested_spec, dict) or nested_spec.get("type") not in ALLOWED_TYPES:
                    errors.append(f"{label}.object_fields.{nested_key}: typeが不正です")
                    continue
                validate_spec_shape(nested_spec, f"{label}.object_fields.{nested_key}", errors)


def validate_contract_shape(contract: dict) -> list[str]:
    errors: list[str] = []
    if contract.get("schema_version") != 1:
        errors.append("event_contract.json: schema_versionは1が必要です")
    fields = contract.get("fields")
    events = contract.get("events")
    global_optional = contract.get("global_optional_data")
    top = contract.get("top_level")
    if not isinstance(top, dict):
        errors.append("event_contract.json: top_level objectがありません")
        top = {}
    top_required = top.get("required")
    if not isinstance(top_required, list) or any(not isinstance(key, str) for key in top_required):
        errors.append("event_contract.json: top_level.requiredは文字列配列が必要です")
        top_required = []
    top_nullable = top.get("nullable", [])
    if not isinstance(top_nullable, list) or any(not isinstance(key, str) for key in top_nullable):
        errors.append("event_contract.json: top_level.nullableは文字列配列が必要です")
        top_nullable = []
    for key in top_nullable:
        if key not in top_required:
            errors.append(f"event_contract.json: top_level.nullable.{key}がrequiredへありません")
    for key in ("dim_enum", "layer_enum"):
        values = top.get(key)
        if not isinstance(values, list) or not values or any(not isinstance(value, str) or not value for value in values):
            errors.append(f"event_contract.json: top_level.{key}は空でない文字列配列が必要です")
    if not isinstance(fields, dict) or not fields:
        errors.append("event_contract.json: fields objectがありません")
        fields = {}
    if not isinstance(events, dict) or not events:
        errors.append("event_contract.json: events objectがありません")
        events = {}
    if not isinstance(global_optional, list) or any(not isinstance(key, str) for key in global_optional):
        errors.append("event_contract.json: global_optional_dataは文字列配列が必要です")
        global_optional = []
    for key, spec in fields.items():
        if not isinstance(spec, dict):
            errors.append(f"fields.{key}: objectが必要です")
            continue
        if spec.get("type") not in ALLOWED_TYPES:
            errors.append(f"fields.{key}: typeが不正です: {spec.get('type')}")
        validate_spec_shape(spec, f"fields.{key}", errors)
    for key in global_optional:
        if key not in fields:
            errors.append(f"global_optional_data.{key}: field registryにありません")
    for event, row in events.items():
        label = f"events.{event}"
        if not isinstance(row, dict):
            errors.append(f"{label}: objectが必要です")
            continue
        required = row.get("required")
        optional = row.get("optional")
        aggregation = row.get("aggregation")
        conditional_required = row.get("conditional_required", [])
        if not isinstance(required, dict):
            errors.append(f"{label}: required objectがありません")
            required = {}
        if not isinstance(optional, dict):
            errors.append(f"{label}: optional objectがありません")
            optional = {}
        if not isinstance(aggregation, list) or any(not isinstance(key, str) for key in aggregation):
            errors.append(f"{label}: aggregationは文字列配列が必要です")
            aggregation = []
        if not isinstance(conditional_required, list):
            errors.append(f"{label}: conditional_requiredは配列が必要です")
            conditional_required = []
        overlap = sorted(set(required) & set(optional))
        if overlap:
            errors.append(f"{label}: required/optionalが重複しています: {overlap}")
        for key in sorted(set(required) | set(optional)):
            if key not in fields:
                errors.append(f"{label}: field registryに{key}がありません")
                continue
            for section, spec in (("required", required.get(key)), ("optional", optional.get(key))):
                if spec is None:
                    continue
                if not isinstance(spec, (dict, str)):
                    errors.append(f"{label}.{section}.{key}: specはobjectまたはtype文字列が必要です")
                    continue
                merged = resolve_spec(contract, key, spec, f"{label}.{section}", errors)
                if merged.get("type") not in ALLOWED_TYPES:
                    errors.append(f"{label}.{section}.{key}: typeが不正です: {merged.get('type')}")
                validate_spec_shape(merged, f"{label}.{section}.{key}", errors)
        declared = set(required) | set(optional) | set(global_optional)
        for key in aggregation:
            if key not in declared:
                errors.append(f"{label}: aggregation fieldがdata contractへ未宣言です: {key}")
        for index, clause in enumerate(conditional_required):
            clause_label = f"{label}.conditional_required[{index}]"
            if not isinstance(clause, dict):
                errors.append(f"{clause_label}: objectが必要です")
                continue
            when = clause.get("when")
            required_keys = clause.get("required")
            if not isinstance(when, dict) or not when:
                errors.append(f"{clause_label}: when objectがありません")
                when = {}
            if not isinstance(required_keys, list) or any(not isinstance(key, str) for key in required_keys):
                errors.append(f"{clause_label}: requiredは文字列配列が必要です")
                required_keys = []
            for when_key, accepted in when.items():
                if when_key not in declared:
                    errors.append(f"{clause_label}: when fieldがdata contractへ未宣言です: {when_key}")
                if not isinstance(accepted, list) or not accepted:
                    errors.append(f"{clause_label}: when.{when_key}は非空配列が必要です")
            for required_key in required_keys:
                if required_key not in declared:
                    errors.append(f"{clause_label}: required fieldがdata contractへ未宣言です: {required_key}")
    compatibility = contract.get("aggregation_compatibility_fields")
    if not isinstance(compatibility, dict):
        errors.append("event_contract.json: aggregation_compatibility_fields objectがありません")
    exclusions = contract.get("aggregation_static_exclusions")
    if not isinstance(exclusions, list) or any(not isinstance(key, str) for key in exclusions):
        errors.append("event_contract.json: aggregation_static_exclusionsは文字列配列が必要です")
    return errors


def validate_row(row: Any, contract: dict, label: str = "row") -> list[str]:
    errors: list[str] = []
    if not isinstance(row, dict):
        return [f"{label}: JSON objectではありません"]
    top = contract.get("top_level", {})
    required_top = set(top.get("required", []))
    for key in sorted(set(row) - required_top):
        errors.append(f"{label}: 未知top-level fieldです: {key}")
    for key in top.get("required", []):
        if key not in row:
            errors.append(f"{label}: top-level {key} がありません")
    event = row.get("event")
    events = contract.get("events", {})
    if not isinstance(event, str) or event not in events:
        errors.append(f"{label}: 未知eventです: {event!r}")
        return errors
    ts = row.get("ts")
    if not isinstance(ts, dict):
        errors.append(f"{label}: tsはobjectが必要です")
    else:
        for key in sorted(set(ts) - {"tick", "wall_ms"}):
            errors.append(f"{label}: ts.{key}は未知fieldです")
        if not isinstance(ts.get("tick"), int) or isinstance(ts.get("tick"), bool):
            errors.append(f"{label}: ts.tickはintegerが必要です")
        if not isinstance(ts.get("wall_ms"), int) or isinstance(ts.get("wall_ms"), bool):
            errors.append(f"{label}: ts.wall_msはintegerが必要です")
    for key in ("event", "tester_id", "session_id", "build", "seed"):
        if key in row and (not isinstance(row.get(key), str) or not row.get(key)):
            errors.append(f"{label}: top-level {key}は空でないstringが必要です")
    nullable_top = set(top.get("nullable", []))
    dim = row.get("dim")
    if dim is None:
        if "dim" not in nullable_top:
            errors.append(f"{label}: dimはnull不可です")
    elif dim not in top.get("dim_enum", []):
        errors.append(f"{label}: dimが不正です: {dim!r}")
    pos = row.get("pos")
    if pos is None and "pos" not in nullable_top:
        errors.append(f"{label}: posはnull不可です")
    if pos is not None:
        if not isinstance(pos, dict):
            errors.append(f"{label}: posはobjectまたはnullが必要です")
        else:
            for key in sorted(set(pos) - {"x", "y", "z"}):
                errors.append(f"{label}: pos.{key}は未知fieldです")
            for axis in ("x", "y", "z"):
                if not isinstance(pos.get(axis), int) or isinstance(pos.get(axis), bool):
                    errors.append(f"{label}: pos.{axis}はintegerが必要です")
    layer = row.get("layer")
    if layer not in top.get("layer_enum", []):
        errors.append(f"{label}: layerが不正です: {layer!r}")
    data = row.get("data")
    if not isinstance(data, dict):
        errors.append(f"{label}: dataはobjectが必要です")
        return errors
    if dim == "other":
        if not isinstance(data.get("dimension_id"), str) or not data.get("dimension_id"):
            errors.append(f"{label}: dim=otherではdata.dimension_idが必要です")
    elif "dimension_id" in data:
        errors.append(f"{label}: dim=other以外ではdata.dimension_idを出しません")

    event_spec = events[event]
    required = event_spec.get("required", {})
    optional = event_spec.get("optional", {})
    global_optional = set(contract.get("global_optional_data", []))
    for key, spec in required.items():
        if key not in data:
            errors.append(f"{label}:{event}: required data.{key} がありません")
            continue
        merged = resolve_spec(contract, key, spec, f"events.{event}.required", errors)
        validate_value(data.get(key), merged, f"{label}:{event}:data.{key}", errors)
    conditionally_validated: set[str] = set()
    for clause in event_spec.get("conditional_required", []):
        if not isinstance(clause, dict):
            continue
        when = clause.get("when", {})
        if not isinstance(when, dict):
            continue
        if not all(data.get(when_key) in accepted for when_key, accepted in when.items() if isinstance(accepted, list)):
            continue
        for key in clause.get("required", []):
            if key not in data:
                errors.append(f"{label}:{event}: conditional required data.{key} がありません")
                continue
            spec = optional.get(key, required.get(key, {}))
            merged = resolve_spec(contract, key, spec, f"events.{event}.conditional_required", errors)
            validate_value(data.get(key), merged, f"{label}:{event}:data.{key}", errors)
            conditionally_validated.add(key)
    for key, value in sorted(data.items()):
        if key in required or key in conditionally_validated:
            continue
        if key in optional:
            spec = optional[key]
        elif key in global_optional:
            spec = {}
        else:
            errors.append(f"{label}:{event}: 未知data fieldです: {key}")
            continue
        merged = resolve_spec(contract, key, spec, f"events.{event}", errors)
        validate_value(value, merged, f"{label}:{event}:data.{key}", errors)
    return errors


def input_files(inputs: list[str]) -> tuple[list[Path], list[str]]:
    files: list[Path] = []
    errors: list[str] = []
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


def validate_files(files: list[Path], contract: dict) -> tuple[int, list[str]]:
    count = 0
    errors: list[str] = []
    for path in files:
        try:
            lines = path.read_text(encoding="utf-8").splitlines()
        except Exception as exc:
            errors.append(f"{path}: 読み込めません: {exc}")
            continue
        for line_number, line in enumerate(lines, 1):
            if not line.strip():
                continue
            count += 1
            label = f"{path}:{line_number}"
            try:
                row = json.loads(line)
            except json.JSONDecodeError as exc:
                errors.append(f"{label}: JSONとして読めません: {exc}")
                continue
            errors.extend(validate_row(row, contract, label))
    return count, errors
