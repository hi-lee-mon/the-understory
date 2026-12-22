#!/usr/bin/env python3
"""discardStatistics keyの静的lintとselftest。"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST_PATH = ROOT / "work" / "schema" / "discard_statistics_keys.json"
JAVA_ROOT = ROOT / "mod" / "src" / "main" / "java" / "com" / "understory"
STRING_LITERAL_RE = re.compile(r'"((?:\\.|[^"\\])*)"')
TRAILING_NUMERIC_SEGMENT_RE = re.compile(r":\d+$")


def load_manifest() -> dict:
    return json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))


def validate_key(key: str, manifest: dict) -> str | None:
    fixed = set(manifest["fixed_keys"])
    prefixes = manifest["prefixes"]
    if key in fixed:
        return None
    for prefix, rule in prefixes.items():
        if not key.startswith(prefix):
            continue
        suffix = key[len(prefix):]
        if not suffix:
            return "prefixだけでkeyになっていません"
        if key.endswith(":"):
            return "key末尾が未完のprefix形です"
        kind = rule["kind"]
        if kind == "enum":
            if suffix in set(rule["allowed_values"]):
                return None
            return f"許可されていないenum値です: {suffix}"
        if kind == "origin_type_pipe_item_id":
            parts = suffix.split("|")
            if len(parts) != 2:
                return "heap_physicalは <originType>|<itemId> である必要があります"
            origin_type, item_id = parts
            if origin_type not in set(rule["allowed_origin_types"]):
                return f"許可されていないoriginTypeです: {origin_type}"
            if not item_id or ":" not in item_id:
                return "heap_physicalのitemIdが不正です"
            if TRAILING_NUMERIC_SEGMENT_RE.search(key):
                return "itemId後ろへ世代/イベント番号を連ねています"
            return None
        if "|" in suffix:
            return "単純prefix keyへ区切り文字 | を入れています"
        if TRAILING_NUMERIC_SEGMENT_RE.search(key):
            return "key末尾へイベント/世代番号を連ねています"
        return None
    return "許可prefixまたはfixed keyではありません"


def validate_policy(manifest: dict) -> list[str]:
    errors: list[str] = []
    if manifest.get("manifest_version") != 1:
        errors.append(f"{MANIFEST_PATH.relative_to(ROOT)}: manifest_version は1である必要があります")
    for key in manifest.get("fixed_keys", []):
        if not key or ":" in key or key.endswith(":"):
            errors.append(f"fixed keyが不正です: {key}")
    for prefix, rule in manifest.get("prefixes", {}).items():
        if not prefix.endswith(":"):
            errors.append(f"prefixは ':' 終わりである必要があります: {prefix}")
        if rule.get("event_growth") is not False:
            errors.append(f"イベント数比例keyを許可しています: {prefix}")
    return errors


def extract_string_constant_values(path: Path) -> set[str]:
    text = path.read_text(encoding="utf-8")
    return set(re.findall(r'public\s+static\s+final\s+String\s+(?:STAT_|PREFIX_)\w*\s*=\s*"([^"]+)"\s*;', text))


def extract_string_collection(path: Path, constant_name: str) -> set[str]:
    text = path.read_text(encoding="utf-8")
    match = re.search(
        constant_name + r'\s*=\s*(?:Set|List)\.of\((.*?)\)\s*;',
        text,
        re.DOTALL,
    )
    if match is None:
        return set()
    return set(re.findall(r'"([^"]+)"', match.group(1)))


def extract_heap_category_enum(path: Path) -> set[str]:
    text = path.read_text(encoding="utf-8")
    match = re.search(r'(?:private\s+)?enum\s+HeapCategory\s*\{(.*?)(?:private\s+)?final\s+String\s+label', text, re.DOTALL)
    if match is None:
        return set()
    return set(re.findall(r'^\s*([A-Z][A-Z0-9_]*)\s*\(', match.group(1), re.MULTILINE))


def validate_source_policy_alignment(manifest: dict) -> list[str]:
    errors: list[str] = []
    player_discards = JAVA_ROOT / "attachment" / "PlayerDiscards.java"
    classification = JAVA_ROOT / "attachment" / "DiscardClassification.java"
    expected_keys = set(manifest["fixed_keys"]) | set(manifest["prefixes"])
    source_keys = extract_string_constant_values(player_discards)
    if source_keys != expected_keys:
        errors.append(
            "PlayerDiscardsの統計key定数がmanifestと一致しません: "
            f"source_only={sorted(source_keys - expected_keys)}, manifest_only={sorted(expected_keys - source_keys)}"
        )

    physical_rule = manifest["prefixes"]["heap_physical:"]["allowed_origin_types"]
    source_physical = extract_string_collection(classification, "PHYSICAL_ORIGIN_TYPES")
    if source_physical != set(physical_rule):
        errors.append(
            "DiscardClassification.PHYSICAL_ORIGIN_TYPESがmanifestと一致しません: "
            f"source_only={sorted(source_physical - set(physical_rule))}, manifest_only={sorted(set(physical_rule) - source_physical)}"
        )
    small_rule = manifest["prefixes"]["small_choice:"]["allowed_values"]
    if source_physical != set(small_rule):
        errors.append("small_choice許可値がphysical origin typesと一致しません")

    category_rule = manifest["prefixes"]["heap_category:"]["allowed_values"]
    source_categories = extract_string_collection(classification, "HEAP_CATEGORIES")
    if source_categories != set(category_rule):
        errors.append(
            "DiscardClassification.HEAP_CATEGORIESがmanifestと一致しません: "
            f"source_only={sorted(source_categories - set(category_rule))}, manifest_only={sorted(set(category_rule) - source_categories)}"
        )
    heap_service = JAVA_ROOT / "discard" / "DiscardHeapService.java"
    enum_categories = {value.lower() for value in extract_heap_category_enum(heap_service)}
    if enum_categories != source_categories:
        errors.append(
            "DiscardHeapService.HeapCategoryがDiscardClassification.HEAP_CATEGORIESと一致しません: "
            f"enum_only={sorted(enum_categories - source_categories)}, classification_only={sorted(source_categories - enum_categories)}"
        )
    return errors

def scan_java_sources(manifest: dict) -> list[str]:
    errors: list[str] = []
    prefixes = tuple(manifest["prefixes"])
    fixed = set(manifest["fixed_keys"])
    for path in sorted(JAVA_ROOT.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        for match in STRING_LITERAL_RE.finditer(text):
            literal = match.group(1)
            if literal in fixed:
                continue
            if literal in prefixes:
                continue
            interesting = literal.startswith(prefixes) or literal.startswith(("heap_", "small_choice", "discard_event_count"))
            if not interesting:
                continue
            error = validate_key(literal, manifest)
            if error is not None:
                line = text.count("\n", 0, match.start()) + 1
                source_line = text.splitlines()[line - 1]
                if "discard-statistics-lint:ignore" in source_line:
                    continue
                errors.append(f"{path.relative_to(ROOT)}:{line}: 不正なdiscardStatistics key `{literal}`: {error}")
    return errors


def selftest(manifest: dict) -> list[str]:
    valid = [
        "total_count",
        "discard_event_count",
        "heap_non_origin_count",
        "origin_individual_count",
        "item:minecraft:paper",
        "chapter_affinity:chapter01",
        "heap_category:wood",
        "heap_category:soil",
        "heap_category:stone",
        "heap_category:fiber",
        "heap_category:misc",
        "heap_physical:l1_bin|minecraft:paper",
        "heap_physical:molder_material|understory:molder_plank",
        "small_choice:unclassifiable",
    ]
    invalid = [
        "heap_category:liquid",
        "heap_category:wood:3",
        "heap_physical:garbage|minecraft:paper",
        "heap_physical:l1_bin|minecraft:paper:4",
        "small_choice:l1_bin:9",
        "discard_event_count:12",
        "discard_event_12",
        "heap_physical:l1_bin|minecraft:paper|extra",
        "item:minecraft:paper:17",
    ]
    errors: list[str] = []
    for key in valid:
        error = validate_key(key, manifest)
        if error is not None:
            errors.append(f"selftest valid keyがfailしました `{key}`: {error}")
    for key in invalid:
        if validate_key(key, manifest) is None:
            errors.append(f"selftest invalid keyを通しました `{key}`")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    manifest = load_manifest()
    errors = validate_policy(manifest)
    if args.command == "check":
        errors.extend(validate_source_policy_alignment(manifest))
        errors.extend(scan_java_sources(manifest))
    else:
        errors.extend(selftest(manifest))
    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        return 1
    print(f"discard statistics {args.command} passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
