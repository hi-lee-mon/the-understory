#!/usr/bin/env python3
"""HG-0107d measurement content lint。

`measurement_triggers/*.json` が docs/40 §1.3 のcanonical 26 M-IDを必須とし、実装済み章の追加M-IDをowner規則付きで許すこと、
`measurement_item_pickup_map.json` が本番salvage_object配置を網羅することを検査する。
"""

from __future__ import annotations

import argparse
import json
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
DATA_ROOT = REPO_ROOT / "mod/src/main/resources/data/understory"
PLACEMENT_ROOT = DATA_ROOT / "understory_content/placements"
DOC40 = REPO_ROOT / "docs/40_vertical_slice_plan.md"
TRIGGER_ROOT = DATA_ROOT / "measurement_triggers"
PICKUP_MAP = DATA_ROOT / "measurement_item_pickup_map.json"
SOUND_CATALOG = DATA_ROOT / "measurement_sound_catalog.json"
SOUNDS_JSON = REPO_ROOT / "mod/src/main/resources/assets/understory/sounds.json"
MEASUREMENT_CONTENT_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementContent.java"

MOMENT_ID = re.compile(r"^\|\s*(M-(?:OP\d+|\d{2}-\d+|V-\d+))\s*\|")
CATEGORIES = {"fragment", "graffiti", "kehan_cp", "kehan_side", "material", "treasure"}
TRIGGER_TYPES = {"domain_hook", "anchor_proximity"}
LAYERS = {"individual", "shared"}
SOUND_LAYERS = {"ui", "world", "event", "ambient", "mob", "music"}
OWNERS = {"hg0107d", "hg0107e", "c204", "c205", "c206", "c207", "c208", "c209"}
CHAPTER_OWNERS = {owner for owner in OWNERS if re.fullmatch(r"c\d+", owner)}
HG0107D_IDS = {
    "M-OP1", "M-OP2",
    *(f"M-00-{i}" for i in range(1, 9)),
    *(f"M-01-{i}" for i in range(1, 7)),
}
HG0107E_IDS = {
    *(f"M-01-{i}" for i in range(7, 14)),
    *(f"M-V-{i}" for i in range(1, 4)),
}


def canonical_moment_ids(errors: list[str]) -> list[str]:
    try:
        lines = DOC40.read_text(encoding="utf-8").splitlines()
    except Exception as exc:
        errors.append(f"docs/40を読めません: {exc}")
        return []
    in_section = False
    ids: list[str] = []
    for line in lines:
        if line.startswith("### 1.3 "):
            in_section = True
            continue
        if in_section and line.startswith("## "):
            break
        if in_section and line.startswith("### ") and not line.startswith("### 1.3 "):
            break
        if in_section:
            match = MOMENT_ID.match(line)
            if match and match.group(1) not in ids:
                ids.append(match.group(1))
    if len(ids) != 26:
        errors.append(f"docs/40 §1.3から26 M-IDを読めません count={len(ids)} ids={ids}")
    return ids


def load_json(path: Path, errors: list[str]):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"JSONを読めません: {path}: {exc}")
        return None


def validate_triggers(errors: list[str]) -> tuple[dict[str, dict], list[str]]:
    canonical = canonical_moment_ids(errors)
    rows: dict[str, dict] = {}
    files = sorted(TRIGGER_ROOT.glob("*.json"))
    if not files:
        errors.append("measurement_triggers/*.json がありません")
    for path in files:
        data = load_json(path, errors)
        if not isinstance(data, dict):
            continue
        if data.get("schema_version") != 1:
            errors.append(f"{path}: schema_versionは1が必要です")
        trigger_rows = data.get("triggers")
        if not isinstance(trigger_rows, list):
            errors.append(f"{path}: triggers配列がありません")
            continue
        for index, row in enumerate(trigger_rows):
            label = f"{path}:triggers[{index}]"
            if not isinstance(row, dict):
                errors.append(f"{label}: objectが必要です")
                continue
            moment_id = row.get("moment_id")
            if not isinstance(moment_id, str) or not moment_id:
                errors.append(f"{label}: moment_idがありません")
                continue
            if moment_id in rows:
                errors.append(f"{label}: moment_idが重複しています: {moment_id}")
            rows[moment_id] = row
            if row.get("type") not in TRIGGER_TYPES:
                errors.append(f"{label}: typeが不正です: {row.get('type')}")
            if row.get("layer") not in LAYERS:
                errors.append(f"{label}: layerが不正です: {row.get('layer')}")
            owner = row.get("owner")
            if owner not in OWNERS:
                errors.append(f"{label}: ownerが不正です: {owner}")
            expected_owner = "hg0107d" if moment_id in HG0107D_IDS else "hg0107e" if moment_id in HG0107E_IDS else None
            if expected_owner and owner != expected_owner:
                errors.append(f"{label}: owner境界が不正です: {moment_id} owner={owner} expected={expected_owner}")
            if row.get("type") == "domain_hook" and not row.get("hook"):
                errors.append(f"{label}: domain_hookにhookがありません")
            if row.get("type") == "anchor_proximity":
                if not row.get("reef") or not row.get("anchor"):
                    errors.append(f"{label}: anchor_proximityにreef/anchorがありません")
                if not isinstance(row.get("radius"), (int, float)) or row.get("radius", 0) <= 0:
                    errors.append(f"{label}: anchor_proximityのradiusが不正です")
                if not isinstance(row.get("dwell_ticks"), int) or row.get("dwell_ticks", -1) < 0:
                    errors.append(f"{label}: anchor_proximityのdwell_ticksが不正です")
            if row.get("hook") == "pickup_placement" and not row.get("placement_id"):
                errors.append(f"{label}: pickup_placementにplacement_idがありません")

    missing = sorted(set(canonical) - set(rows))
    unknown = sorted(set(rows) - set(canonical))
    if missing:
        errors.append(f"trigger tableにdocs/40 §1.3のM-IDが不足しています: {missing}")
    disallowed_unknown = sorted(
        moment_id for moment_id in unknown
        if not (re.fullmatch(r"M-\d{2}-\d+", moment_id) and rows[moment_id].get("owner") in CHAPTER_OWNERS)
    )
    if disallowed_unknown:
        errors.append(f"trigger tableにdocs/40 §1.3へない未知M-IDがあります: {disallowed_unknown}")
    if canonical and len(rows) < 26:
        errors.append(f"trigger tableは少なくとも26件である必要があります count={len(rows)}")
    return rows, canonical


def validate_implemented_owner_parity(errors: list[str]) -> None:
    if not MEASUREMENT_CONTENT_JAVA.exists():
        errors.append(f"MeasurementContent.javaがありません: {MEASUREMENT_CONTENT_JAVA}")
        return
    text = MEASUREMENT_CONTENT_JAVA.read_text(encoding="utf-8")
    match = re.search(r"IMPLEMENTED_OWNERS\s*=\s*Set\.of\(([^)]*)\)", text)
    if not match:
        errors.append("MeasurementContent.javaにIMPLEMENTED_OWNERSがありません")
        return
    java_owners = set(re.findall(r'"([^"]+)"', match.group(1)))
    if java_owners != OWNERS:
        errors.append(
            "measurement trigger ownerのlint集合とruntime implemented集合が一致しません: "
            f"lint={sorted(OWNERS)} java={sorted(java_owners)}"
        )


def production_salvage_ids(errors: list[str]) -> list[str]:
    ids: list[str] = []
    if not PLACEMENT_ROOT.exists():
        errors.append(f"本番配置rootがありません: {PLACEMENT_ROOT}")
        return ids
    for path in sorted(PLACEMENT_ROOT.rglob("*.json")):
        data = load_json(path, errors)
        if isinstance(data, dict) and data.get("type") == "salvage_object":
            ids.append("understory:" + path.relative_to(PLACEMENT_ROOT).with_suffix("").as_posix())
    return ids


def validate_pickup_map(errors: list[str]) -> None:
    data = load_json(PICKUP_MAP, errors)
    if not isinstance(data, dict):
        return
    if data.get("schema_version") != 1:
        errors.append("measurement_item_pickup_map.json: schema_versionは1が必要です")
    entries = data.get("entries")
    if not isinstance(entries, dict):
        errors.append("measurement_item_pickup_map.json: entries objectがありません")
        return
    for placement_id, row in entries.items():
        if not isinstance(row, dict):
            errors.append(f"pickup map entryがobjectではありません: {placement_id}")
            continue
        if row.get("category") not in CATEGORIES:
            errors.append(f"pickup map categoryが不正です: {placement_id} category={row.get('category')}")
        location = row.get("location_id")
        if not isinstance(location, str) or not location or " " in location:
            errors.append(f"pickup map location_idが不正です: {placement_id}")
    salvage_ids = production_salvage_ids(errors)
    missing = sorted(set(salvage_ids) - set(entries))
    unknown = sorted(set(entries) - set(salvage_ids))
    if missing:
        errors.append(f"pickup mapに本番salvage_object配置が不足しています: {missing[:8]} count={len(missing)}")
    if unknown:
        errors.append(f"pickup mapに存在しないsalvage_object配置があります: {unknown[:8]} count={len(unknown)}")


def validate_sound_catalog(errors: list[str]) -> None:
    data = load_json(SOUND_CATALOG, errors)
    sounds = load_json(SOUNDS_JSON, errors)
    if not isinstance(data, dict) or not isinstance(sounds, dict):
        return
    if data.get("schema_version") != 1:
        errors.append("measurement_sound_catalog.json: schema_versionは1が必要です")
    entries = data.get("entries")
    if not isinstance(entries, dict):
        errors.append("measurement_sound_catalog.json: entries objectがありません")
        return
    for sound_id, row in entries.items():
        if not isinstance(sound_id, str) or not sound_id.startswith("understory:") or " " in sound_id:
            errors.append(f"sound catalogのsound idが不正です: {sound_id}")
        if not isinstance(row, dict) or row.get("layer") not in SOUND_LAYERS:
            errors.append(f"sound catalog layerが不正です: {sound_id} layer={row.get('layer') if isinstance(row, dict) else row}")
    expected = {"understory:" + key for key in sounds}
    actual = set(entries)
    missing = sorted(expected - actual)
    unknown = sorted(actual - expected)
    if missing:
        errors.append(f"sound catalogにmod音源が不足しています: {missing[:8]} count={len(missing)}")
    if unknown:
        errors.append(f"sound catalogに存在しない音源があります: {unknown[:8]} count={len(unknown)}")


def validate_trigger_references(rows: dict[str, dict], errors: list[str]) -> None:
    salvage_ids = set(production_salvage_ids(errors))
    for moment_id, row in sorted(rows.items()):
        if row.get("hook") == "pickup_placement":
            placement_id = row.get("placement_id")
            if placement_id not in salvage_ids:
                errors.append(f"trigger tableのpickup_placementが本番配置へ解決できません: {moment_id} placement_id={placement_id}")
        if row.get("type") != "anchor_proximity":
            continue
        reef = row.get("reef", "")
        prefix = "understory:"
        if not reef.startswith(prefix):
            errors.append(f"trigger tableのreefがunderstory namespaceではありません: {moment_id} reef={reef}")
            continue
        reef_path = DATA_ROOT / "understory_content/reef_layouts" / (reef[len(prefix):] + ".json")
        reef_data = load_json(reef_path, errors)
        if not isinstance(reef_data, dict):
            continue
        anchors = reef_data.get("anchors")
        anchor_names = {entry.get("name") for entry in anchors if isinstance(entry, dict)} if isinstance(anchors, list) else set()
        if row.get("anchor") not in anchor_names:
            errors.append(f"trigger tableのanchorがreef layoutへありません: {moment_id} reef={reef} anchor={row.get('anchor')}")


def check() -> int:
    errors: list[str] = []
    rows, _canonical = validate_triggers(errors)
    validate_pickup_map(errors)
    validate_sound_catalog(errors)
    validate_trigger_references(rows, errors)
    validate_implemented_owner_parity(errors)
    if errors:
        for error in errors:
            print(f"FAIL {error}", file=sys.stderr)
        print(f"measurement content check failed errors={len(errors)}", file=sys.stderr)
        return 1
    print("measurement content check passed: canonical 26 M-ID triggers, implemented chapter extras, pickup map, and sound catalog are consistent")
    return 0


def selftest() -> int:
    with tempfile.TemporaryDirectory(prefix="understory-measurement-lint-") as temp:
        copied = Path(temp) / "repo"
        shutil.copytree(REPO_ROOT, copied, ignore=shutil.ignore_patterns(
            ".git", "run", "run-*", ".gradle", "build", "node_modules", "__pycache__"))
        script = copied / "scripts/check_measurement_content.py"

        def run() -> subprocess.CompletedProcess[str]:
            return subprocess.run(
                [sys.executable, str(script), "check"], cwd=copied,
                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)

        if run().returncode != 0:
            print("selftest failed: clean tree did not pass", file=sys.stderr)
            return 1

        trigger_file = copied / "mod/src/main/resources/data/understory/measurement_triggers/chapter01.json"
        trigger_data = json.loads(trigger_file.read_text(encoding="utf-8"))
        trigger_data["triggers"] = [row for row in trigger_data["triggers"] if row.get("moment_id") != "M-OP1"]
        trigger_file.write_text(json.dumps(trigger_data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        missing_result = run()
        if missing_result.returncode == 0 or "不足" not in missing_result.stdout:
            print("selftest failed: missing M-ID was not detected", file=sys.stderr)
            return 1

        shutil.copy2(REPO_ROOT / "mod/src/main/resources/data/understory/measurement_triggers/chapter01.json", trigger_file)
        trigger_data = json.loads(trigger_file.read_text(encoding="utf-8"))
        trigger_data["triggers"].append({"moment_id": "M-X-99", "type": "domain_hook", "hook": "x", "layer": "individual", "owner": "hg0107d"})
        trigger_file.write_text(json.dumps(trigger_data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        unknown_result = run()
        if unknown_result.returncode == 0 or "未知M-ID" not in unknown_result.stdout:
            print("selftest failed: unknown M-ID was not detected", file=sys.stderr)
            return 1

        shutil.copy2(REPO_ROOT / "mod/src/main/resources/data/understory/measurement_triggers/chapter01.json", trigger_file)
        pickup_file = copied / "mod/src/main/resources/data/understory/measurement_item_pickup_map.json"
        pickup_data = json.loads(pickup_file.read_text(encoding="utf-8"))
        pickup_data["entries"].pop(next(iter(pickup_data["entries"])))
        pickup_file.write_text(json.dumps(pickup_data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        pickup_result = run()
        if pickup_result.returncode == 0 or "pickup mapに本番salvage_object配置が不足" not in pickup_result.stdout:
            print("selftest failed: missing pickup mapping was not detected", file=sys.stderr)
            return 1

        shutil.copy2(REPO_ROOT / "mod/src/main/resources/data/understory/measurement_item_pickup_map.json", pickup_file)
        shutil.copy2(REPO_ROOT / "mod/src/main/resources/data/understory/measurement_triggers/chapter01.json", trigger_file)
        trigger_data = json.loads(trigger_file.read_text(encoding="utf-8"))
        for row in trigger_data["triggers"]:
            if row.get("moment_id") == "M-00-1":
                row["anchor"] = "missing_anchor"
        trigger_file.write_text(json.dumps(trigger_data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        anchor_result = run()
        if anchor_result.returncode == 0 or "anchorがreef layoutへありません" not in anchor_result.stdout:
            print("selftest failed: missing anchor reference was not detected", file=sys.stderr)
            return 1

        shutil.copy2(REPO_ROOT / "mod/src/main/resources/data/understory/measurement_triggers/chapter01.json", trigger_file)
        sound_file = copied / "mod/src/main/resources/data/understory/measurement_sound_catalog.json"
        sound_data = json.loads(sound_file.read_text(encoding="utf-8"))
        sound_data["entries"].pop("understory:ui.page.turn", None)
        sound_file.write_text(json.dumps(sound_data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        sound_result = run()
        if sound_result.returncode == 0 or "sound catalogにmod音源が不足" not in sound_result.stdout:
            print("selftest failed: missing sound catalog entry was not detected", file=sys.stderr)
            return 1

        java_file = copied / "mod/src/main/java/com/understory/measurement/MeasurementContent.java"
        java_text = java_file.read_text(encoding="utf-8")
        java_text = re.sub(r'"c205",\s*"c206"', '"c205"', java_text)
        java_file.write_text(java_text, encoding="utf-8")
        owner_result = run()
        if owner_result.returncode == 0 or "ownerのlint集合とruntime implemented集合" not in owner_result.stdout:
            print("selftest failed: implemented owner mismatch was not detected", file=sys.stderr)
            return 1

    print("measurement content lint selftest passed: missing/unknown trigger, missing pickup mapping, broken anchor reference, missing sound, and implemented-owner mismatch fail")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    return check() if args.command == "check" else selftest()


if __name__ == "__main__":
    raise SystemExit(main())
