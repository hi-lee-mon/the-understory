#!/usr/bin/env python3
"""The Understory 配置index lint。

loaderへ入る前に、配置ID・root分離・anchor解決・legacy ID追加を機械検査する。
`check` は現行リポジトリを検査し、`selftest` は悪例が必ずfailになることを確認する。
"""

from __future__ import annotations

import argparse
import json
import re
import shutil
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CONTENT_ROOT = REPO_ROOT / "mod/src/main/resources/data/understory/understory_content"
DEFAULT_LEGACY_ALLOWLIST = REPO_ROOT / "work/schema/placement_legacy_ids.txt"
RESOURCE_PATH = re.compile(r"^[a-z0-9_./-]+$")
SUITE_NAME = re.compile(r"^[a-z0-9_-]+$")


def placement_id(root: Path, path: Path) -> str:
    return "understory:" + path.relative_to(root).with_suffix("").as_posix()


def load_json(path: Path, errors: list[str], label: str):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"{label}: JSONを読めません: {path}: {exc}")
        return None


def load_tree(root: Path, errors: list[str], label: str) -> dict[str, tuple[Path, object]]:
    entries: dict[str, tuple[Path, object]] = {}
    if not root.exists():
        return entries
    for path in sorted(root.rglob("*.json")):
        rid = placement_id(root, path)
        error_count = len(errors)
        data = load_json(path, errors, label)
        if data is not None or len(errors) == error_count:
            entries[rid] = (path, data)
    return entries


def is_int(value) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def valid_position(value) -> bool:
    return isinstance(value, dict) and all(is_int(value.get(axis)) for axis in ("x", "y", "z"))


def is_legacy_production_id(rid: str) -> bool:
    return any(segment.startswith("vs") or segment.startswith("s206") for segment in rid.split(":", 1)[1].split("/"))



MIGRATION_HELPER = REPO_ROOT / "mod/src/main/java/com/understory/content/PlacementIdMigration.java"
PRODUCTION_JAVA_ROOT = REPO_ROOT / "mod/src/main/java/com/understory"
LEGACY_PREFIX_TARGETS = (
    ("s206_village_", "chapter01/village/"),
    ("vs20_", "chapter01/drift_beach/"),
    ("vs22_", "chapter01/village/"),
    ("vs23_", "chapter01/moon_forest/"),
    ("vs24_", "chapter01/moon_forest/"),
    ("vs32_", "chapter01/moonlit_islet/"),
    ("vs33_", "chapter01/moon_forest/"),
)


def load_migration_mapping(errors: list[str]) -> dict[str, str]:
    try:
        text = MIGRATION_HELPER.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"配置ID migration helperを読めません: {MIGRATION_HELPER}: {exc}")
        return {}
    match = re.search(r'MAPPING_TEXT\s*=\s*"""\n(.*?)\n\s*"""', text, re.DOTALL)
    if match is None:
        errors.append("配置ID migration helperにMAPPING_TEXTがありません")
        return {}
    mapping: dict[str, str] = {}
    for raw_line in match.group(1).splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split()
        if len(parts) != 2:
            errors.append(f"配置ID migration helperの行が不正です: {line}")
            continue
        if parts[0] in mapping:
            errors.append(f"配置ID migration helperで旧IDが重複しています: {parts[0]}")
        mapping[parts[0]] = parts[1]
    return mapping


def deterministic_canonical_id(legacy_id: str) -> str | None:
    path = legacy_id.split(":", 1)[1] if ":" in legacy_id else legacy_id
    for prefix, target in LEGACY_PREFIX_TARGETS:
        if path.startswith(prefix):
            return "understory:" + target + path[len(prefix):]
    return None


def validate_migration_mapping(production: dict[str, tuple[Path, object]], legacy_lines: list[str], errors: list[str]) -> None:
    mapping = load_migration_mapping(errors)
    if sorted(mapping) != sorted(legacy_lines):
        missing = sorted(set(legacy_lines) - set(mapping))[:4]
        extra = sorted(set(mapping) - set(legacy_lines))[:4]
        errors.append(f"配置ID migration helperとlegacy allowlistが一致しません missing={missing} extra={extra}")
    canonical_values = list(mapping.values())
    if len(canonical_values) != len(set(canonical_values)):
        errors.append("配置ID migration helperのcanonical先に衝突があります")
    for legacy_id, canonical_id in sorted(mapping.items()):
        expected = deterministic_canonical_id(legacy_id)
        if expected != canonical_id:
            errors.append(f"配置ID migrationがdeterministic ruleと一致しません: {legacy_id} -> {canonical_id} expected={expected}")
    current_ids = set(production)
    mapped_ids = set(canonical_values)
    missing = sorted(mapped_ids - current_ids)
    if missing:
        errors.append(f"migration表のcanonical配置IDが本番配置へありません: {missing[:4]}")


def validate_no_legacy_hardcoded_references(legacy_lines: list[str], errors: list[str]) -> None:
    if not PRODUCTION_JAVA_ROOT.exists():
        errors.append(f"本番Java rootがありません: {PRODUCTION_JAVA_ROOT}")
        return
    for path in sorted(PRODUCTION_JAVA_ROOT.rglob("*.java")):
        if "verify" in path.parts or path.name == "PlacementIdMigration.java":
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except Exception as exc:
            errors.append(f"本番Javaを読めません: {path}: {exc}")
            continue
        hits = [legacy_id for legacy_id in legacy_lines if legacy_id in text]
        if hits:
            errors.append(f"legacy exact ID残存: 本番Javaへ配置 migration前IDがあります: {path}: {hits[:3]}")


def validate_content(content_root: Path, legacy_allowlist: Path) -> tuple[list[str], int, int]:
    errors: list[str] = []
    prod_root = content_root / "placements"
    test_root = content_root / "placements_test"
    reef_root = content_root / "reef_layouts"
    production = load_tree(prod_root, errors, "本番配置")
    test = load_tree(test_root, errors, "検証配置")
    reefs = load_tree(reef_root, errors, "環礁layout")

    try:
        legacy_lines = [
            line.strip()
            for line in legacy_allowlist.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#")
        ]
    except Exception as exc:
        errors.append(f"legacy allowlistを読めません: {legacy_allowlist}: {exc}")
        legacy_lines = []
    if len(legacy_lines) != len(set(legacy_lines)):
        errors.append("legacy allowlistに重複IDがあります")
    if legacy_lines != sorted(legacy_lines):
        errors.append("legacy allowlistはID昇順である必要があります")
    for legacy_id in legacy_lines:
        if not legacy_id.startswith("understory:") or not RESOURCE_PATH.fullmatch(legacy_id.split(":", 1)[1]):
            errors.append(f"legacy allowlistのID形式が不正です: {legacy_id}")
        elif not is_legacy_production_id(legacy_id):
            errors.append(f"legacy allowlistにvs*/s206*以外のIDがあります: {legacy_id}")
    legacy_allowed = set(legacy_lines)
    validate_migration_mapping(production, legacy_lines, errors)
    validate_no_legacy_hardcoded_references(legacy_lines, errors)

    if not production:
        errors.append("本番配置rootが空です: placements")

    for rid in production:
        if rid in test:
            errors.append(f"配置ID衝突: 本番rootとtest rootで同じIDがあります: {rid}")

    for rid, (path, data) in sorted(production.items()):
        validate_placement(rid, path, data, reefs, errors, test_placement=False)
        if rid.split(":", 1)[1].startswith("test/"):
            errors.append(f"root混入: 検証testパスを本番placementsへ置いています: {rid}")
        if isinstance(data, dict) and data.get("verification_only") is True:
            errors.append(f"root混入: verification_only配置を本番placementsへ置いています: {rid}")
        if isinstance(data, dict) and "verification_id" in data:
            errors.append(f"root混入: verification_idを本番placementsへ置いています: {rid}")
        if is_legacy_production_id(rid) and rid not in legacy_allowed:
            errors.append(f"legacy ID新規追加: migration前allowlistへない本番IDです: {rid}")

    for rid, (path, data) in sorted(test.items()):
        validate_placement(rid, path, data, reefs, errors, test_placement=True)
        parts = rid.split(":", 1)[1].split("/")
        if len(parts) < 3 or parts[0] != "test" or not parts[1] or not parts[-1]:
            errors.append(f"test ID不正: placements_testはtest/<suite>/<name>.json構造が必要です: {rid}")
            continue
        suite = parts[1]
        if not isinstance(data, dict):
            continue
        if data.get("verification_only") is not True:
            errors.append(f"root混入: placements_testの配置はverification_only=trueが必要です: {rid}")
        verification_id = data.get("verification_id")
        if not isinstance(verification_id, str) or not verification_id:
            errors.append(f"verification_id欠落: placements_testの配置へverification_idが必要です: {rid}")
        elif verification_id != suite:
            errors.append(
                f"verification_id不一致: ID上のsuiteと一致する必要があります: {rid} verification_id={verification_id}"
            )

    return errors, len(production), len(test)


def validate_placement(
    rid: str,
    path: Path,
    data,
    reefs: dict[str, tuple[Path, object]],
    errors: list[str],
    test_placement: bool,
) -> None:
    label = "検証配置" if test_placement else "本番配置"
    path_part = rid.split(":", 1)[1]
    if not RESOURCE_PATH.fullmatch(path_part):
        errors.append(f"{label}: ResourceLocationとして不正なパスです: {rid}")
    if not isinstance(data, dict):
        errors.append(f"{label}: JSON objectではありません: {path}")
        return

    position = data.get("position")
    anchor = data.get("anchor")
    has_position = position is not None
    has_anchor = anchor is not None
    if has_position == has_anchor:
        errors.append(f"{label}: positionとanchorはどちらか一方だけ必要です: {rid}")
    if has_position and not valid_position(position):
        errors.append(f"{label}: positionは整数x/y/zを持つ必要があります: {rid}")
    if has_anchor:
        if not isinstance(anchor, dict):
            errors.append(f"{label}: anchorはobjectである必要があります: {rid}")
        else:
            reef_id = anchor.get("reef")
            anchor_name = anchor.get("name")
            if not isinstance(reef_id, str) or ":" not in reef_id:
                errors.append(f"{label}: anchor.reefはResourceLocation形式が必要です: {rid}")
            elif reef_id not in reefs:
                errors.append(f"{label}: anchor解決失敗: reef layoutがありません: {rid} reef={reef_id}")
            elif not isinstance(anchor_name, str) or not anchor_name:
                errors.append(f"{label}: anchor.nameが必要です: {rid}")
            else:
                reef_data = reefs[reef_id][1]
                reef_anchors = reef_data.get("anchors", []) if isinstance(reef_data, dict) else []
                found = [row for row in reef_anchors if isinstance(row, dict) and row.get("name") == anchor_name]
                if not found:
                    errors.append(f"{label}: anchor解決失敗: reef内にnameがありません: {rid} anchor={anchor_name}")
                elif not valid_position(found[0].get("position")):
                    errors.append(f"{label}: anchor解決失敗: reef anchor positionが整数x/y/zではありません: {rid} anchor={anchor_name}")
            offset = anchor.get("offset", {"x": 0, "y": 0, "z": 0})
            if not valid_position(offset):
                errors.append(f"{label}: anchor.offsetは整数x/y/zを持つ必要があります: {rid}")

    verification_id = data.get("verification_id")
    if verification_id is not None:
        if not isinstance(verification_id, str) or not SUITE_NAME.fullmatch(verification_id) or verification_id == "all":
            errors.append(f"{label}: verification_idはall以外のsuite名である必要があります: {rid} value={verification_id}")


def check(content_root: Path, legacy_allowlist: Path) -> int:
    errors, production_count, test_count = validate_content(content_root, legacy_allowlist)
    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        print(f"placement index check failed: {len(errors)} error(s)")
        return 1
    print(f"placement index check passed: {production_count} production, {test_count} test")
    return 0


def copy_content(source: Path, destination: Path) -> Path:
    target = destination / "understory_content"
    shutil.copytree(source, target)
    return target


def expect_failure(name: str, content_root: Path, needle: str, legacy_allowlist: Path) -> bool:
    errors, _, _ = validate_content(content_root, legacy_allowlist)
    matched = any(needle in error for error in errors)
    status = "PASS" if matched else "FAIL"
    print(f"{status}: {name}")
    if not matched:
        print(f"  expected error containing: {needle}")
        for error in errors[:8]:
            print(f"  actual: {error}")
    return matched


def selftest(content_root: Path, legacy_allowlist: Path) -> int:
    results: list[bool] = []
    with tempfile.TemporaryDirectory(prefix="placement-index-selftest-") as tmp:
        tmp_path = Path(tmp)

        root = copy_content(content_root, tmp_path / "missing-verification-id")
        target = root / "placements_test/test/vs16/world_page.json"
        data = json.loads(target.read_text(encoding="utf-8"))
        data.pop("verification_id", None)
        target.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        results.append(expect_failure("verification_id欠落", root, "verification_id", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "root-collision")
        collision = root / "placements/test/vs35/lifecycle_probe.json"
        collision.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(root / "placements_test/test/vs35/lifecycle_probe.json", collision)
        results.append(expect_failure("本番/test rootのID衝突", root, "配置ID衝突", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "prod-verification-mix")
        shutil.copy2(root / "placements_test/test/vs35/lifecycle_probe.json", root / "placements/vs35_probe_in_prod.json")
        results.append(expect_failure("本番rootへの検証配置混入", root, "root混入", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "unresolved-anchor")
        anchored = None
        for candidate in sorted((root / "placements").rglob("*.json")):
            data = json.loads(candidate.read_text(encoding="utf-8"))
            if isinstance(data, dict) and isinstance(data.get("anchor"), dict):
                anchored = (candidate, data)
                break
        if anchored is None:
            print("FAIL: anchor付きfixtureが見つかりません")
            results.append(False)
        else:
            candidate, data = anchored
            data["anchor"]["name"] = "definitely_missing_anchor"
            candidate.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            results.append(expect_failure("anchor解決失敗", root, "anchor解決失敗", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "legacy-new-id")
        (root / "placements/vs99_new_probe.json").write_text(
            json.dumps(
                {
                    "type": "environment_text",
                    "dimension": "understory:the_understory",
                    "position": {"x": 0, "y": 64, "z": 0},
                    "text": "bad example",
                },
                ensure_ascii=False,
                indent=2,
            )
            + "\n",
            encoding="utf-8",
        )
        results.append(expect_failure("legacy本番IDの新規追加", root, "legacy ID新規追加", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "legacy-nested-new-id")
        nested = root / "placements/chapter01/vs99_nested_probe.json"
        nested.parent.mkdir(parents=True, exist_ok=True)
        nested.write_text(
            json.dumps(
                {
                    "type": "environment_text",
                    "dimension": "understory:the_understory",
                    "position": {"x": 0, "y": 64, "z": 0},
                    "text": "bad example",
                },
                ensure_ascii=False,
                indent=2,
            )
            + "\n",
            encoding="utf-8",
        )
        results.append(expect_failure("nested legacy本番IDの新規追加", root, "legacy ID新規追加", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "suite-mismatch")
        target = root / "placements_test/test/vs35/lifecycle_probe.json"
        data = json.loads(target.read_text(encoding="utf-8"))
        data["verification_id"] = "vs16"
        target.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        results.append(expect_failure("verification_idとsuite不一致", root, "verification_id不一致", legacy_allowlist))

        root = copy_content(content_root, tmp_path / "null-placement")
        target = root / "placements/chapter01/village/archive_note.json"
        target.write_text("null\n", encoding="utf-8")
        results.append(expect_failure("nullの配置ファイル", root, "JSON objectではありません", legacy_allowlist))

    passed = sum(1 for result in results if result)
    if passed == len(results):
        print(f"placement index selftest passed: {passed} bad examples failed as expected")
        return 0
    print(f"placement index selftest failed: {passed}/{len(results)} bad examples failed as expected")
    return 1


def main() -> int:
    parser = argparse.ArgumentParser(description="The Understory placement index lint")
    parser.add_argument("command", choices=("check", "selftest"))
    parser.add_argument("--content-root", type=Path, default=DEFAULT_CONTENT_ROOT)
    parser.add_argument("--legacy-allowlist", type=Path, default=DEFAULT_LEGACY_ALLOWLIST)
    args = parser.parse_args()
    if args.command == "check":
        return check(args.content_root, args.legacy_allowlist)
    return selftest(args.content_root, args.legacy_allowlist)


if __name__ == "__main__":
    sys.exit(main())
