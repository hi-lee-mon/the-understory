#!/usr/bin/env python3
"""The Understory 章schema/preview/content registry横断lint。

`check` は現行リポジトリを検査し、`selftest` は悪例が必ずfailになることを確認する。
Java loaderとは別に、consumer実装前の宣言データが量産契約を満たすかをfast gateで止める。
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
DEFAULT_SCHEMA_ROOT = REPO_ROOT / "work/schema"
DEFAULT_LOOT_ROOT = REPO_ROOT / "mod/src/main/resources/data/understory"
REGISTRY_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/content/ContentRegistries.java"
ITEMS_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/item/UnderstoryItems.java"
MEASUREMENT_TRIGGER_ROOT = REPO_ROOT / "mod/src/main/resources/data/understory/measurement_triggers"
RESOURCE_ID = re.compile(r"^[a-z0-9_]+:[a-z0-9_./-]+$")
CHAPTER_ID = re.compile(r"^(chapter0[1-5]_[a-z0-9_]+|final_seat)$")
CJK_IDEOGRAPH = re.compile(r"[\u4e00-\u9fff]")

IMPLEMENTATION_STATUSES = {"playable", "planned", "test"}
PROGRESSION_KINDS = {"fixed", "free_order", "unlock_after_free", "final"}
NARRATIVE_FORMS = {"picture_book", "letter", "play", "journal", "poem", "design_document"}
TEXT_FORMS = {"normal", "non_text_sound", "all_hiragana"}
ASSET_STATES = {"planned", "ready"}
STATIC_OWNER_BASE = {"prologue", "shared", "test"}
PLACEMENT_TYPES = {
    "salvage_object", "environment_text", "structure", "npc", "loot_chest",
    "moonlight_streak", "molder_root", "waiting_beast", "sealed_letter",
}

CHAPTER_KEYS = {
    "schema_version", "implementation_status", "canonical_id", "progression", "narrative_form",
    "display_name", "primary_channel", "reefs", "place_sequence", "boss", "rescuer", "ending", "effects",
    "post_clear", "content_metrics", "verification",
}
PROGRESSION_KEYS = {"kind", "order"}
BOSS_KEYS = {"adapter", "entity_id", "arena_anchor", "completion_event"}
ANCHOR_REF_KEYS = {"reef", "name"}
RESCUER_KEYS = {"id", "display_name", "role", "behavior", "source_placement", "home_structure", "destination_anchor"}
ENDING_KEYS = {"fragment_count", "fragment_lore_ids", "blackout", "final_page", "choices"}
BLACKOUT_KEYS = {"duration_ticks", "sound_interval_ticks"}
FINAL_PAGE_KEYS = {"item_id", "title", "bind_target"}
CHOICE_KEYS = {
    "id", "label", "axis", "canonical_text_id", "record_main_line", "body_pages",
    "unchosen_echo", "visual", "effects", "hint",
}
EFFECT_KEYS = {"id", "type", "schema_version", "target_choices", "depends_on", "config"}
POST_CLEAR_KEYS = {"arrival_visual", "measurement_hooks", "village_report_templates"}
REPORT_KEYS = {"id", "canonical_text_id", "frame_text_id", "trigger", "issue_label", "headline", "body_pages", "publish_targets", "frame"}
REPORT_FRAME_KEYS = {"paper_name", "issuer", "intro", "sections", "closing"}
METRICS_KEYS = {"chapter_item_ids"}
VERIFICATION_KEYS = {"suites", "fixtures", "measurement_trigger_files", "notes"}
CUE_KEYS = {"particle", "strength", "duration_ticks"}
PREVIEW_KEYS = {
    "target_chapter", "canonical_text_ids", "narrator_line", "voice_fragment", "base_vocabulary",
    "pages", "text_form", "palette", "scene", "cue", "sound_cue", "binding_note", "illustration", "conditional_variants",
}
ILLUSTRATION_KEYS = {"asset_id", "asset_state", "edge_asset_id"}
VARIANT_KEYS = {"required_lore_ids", "narrator_line", "edge_asset_id"}
LORE_KEYS = {"salvage_item_id", "origin_flag", "page_data", "bind_target", "content_owner", "canon_id", "reading_form"}
PAGE_DATA_KEYS = {"title", "body", "pages", "page_type"}
PLACEMENT_KEYS = {
    "type", "dimension", "position", "anchor", "item_id", "layer", "lore_page_id",
    "target_uuid", "owner_uuid", "owner_name", "discarded_location", "origin_type", "flavor",
    "text", "subject", "text_style", "verification_id", "verification_only", "content_owner", "loot_table", "detour",
}
AFFINITY_RULE_KEYS = {"id", "priority", "match", "chapter", "destination"}
AFFINITY_MATCH_KEYS = {"item_ids", "item_tags"}
AFFINITY_DESTINATION_KEYS = {"reef", "fallback", "defer_until_chunk_load", "slots"}
AFFINITY_SLOT_KEYS = {"id", "anchor", "weight", "capacity_per_owner", "max_per_owner", "guarantee_first"}
FOG_RECT_KEYS = {"id", "x", "z", "width", "length"}
FOG_DENSITY_KEYS = FOG_RECT_KEYS | {"density"}
FOG_SPAWN_KEYS = FOG_RECT_KEYS | {"max_groups"}
FOG_MOB_KEYS = {
    "entity_id", "hp", "group_min", "group_max", "molder_group_bonus", "contact_damage",
    "max_landed_letters_per_zone", "paper_piece_drop_chance", "unanswered_letter_drop_chance",
    "respawn_ticks", "scan_radius",
}
FOG_CHAPTER_KEYS = {
    "reef", "cell_size", "sync_radius_cells", "active_region", "initial_clear_regions",
    "density_regions", "spawn_zones", "renewable_materials", "mob",
}
DYNAMIC_STATE_KEYS = {
    "acquired", "acquired_lore_ids", "completed", "opened", "opened_once", "report_issued",
    "rescued", "ending", "selected_choice", "player_uuid", "owner_uuid_state",
}


def read_json(path: Path, errors: list[str], label: str):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"{label}: JSONを読めません: {path}: {exc}")
        return None


def resource_id(root: Path, path: Path) -> str:
    return "understory:" + path.relative_to(root).with_suffix("").as_posix()


def load_tree(root: Path, errors: list[str], label: str) -> dict[str, tuple[Path, object]]:
    entries: dict[str, tuple[Path, object]] = {}
    if not root.exists():
        return entries
    for path in sorted(root.rglob("*.json")):
        entries[resource_id(root, path)] = (path, read_json(path, errors, label))
    return entries


def valid_resource(value) -> bool:
    return isinstance(value, str) and RESOURCE_ID.fullmatch(value) is not None


def registered_verification_suites() -> set[str]:
    """chapter metadataのsuiteが中央回帰集合から漏れないかだけを見る。実行種別の正本はverification-sets.sh。"""
    path = REPO_ROOT / "scripts/verification-sets.sh"
    try:
        text = path.read_text(encoding="utf-8")
    except OSError:
        return set()
    registered: set[str] = set()
    for array in (
        "UNDERSTORY_NORMAL_REGRESSION_VS",
        "UNDERSTORY_RESTART_REGRESSION_VS",
        "UNDERSTORY_MEASUREMENT_VS",
    ):
        match = re.search(rf"^{re.escape(array)}=\(([^)]*)\)", text, re.MULTILINE)
        if match:
            registered.update(re.findall(r"vs\d+", match.group(1)))
    return registered


def registered_understory_items() -> set[str]:
    try:
        text = ITEMS_JAVA.read_text(encoding="utf-8")
    except Exception:
        return set()
    return set(re.findall(r'ITEMS\.register(?:SimpleBlockItem|Item)\(\s*"([a-z0-9_]+)"', text))


def item_exists(value, registered_items: set[str]) -> bool:
    if not valid_resource(value):
        return False
    namespace, path = value.split(":", 1)
    return namespace != "understory" or path in registered_items


def measurement_hook_ids() -> set[str]:
    hooks: set[str] = set()
    if not MEASUREMENT_TRIGGER_ROOT.exists():
        return hooks
    for path in MEASUREMENT_TRIGGER_ROOT.glob("*.json"):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except Exception:
            continue
        for row in data.get("triggers", []) if isinstance(data, dict) else []:
            if isinstance(row, dict) and isinstance(row.get("hook"), str):
                hooks.add(row["hook"])
    return hooks


def unknown_keys(data: dict, allowed: set[str], label: str, errors: list[str]) -> None:
    for key in sorted(set(data) - allowed):
        errors.append(f"{label}: 未知fieldがあります: {key}")


def require_keys(data: dict, required: set[str], label: str, errors: list[str]) -> None:
    for key in sorted(required - set(data)):
        errors.append(f"{label}: 必須fieldがありません: {key}")


def registry_entries(contract: dict, registry: str) -> dict[str, dict]:
    rows = contract.get("registries", {}).get(registry, {}).get("entries", [])
    return {row.get("id"): row for row in rows if isinstance(row, dict) and isinstance(row.get("id"), str)}


def java_registry_literals() -> dict[str, set[str]]:
    try:
        text = REGISTRY_JAVA.read_text(encoding="utf-8")
    except Exception:
        return {}
    result: dict[str, set[str]] = {}
    for name in ("STRUCTURE_KINDS", "NPC_ROLES", "RESCUER_BEHAVIORS", "GAMEPLAY_ADAPTERS", "ENDING_EFFECT_TYPES"):
        match = re.search(rf"{name}\s*=\s*Set\.of\((.*?)\);", text, re.DOTALL)
        result[name] = set(re.findall(r'"([a-z0-9_]+)"', match.group(1))) if match else set()
    return result


def validate_contract(contract, errors: list[str]) -> None:
    if not isinstance(contract, dict):
        errors.append("content registry contract: JSON objectではありません")
        return
    unknown_keys(contract, {"version", "registries"}, "content registry contract", errors)
    if contract.get("version") != 1:
        errors.append("content registry contract: version=1が必要です")
    registries = contract.get("registries")
    if not isinstance(registries, dict):
        errors.append("content registry contract: registries objectが必要です")
        return
    expected = {"structure_kind", "npc_role", "rescuer_behavior", "gameplay_adapter", "ending_effect_type"}
    if set(registries) != expected:
        errors.append(f"content registry contract: registry種別が一致しません: {sorted(set(registries) ^ expected)}")
    java_sets = java_registry_literals()
    java_map = {
        "structure_kind": "STRUCTURE_KINDS",
        "npc_role": "NPC_ROLES",
        "rescuer_behavior": "RESCUER_BEHAVIORS",
        "gameplay_adapter": "GAMEPLAY_ADAPTERS",
        "ending_effect_type": "ENDING_EFFECT_TYPES",
    }
    for registry in sorted(expected):
        rows = registries.get(registry, {}).get("entries", []) if isinstance(registries.get(registry), dict) else []
        if not isinstance(rows, list) or not rows:
            errors.append(f"content registry contract: {registry}.entriesが空です")
            continue
        seen: set[str] = set()
        java_ids = java_sets.get(java_map[registry], set())
        contract_active_production: set[str] = set()
        for row in rows:
            label = f"content registry contract/{registry}"
            if not isinstance(row, dict):
                errors.append(f"{label}: entryがobjectではありません")
                continue
            unknown_keys(row, {"id", "status", "scope", "target_issue"}, label, errors)
            rid = row.get("id")
            status = row.get("status")
            scope = row.get("scope")
            if not isinstance(rid, str) or not rid or rid in seen:
                errors.append(f"{label}: idが空または重複しています: {rid}")
            seen.add(rid)
            if status not in {"active", "planned"}:
                errors.append(f"{label}: statusが不正です: {rid} status={status}")
            if scope not in {"production", "test"}:
                errors.append(f"{label}: scopeが不正です: {rid} scope={scope}")
            if status == "planned" and not isinstance(row.get("target_issue"), int):
                errors.append(f"{label}: planned entryにはtarget_issueが必要です: {rid}")
            if status == "active" and scope == "production":
                contract_active_production.add(rid)
                if rid not in java_ids:
                    errors.append(f"registry active未登録: {registry}/{rid} がJava registryへありません")
            if scope == "test" and rid in java_ids:
                errors.append(f"test境界違反: test scopeの{registry}/{rid}が本番Java registryへあります")
        missing_in_contract = java_ids - contract_active_production
        if registry in {"structure_kind", "npc_role", "rescuer_behavior"} and missing_in_contract:
            errors.append(f"content registry contract: Java active登録がcontractへありません: {registry}/{sorted(missing_in_contract)}")


def validate_chapters(chapters, reefs, lore_pages, placements, mob_stats, contract, registered_items: set[str], errors: list[str], test_override: bool = False) -> None:
    if "understory:prologue" in chapters or "understory:dummy_next_chapter" in chapters:
        errors.append("章境界違反: prologue/dummy_next_chapterが本番chaptersへ残っています")
    adapter_contract = registry_entries(contract, "gameplay_adapter")
    behavior_contract = registry_entries(contract, "rescuer_behavior")
    structure_contract = registry_entries(contract, "structure_kind")
    effect_contract = registry_entries(contract, "ending_effect_type")
    mob_entity_ids = {
        data.get("entity_id")
        for _, data in mob_stats.values()
        if isinstance(data, dict) and isinstance(data.get("entity_id"), str)
    }
    for rid, (path, data) in sorted(chapters.items()):
        label = f"章schema/{rid}"
        if not isinstance(data, dict):
            errors.append(f"{label}: JSON objectではありません")
            continue
        unknown_keys(data, CHAPTER_KEYS, label, errors)
        require_keys(data, {
            "schema_version", "implementation_status", "canonical_id", "progression", "narrative_form",
            "primary_channel", "reefs", "place_sequence", "effects", "content_metrics", "verification",
        }, label, errors)
        canonical = data.get("canonical_id")
        if data.get("schema_version") != 2:
            errors.append(f"{label}: schema_version=2が必要です")
        if canonical != rid.split(":", 1)[1] or not isinstance(canonical, str) or not CHAPTER_ID.fullmatch(canonical):
            errors.append(f"{label}: canonical_idがファイルIDまたはcanonical章IDと一致しません: {canonical}")
        status = data.get("implementation_status")
        if status not in IMPLEMENTATION_STATUSES:
            errors.append(f"{label}: implementation_statusが不正です: {status}")
        if status == "test":
            errors.append(f"{label}: test章を本番chaptersへ置けません")
        progression = data.get("progression")
        if not isinstance(progression, dict):
            errors.append(f"{label}: progression objectが必要です")
        else:
            unknown_keys(progression, PROGRESSION_KEYS, label + "/progression", errors)
            if progression.get("kind") not in PROGRESSION_KINDS:
                errors.append(f"{label}: progression.kindが不正です: {progression.get('kind')}")
            if not isinstance(progression.get("order"), int) or isinstance(progression.get("order"), bool):
                errors.append(f"{label}: progression.orderは整数が必要です")
        if data.get("narrative_form") not in NARRATIVE_FORMS:
            errors.append(f"{label}: narrative_formが不正です: {data.get('narrative_form')}")
        if data.get("primary_channel") not in {f"C{number}" for number in range(1, 9)}:
            errors.append(f"{label}: primary_channelが不正です: {data.get('primary_channel')}")
        reef_ids = data.get("reefs")
        if not isinstance(reef_ids, list):
            errors.append(f"{label}: reefsは配列が必要です")
            reef_ids = []
        anchor_names: set[str] = set()
        for reef_id in reef_ids:
            if not valid_resource(reef_id):
                errors.append(f"{label}: reef参照がResourceLocationではありません: {reef_id}")
            elif reef_id not in reefs:
                errors.append(f"{label}: reef参照を解決できません: {reef_id}")
            else:
                reef_data = reefs[reef_id][1]
                if isinstance(reef_data, dict):
                    anchor_names.update(
                        row.get("name") for row in reef_data.get("anchors", [])
                        if isinstance(row, dict) and isinstance(row.get("name"), str)
                    )
        if not isinstance(data.get("place_sequence"), list):
            errors.append(f"{label}: place_sequenceは配列が必要です")
        for place in data.get("place_sequence", []) if isinstance(data.get("place_sequence"), list) else []:
            if not isinstance(place, str) or place not in anchor_names:
                errors.append(f"{label}: place_sequenceがreef anchorへ解決できません: {place}")
        effects = data.get("effects")
        if not isinstance(effects, list):
            errors.append(f"{label}: effectsは配列が必要です")
            effects = []
        effect_ids: set[str] = set()
        for effect in effects:
            effect_label = label + "/effects"
            if not isinstance(effect, dict):
                errors.append(f"{effect_label}: effectがobjectではありません")
                continue
            unknown_keys(effect, EFFECT_KEYS, effect_label, errors)
            require_keys(effect, {"id", "type", "schema_version", "target_choices"}, effect_label, errors)
            effect_id = effect.get("id")
            effect_type = effect.get("type")
            if not isinstance(effect_id, str) or not effect_id or effect_id in effect_ids:
                errors.append(f"{effect_label}: idが空または重複しています: {effect_id}")
            effect_ids.add(effect_id)
            if effect_type not in effect_contract:
                errors.append(f"registry参照失敗: ending_effect_type/{effect_type} がcontractへありません: {rid}")
            if not isinstance(effect.get("schema_version"), int) or isinstance(effect.get("schema_version"), bool) or effect.get("schema_version") < 1:
                errors.append(f"{effect_label}: schema_versionは1以上の整数が必要です: {effect_id}")
            if not isinstance(effect.get("target_choices", []), list) or not all(isinstance(x, str) and x for x in effect.get("target_choices", [])):
                errors.append(f"{effect_label}: target_choicesは選択肢IDの配列が必要です: {effect_id}")
            if not isinstance(effect.get("depends_on", []), list):
                errors.append(f"{effect_label}: depends_onは配列が必要です: {effect_id}")
            if "config" in effect and not isinstance(effect.get("config"), dict):
                errors.append(f"{effect_label}: configはobjectが必要です: {effect_id}")
        for effect in effects:
            if isinstance(effect, dict) and isinstance(effect.get("depends_on", []), list):
                for dep in effect.get("depends_on", []):
                    if dep not in effect_ids:
                        errors.append(f"{label}: effect depends_onを解決できません: {effect.get('id')} -> {dep}")
        dependency_graph = {
            effect.get("id"): [dep for dep in effect.get("depends_on", []) if dep in effect_ids]
            for effect in effects if isinstance(effect, dict) and isinstance(effect.get("id"), str)
        }
        visiting: set[str] = set()
        visited: set[str] = set()
        def visit_effect(effect_id: str, chain: list[str]) -> None:
            if effect_id in visited:
                return
            if effect_id in visiting:
                errors.append(f"{label}: effect depends_onが循環しています: {' -> '.join(chain + [effect_id])}")
                return
            visiting.add(effect_id)
            for dep in dependency_graph.get(effect_id, []):
                visit_effect(dep, chain + [effect_id])
            visiting.remove(effect_id)
            visited.add(effect_id)
        for effect_id in sorted(dependency_graph):
            visit_effect(effect_id, [])
        boss = data.get("boss")
        if boss is not None:
            if not isinstance(boss, dict):
                errors.append(f"{label}: boss objectが必要です")
            else:
                unknown_keys(boss, BOSS_KEYS, label + "/boss", errors)
                require_keys(boss, {"adapter", "entity_id"}, label + "/boss", errors)
                if boss.get("adapter") not in adapter_contract:
                    errors.append(f"registry参照失敗: gameplay_adapter/{boss.get('adapter')} がcontractへありません: {rid}")
                # test overrideのboss entityはadapter注入で完結し実体を持たないため、mob_stats要件を外す。
                # 実第2章では実ボスとmob_statsが必要（Issue #140側）。
                if status == "playable" and not test_override and boss.get("entity_id") not in mob_entity_ids:
                    errors.append(f"{label}: playable章のboss entityがmob_statsへありません: {boss.get('entity_id')}")
                arena = boss.get("arena_anchor")
                if arena is not None:
                    if not isinstance(arena, dict):
                        errors.append(f"{label}: boss.arena_anchor objectが必要です")
                    else:
                        unknown_keys(arena, ANCHOR_REF_KEYS, label + "/boss/arena_anchor", errors)
                        reef_data = reefs.get(arena.get("reef"), (None, None))[1]
                        names = {
                            row.get("name") for row in reef_data.get("anchors", [])
                            if isinstance(row, dict) and isinstance(row.get("name"), str)
                        } if isinstance(reef_data, dict) else set()
                        if arena.get("name") not in names:
                            errors.append(f"{label}: boss arena_anchorを解決できません: {arena.get('reef')}/{arena.get('name')}")
        rescuer = data.get("rescuer")
        if rescuer is not None:
            if not isinstance(rescuer, dict):
                errors.append(f"{label}: rescuer objectが必要です")
            else:
                unknown_keys(rescuer, RESCUER_KEYS, label + "/rescuer", errors)
                require_keys(rescuer, {"id", "display_name"}, label + "/rescuer", errors)
                behavior = rescuer.get("behavior")
                if behavior and behavior not in behavior_contract:
                    errors.append(f"registry参照失敗: rescuer_behavior/{behavior} がcontractへありません: {rid}")
                if status == "playable" and not behavior:
                    errors.append(f"{label}: playable章のrescuer behaviorが必要です")
                role = rescuer.get("role")
                npc_contract = registry_entries(contract, "npc_role")
                if role and role not in npc_contract:
                    errors.append(f"registry参照失敗: npc_role/{role} がcontractへありません: {rid}")
                source_placement = rescuer.get("source_placement")
                if source_placement:
                    if not valid_resource(source_placement) or source_placement not in placements:
                        errors.append(f"{label}: rescuer source_placementを解決できません: {source_placement}")
                elif status == "playable":
                    errors.append(f"{label}: playable章のrescuer source_placementが必要です")
                if status == "playable" and not role:
                    errors.append(f"{label}: playable章のrescuer roleが必要です")
                home_structure = rescuer.get("home_structure")
                if home_structure and home_structure not in structure_contract:
                    errors.append(f"registry参照失敗: structure_kind/{home_structure} がcontractへありません: {rid}")
                destination = rescuer.get("destination_anchor")
                if destination is not None:
                    if not isinstance(destination, dict):
                        errors.append(f"{label}: rescuer.destination_anchor objectが必要です")
                    else:
                        unknown_keys(destination, ANCHOR_REF_KEYS, label + "/rescuer/destination_anchor", errors)
                        reef_data = reefs.get(destination.get("reef"), (None, None))[1]
                        names = {
                            row.get("name") for row in reef_data.get("anchors", [])
                            if isinstance(row, dict) and isinstance(row.get("name"), str)
                        } if isinstance(reef_data, dict) else set()
                        if destination.get("name") not in names:
                            errors.append(f"{label}: rescuer destination_anchorを解決できません: {destination.get('reef')}/{destination.get('name')}")
                elif status == "playable":
                    errors.append(f"{label}: playable章のrescuer destination_anchorが必要です")
        ending = data.get("ending")
        if status == "playable" and not isinstance(ending, dict):
            errors.append(f"{label}: playable章にはendingが必要です")
        if status == "planned" and ending is not None:
            errors.append(f"{label}: planned章を未完成のplayable章扱いするendingを置けません")
        if isinstance(ending, dict):
            unknown_keys(ending, ENDING_KEYS, label + "/ending", errors)
            require_keys(ending, {"fragment_count", "fragment_lore_ids", "blackout", "final_page", "choices"}, label + "/ending", errors)
            fragment_lore_ids = ending.get("fragment_lore_ids")
            if not isinstance(fragment_lore_ids, list) or not fragment_lore_ids or len(fragment_lore_ids) != len(set(fragment_lore_ids)):
                errors.append(f"{label}: ending.fragment_lore_idsは重複のない配列が必要です")
                fragment_lore_ids = []
            else:
                for lore_id in fragment_lore_ids:
                    if not valid_resource(lore_id) or lore_id not in lore_pages:
                        errors.append(f"{label}: ending fragment lore参照を解決できません: {lore_id}")
            blackout = ending.get("blackout")
            if not isinstance(blackout, dict):
                errors.append(f"{label}: ending.blackout objectが必要です")
            else:
                unknown_keys(blackout, BLACKOUT_KEYS, label + "/ending/blackout", errors)
                duration = blackout.get("duration_ticks")
                interval = blackout.get("sound_interval_ticks")
                if not isinstance(duration, int) or isinstance(duration, bool) or duration < 1:
                    errors.append(f"{label}: blackout.duration_ticksは1以上の整数が必要です")
                if not isinstance(interval, int) or isinstance(interval, bool) or interval < 1 or (isinstance(duration, int) and interval > duration):
                    errors.append(f"{label}: blackout.sound_interval_ticksはduration以下の1以上の整数が必要です")
            final_page = ending.get("final_page")
            if not isinstance(final_page, dict):
                errors.append(f"{label}: ending.final_page objectが必要です")
            else:
                unknown_keys(final_page, FINAL_PAGE_KEYS, label + "/ending/final_page", errors)
                require_keys(final_page, {"item_id", "title", "bind_target"}, label + "/ending/final_page", errors)
                if not item_exists(final_page.get("item_id"), registered_items):
                    errors.append(f"{label}: final_page item参照を解決できません: {final_page.get('item_id')}")
            choices = ending.get("choices", [])
            if not isinstance(choices, list) or not choices:
                errors.append(f"{label}: ending.choicesが必要です")
                choices = []
            choice_ids: set[str] = set()
            for choice in choices:
                choice_label = label + "/ending/choices"
                if not isinstance(choice, dict):
                    errors.append(f"{choice_label}: choiceがobjectではありません")
                    continue
                unknown_keys(choice, CHOICE_KEYS, choice_label, errors)
                require_keys(choice, {
                    "id", "label", "axis", "canonical_text_id", "record_main_line", "body_pages",
                    "unchosen_echo", "visual", "effects",
                }, choice_label, errors)
                for key in ("label", "axis", "canonical_text_id", "record_main_line", "unchosen_echo"):
                    if key in choice and (not isinstance(choice.get(key), str) or not choice.get(key)):
                        errors.append(f"{choice_label}: {key}は非空文字列が必要です: {choice.get('id')}")
                if "canonical_text_id" in choice and isinstance(choice.get("canonical_text_id"), str) and not choice.get("canonical_text_id", "").startswith("TX-"):
                    errors.append(f"{choice_label}: canonical_text_idがTX-IDではありません: {choice.get('canonical_text_id')}")
                if "body_pages" in choice and (not isinstance(choice.get("body_pages"), list) or not all(isinstance(row, str) for row in choice.get("body_pages", []))):
                    errors.append(f"{choice_label}: body_pagesは文字列配列が必要です: {choice.get('id')}")
                if "visual" in choice and not isinstance(choice.get("visual"), dict):
                    errors.append(f"{choice_label}: visualはobjectが必要です: {choice.get('id')}")
                if "effects" in choice and (not isinstance(choice.get("effects"), list) or not all(isinstance(row, str) and row for row in choice.get("effects", []))):
                    errors.append(f"{choice_label}: effectsはeffect ID配列が必要です: {choice.get('id')}")
                cid = choice.get("id")
                if not isinstance(cid, str) or not cid or cid in choice_ids:
                    errors.append(f"{choice_label}: idが空または重複しています: {cid}")
                choice_ids.add(cid)
                for effect_id in choice.get("effects", []) if isinstance(choice.get("effects", []), list) else []:
                    if effect_id not in effect_ids:
                        errors.append(f"{label}: choice effect参照を解決できません: {cid} -> {effect_id}")
            for effect in effects:
                if not isinstance(effect, dict) or not isinstance(effect.get("id"), str):
                    continue
                effect_id = effect.get("id")
                targets = effect.get("target_choices", [])
                if not targets:
                    errors.append(f"{label}: effect target_choicesが空です: {effect_id}")
                    continue
                unknown_targets = sorted(set(targets) - choice_ids)
                if unknown_targets:
                    errors.append(f"{label}: effect target_choicesをchoiceへ解決できません: {effect_id} -> {unknown_targets}")
                referenced_by = {
                    choice.get("id") for choice in choices
                    if isinstance(choice, dict) and isinstance(choice.get("effects", []), list) and effect_id in choice.get("effects", [])
                }
                if not unknown_targets and set(targets) != referenced_by:
                    errors.append(f"{label}: effect target_choicesとchoice effect参照が一致しません: {effect_id}")
            fragment_count = ending.get("fragment_count")
            if not isinstance(fragment_count, int) or isinstance(fragment_count, bool) or fragment_count < 0:
                errors.append(f"{label}: ending.fragment_countは0以上の整数です")
            elif isinstance(fragment_lore_ids, list) and fragment_count != len(fragment_lore_ids):
                errors.append(f"{label}: ending.fragment_countとfragment_lore_ids件数が一致しません")
        post_clear = data.get("post_clear")
        report_template_ids: set[str] = set()
        if post_clear is not None:
            if not isinstance(post_clear, dict):
                errors.append(f"{label}: post_clear objectが必要です")
            else:
                unknown_keys(post_clear, POST_CLEAR_KEYS, label + "/post_clear", errors)
                hooks = post_clear.get("measurement_hooks", {})
                if hooks is not None and not isinstance(hooks, dict):
                    errors.append(f"{label}: measurement_hooksはobjectが必要です")
                elif isinstance(hooks, dict):
                    known_hooks = measurement_hook_ids()
                    for key, value in hooks.items():
                        if not isinstance(key, str) or not key or not isinstance(value, str) or not value:
                            errors.append(f"{label}: measurement_hooksのkey/valueが不正です: {key}")
                        elif value not in known_hooks:
                            errors.append(f"{label}: measurement_hooks参照を解決できません: {key} -> {value}")
                templates = post_clear.get("village_report_templates", [])
                if not isinstance(templates, list):
                    errors.append(f"{label}: village_report_templatesは配列が必要です")
                    templates = []
                for template in templates:
                    template_label = label + "/post_clear/village_report_templates"
                    if not isinstance(template, dict):
                        errors.append(f"{template_label}: templateがobjectではありません")
                        continue
                    unknown_keys(template, REPORT_KEYS, template_label, errors)
                    require_keys(template, {"id", "canonical_text_id", "frame_text_id", "trigger", "issue_label", "headline", "publish_targets", "frame"}, template_label, errors)
                    targets = template.get("publish_targets", [])
                    if not isinstance(targets, list) or not targets or any(target not in {"bulletin_board", "guidebook"} for target in targets):
                        errors.append(f"{template_label}: publish_targetsはbulletin_board/guidebookの非空配列が必要です")
                    frame = template.get("frame")
                    if not isinstance(frame, dict):
                        errors.append(f"{template_label}: frame objectが必要です")
                    else:
                        unknown_keys(frame, REPORT_FRAME_KEYS, template_label + "/frame", errors)
                        sections = frame.get("sections")
                        if not isinstance(sections, list) or not sections or not all(isinstance(row, str) and row for row in sections):
                            errors.append(f"{template_label}: frame.sectionsは非空文字列配列が必要です")
                        for key in ("paper_name", "issuer", "intro", "closing"):
                            if not isinstance(frame.get(key), str) or not frame.get(key):
                                errors.append(f"{template_label}: frame.{key}が必要です")
                    tid = template.get("id")
                    if not isinstance(tid, str) or not tid or tid in report_template_ids:
                        errors.append(f"{template_label}: idが空または重複しています: {tid}")
                    report_template_ids.add(tid)
        if post_clear is not None:
            referenced_templates = {
                effect.get("config", {}).get("template")
                for effect in effects
                if isinstance(effect, dict) and effect.get("type") == "village_report" and isinstance(effect.get("config"), dict)
            }
            for tid in sorted(report_template_ids - referenced_templates):
                errors.append(f"村報template/effect分離違反: templateが発行effectから参照されていません: {rid}/{tid}")
        metrics = data.get("content_metrics")
        if isinstance(metrics, dict):
            unknown_keys(metrics, METRICS_KEYS, label + "/content_metrics", errors)
            chapter_items = metrics.get("chapter_item_ids", [])
            if not isinstance(chapter_items, list):
                errors.append(f"{label}: content_metrics.chapter_item_idsは配列が必要です")
                chapter_items = []
            for item in chapter_items:
                if not item_exists(item, registered_items):
                    errors.append(f"{label}: content_metrics item参照を解決できません: {item}")
        verification = data.get("verification")
        if isinstance(verification, dict):
            unknown_keys(verification, VERIFICATION_KEYS, label + "/verification", errors)
            for key in ("suites", "fixtures", "measurement_trigger_files"):
                if key in verification and not isinstance(verification.get(key), list):
                    errors.append(f"{label}: verification.{key}は配列が必要です")
            centrally_registered = registered_verification_suites()
            for suite in verification.get("suites", []) if isinstance(verification.get("suites"), list) else []:
                if not isinstance(suite, str) or not re.fullmatch(r"vs\d+", suite):
                    errors.append(f"{label}: verification suiteが不正です: {suite}")
                elif centrally_registered and suite not in centrally_registered:
                    errors.append(f"{label}: verification suiteが中央回帰集合へ登録されていません: {suite}")
            for key in ("fixtures", "measurement_trigger_files"):
                values = verification.get(key, []) if isinstance(verification.get(key), list) else []
                for value in values:
                    if not isinstance(value, str) or not value:
                        errors.append(f"{label}: verification.{key}の要素が空です")
                    elif not (REPO_ROOT / value).is_file():
                        errors.append(f"{label}: verification.{key}参照を解決できません: {value}")


def validate_previews(previews, chapters, lore_pages, text_contract, errors: list[str]) -> None:
    entries = text_contract.get("entries", {}) if isinstance(text_contract, dict) else {}
    for rid, (path, data) in sorted(previews.items()):
        label = f"preview/{rid}"
        if not isinstance(data, dict):
            errors.append(f"{label}: JSON objectではありません")
            continue
        unknown_keys(data, PREVIEW_KEYS, label, errors)
        require_keys(data, {"target_chapter", "canonical_text_ids", "text_form", "palette", "scene", "cue", "illustration"}, label, errors)
        target = data.get("target_chapter")
        if not valid_resource(target) or target not in chapters:
            errors.append(f"{label}: target_chapterを解決できません: {target}")
        if target != rid:
            errors.append(f"{label}: target_chapterとファイルIDが一致しません: {target}")
        tx_ids = data.get("canonical_text_ids")
        if not isinstance(tx_ids, list) or not tx_ids or not all(isinstance(x, str) and x.startswith("TX-") for x in tx_ids):
            errors.append(f"{label}: canonical_text_idsが不正です")
            tx_ids = []
        for tx in tx_ids:
            if tx not in entries:
                errors.append(f"canonical text contract参照失敗: {tx} がありません: {rid}")
        form = data.get("text_form")
        if form not in TEXT_FORMS:
            errors.append(f"{label}: text_formが不正です: {form}")
        cue = data.get("cue")
        if not isinstance(cue, dict):
            errors.append(f"{label}: cue objectが必要です")
        else:
            unknown_keys(cue, CUE_KEYS, label + "/cue", errors)
            if not valid_resource(cue.get("particle")):
                errors.append(f"{label}: cue.particleがResourceLocationではありません: {cue.get('particle')}")
            if cue.get("strength") not in {"気配", "示唆", "明示"}:
                errors.append(f"{label}: cue.strengthが不正です: {cue.get('strength')}")
            duration = cue.get("duration_ticks")
            if not isinstance(duration, int) or isinstance(duration, bool) or duration < 1:
                errors.append(f"{label}: cue.duration_ticksは1以上の整数が必要です")
        if not isinstance(data.get("palette"), str) or not data.get("palette"):
            errors.append(f"{label}: paletteが必要です")
        if not isinstance(data.get("scene"), str) or not data.get("scene"):
            errors.append(f"{label}: sceneが必要です")
        illustration = data.get("illustration")
        if isinstance(illustration, dict):
            unknown_keys(illustration, ILLUSTRATION_KEYS, label + "/illustration", errors)
            if illustration.get("asset_state") not in ASSET_STATES:
                errors.append(f"{label}: illustration.asset_stateが不正です: {illustration.get('asset_state')}")
            if illustration.get("asset_state") == "ready" and not valid_resource(illustration.get("asset_id")):
                errors.append(f"{label}: ready挿絵asset_idがResourceLocationではありません")
        else:
            errors.append(f"{label}: illustration objectが必要です")
        variants = data.get("conditional_variants", [])
        if not isinstance(variants, list):
            errors.append(f"{label}: conditional_variantsは配列が必要です")
            variants = []
        for variant in variants:
            if not isinstance(variant, dict):
                errors.append(f"{label}: conditional variantがobjectではありません")
                continue
            unknown_keys(variant, VARIANT_KEYS, label + "/conditional_variants", errors)
            required = variant.get("required_lore_ids")
            if not isinstance(required, list) or not required or not all(valid_resource(x) for x in required):
                errors.append(f"{label}: conditional variantのrequired_lore_idsが不正です")
            else:
                target_data = chapters.get(target, (None, {}))[1] if target in chapters else {}
                target_status = target_data.get("implementation_status") if isinstance(target_data, dict) else None
                if target_status == "playable":
                    for lore_id in required:
                        if lore_id not in lore_pages:
                            errors.append(f"{label}: playable targetのconditional lore参照を解決できません: {lore_id}")
        # canonical text照合。contractは正本ではなくdocs/52の写しで、runtime JSONはこれと一致する。
        shared = entries.get("TX-01-NOMI02", {}).get("targets", {}).get(target)
        if shared:
            for key in ("narrator_line", "voice_fragment", "base_vocabulary", "palette", "scene"):
                if data.get(key) != shared.get(key):
                    errors.append(f"canonical text不一致: {label}.{key} がTX-01-NOMI02 contractと一致しません")
        for tx in tx_ids:
            entry = entries.get(tx, {})
            if entry.get("kind") != "preview_target" or entry.get("target") != target:
                continue
            if "narrator_line" in entry and data.get("narrator_line") != entry.get("narrator_line"):
                errors.append(f"canonical text不一致: {label}.narrator_line が{tx} contractと一致しません")
            if "voice_fragment" in entry and data.get("voice_fragment") != entry.get("voice_fragment"):
                errors.append(f"canonical text不一致: {label}.voice_fragment が{tx} contractと一致しません")
            if "base_vocabulary" in entry and data.get("base_vocabulary") != entry.get("base_vocabulary"):
                errors.append(f"canonical text不一致: {label}.base_vocabulary が{tx} contractと一致しません")
            if "palette" in entry and data.get("palette") != entry.get("palette"):
                errors.append(f"canonical text不一致: {label}.palette が{tx} contractと一致しません")
            if "scene" in entry and data.get("scene") != entry.get("scene"):
                errors.append(f"canonical text不一致: {label}.scene が{tx} contractと一致しません")
            if "pages" in entry and data.get("pages") != entry.get("pages"):
                errors.append(f"canonical text不一致: {label}.pages が{tx} contractと一致しません")
            if "binding_note" in entry and data.get("binding_note") != entry.get("binding_note"):
                errors.append(f"canonical text不一致: {label}.binding_note が{tx} contractと一致しません")
            if "conditional_narrator_line" in entry:
                matched = any(isinstance(v, dict) and v.get("narrator_line") == entry.get("conditional_narrator_line") for v in variants)
                if not matched:
                    errors.append(f"canonical text不一致: {label}.conditional_variants が{tx} conditional差分を持ちません")
        if form == "non_text_sound":
            if data.get("voice_fragment"):
                errors.append(f"{label}: non_text_soundで引用行を本文へ置いています")
            if not data.get("sound_cue"):
                errors.append(f"{label}: non_text_soundにはsound_cueが必要です")
        if form == "all_hiragana":
            pages = data.get("pages", [])
            if not pages:
                errors.append(f"{label}: all_hiraganaにはpagesが必要です")
            elif any(CJK_IDEOGRAPH.search(page) for page in pages if isinstance(page, str)):
                errors.append(f"{label}: all_hiragana頁に漢字が混入しています")


def owner_valid(owner, chapters) -> bool:
    return owner in STATIC_OWNER_BASE or any(data.get("canonical_id") == owner for _, data in chapters.values() if isinstance(data, dict))


def validate_lore(lore_pages, chapters, registered_items: set[str], errors: list[str]) -> None:
    for rid, (path, data) in sorted(lore_pages.items()):
        label = f"lore/{rid}"
        if not isinstance(data, dict):
            errors.append(f"{label}: JSON objectではありません")
            continue
        unknown_keys(data, LORE_KEYS, label, errors)
        require_keys(data, {"salvage_item_id", "origin_flag", "page_data", "bind_target", "content_owner"}, label, errors)
        if not owner_valid(data.get("content_owner"), chapters):
            errors.append(f"content_owner不正: {label} owner={data.get('content_owner')}")
        if not item_exists(data.get("salvage_item_id"), registered_items):
            errors.append(f"{label}: salvage_item_idを解決できません: {data.get('salvage_item_id')}")
        page_data = data.get("page_data")
        if isinstance(page_data, dict):
            unknown_keys(page_data, PAGE_DATA_KEYS, label + "/page_data", errors)
        else:
            errors.append(f"{label}: page_data objectが必要です")
        for key in sorted(DYNAMIC_STATE_KEYS & set(data)):
            errors.append(f"{label}: 動的取得状態をstatic definitionへ入れています: {key}")
        # MUS-05：reading_formはnarrative_formと同じ語彙。prologueでは章formへ倒せないため明示必須（docs/80 §12.3）
        reading_form = data.get("reading_form")
        if reading_form is not None and (not isinstance(reading_form, str) or reading_form not in NARRATIVE_FORMS):
            errors.append(f"{label}: reading_formが不正です: {reading_form}")
        if data.get("content_owner") == "prologue" and reading_form is None:
            errors.append(f"{label}: prologueのloreはreading_formの明示値が必要です（章formへ倒せない）")


def validate_test_lore(test_lore_pages, chapters, registered_items: set[str], errors: list[str]) -> None:
    """検証loreのlint。本番loreと同じ構造検査に加えてtest/接頭辞だけを課す。
    ownerは章のまま許す——未来の章コンテンツを模してforecast等の個別計算を検証する用途のため。"""
    validate_lore(test_lore_pages, chapters, registered_items, errors)
    for rid in sorted(test_lore_pages):
        if not rid.split(":", 1)[-1].startswith("test/"):
            errors.append(f"test境界違反: lore_pages_testのIDがtest/以下ではありません: {rid}")
    for rid, (path, data) in sorted(test_lore_pages.items()):
        if isinstance(data, dict) and data.get("content_owner") == "test":
            errors.append(f"検証loreのownerは模擬対象の章を指定します（test不可）: {rid}")


def validate_placements(placements, test_placements, lore_pages, chapters, registered_items: set[str], errors: list[str]) -> None:
    all_rows = list(placements.items()) + list(test_placements.items())
    for rid, (path, data) in sorted(all_rows):
        label = f"placement/{rid}"
        if not isinstance(data, dict):
            errors.append(f"{label}: JSON objectではありません")
            continue
        unknown_keys(data, PLACEMENT_KEYS, label, errors)
        if data.get("type") not in PLACEMENT_TYPES:
            errors.append(f"{label}: typeが不正です: {data.get('type')}")
        owner = data.get("content_owner")
        if not owner_valid(owner, chapters):
            errors.append(f"content_owner不正: {label} owner={owner}")
        in_test_root = rid in test_placements
        if in_test_root and owner != "test":
            errors.append(f"test境界違反: placements_testのownerがtestではありません: {rid}")
        if not in_test_root and owner == "test":
            errors.append(f"test境界違反: 本番placementsのownerがtestです: {rid}")
        if not item_exists(data.get("item_id", "minecraft:paper"), registered_items):
            errors.append(f"{label}: item_idを解決できません: {data.get('item_id')}")
        lore_id = data.get("lore_page_id")
        if lore_id is not None:
            if not valid_resource(lore_id) or lore_id not in lore_pages:
                errors.append(f"{label}: lore_page_idを解決できません: {lore_id}")
        loot_table = data.get("loot_table")
        if data.get("type") == "loot_chest" and loot_table is None:
            errors.append(f"{label}: loot_chestへloot_table参照が必要です")
        if data.get("type") != "loot_chest" and loot_table is not None:
            errors.append(f"{label}: loot_chest以外へloot_tableを置けません")
        if loot_table is not None and valid_resource(loot_table):
            namespace, loot_path = loot_table.split(":", 1)
            candidate = REPO_ROOT / f"mod/src/main/resources/data/{namespace}/understory_content/loot_tables/{loot_path}.json"
            if not candidate.exists():
                errors.append(f"{label}: loot_table参照を解決できません: {loot_table}")
        elif loot_table is not None:
            errors.append(f"{label}: loot_tableがResourceLocationではありません: {loot_table}")
        if data.get("type") == "sealed_letter":
            if data.get("layer") != "personal_instance":
                errors.append(f"{label}: sealed_letterのlayerはpersonal_instanceが必要です")
            if data.get("item_id") != "understory:unread_letter":
                errors.append(f"{label}: sealed_letterのitem_idはunderstory:unread_letterが必要です")
            for forbidden in ("lore_page_id", "target_uuid", "loot_table", "text", "subject"):
                if forbidden in data:
                    errors.append(f"{label}: sealed_letterへ{forbidden}を置けません")
        for key in sorted(DYNAMIC_STATE_KEYS & set(data)):
            errors.append(f"{label}: 動的取得状態をstatic definitionへ入れています: {key}")


LOOT_TIERS = {"keepsake_tool", "treasure_material", "rare_lore"}


def validate_loot_tables(loot_tables, placements, test_placements, chapters, lore_pages, registered_items: set[str], errors: list[str]) -> None:
    """HG-0108f：loot tableの正典構造（N-ECO-301〜305）と配置参照の整合を止める。"""
    ending_fragment_items: set[str] = set()
    for rid, (_, chapter) in sorted(chapters.items()):
        if not isinstance(chapter, dict):
            continue
        ending = chapter.get("ending")
        if not isinstance(ending, dict):
            continue
        for lore_id in ending.get("fragment_lore_ids", []):
            lore = lore_pages.get(lore_id)
            if lore is not None and isinstance(lore[1], dict):
                salvage = lore[1].get("salvage_item_id", "")
                if salvage:
                    ending_fragment_items.add(salvage)
    chapter_items: dict[str, set[str]] = {}
    for rid, (_, chapter) in sorted(chapters.items()):
        if isinstance(chapter, dict):
            metrics = chapter.get("content_metrics") or {}
            chapter_items[chapter.get("canonical_id", "")] = set(metrics.get("chapter_item_ids", []))

    def affinity_error(item: str, owner: str) -> bool:
        """他章の章固有素材をこの章の箱へ入れていないか。どの章にも属さない共有品は許す。"""
        if not item.startswith("understory:"):
            return False
        for chapter_id, items in chapter_items.items():
            if chapter_id != owner and item in items:
                return True
        return False

    for rid, (path, data) in sorted(loot_tables.items()):
        label = f"loot_table/{rid}"
        if not isinstance(data, dict):
            errors.append(f"{label}: JSON objectではありません")
            continue
        owner = data.get("content_owner")
        if not owner_valid(owner, chapters):
            errors.append(f"content_owner不正: {label} owner={owner}")
        fixed = data.get("fixed_slots")
        if not isinstance(fixed, list) or not 3 <= len(fixed) <= 4:
            errors.append(f"{label}: 固定枠は3〜4スロットです（N-ECO-301）")
            fixed = []
        junk_min = data.get("junk_slot_min", 1)
        junk_max = data.get("junk_slot_max", 2)
        if junk_min < 1 or junk_max > 2 or junk_min > junk_max:
            errors.append(f"{label}: ガラクタ枠は1〜2スロットです（N-ECO-301）")
        if not isinstance(data.get("junk_pool"), list) or not data.get("junk_pool"):
            errors.append(f"{label}: ガラクタpoolが空です")
        rare = data.get("rare_slot")
        chance = rare.get("chance") if isinstance(rare, dict) else None
        if chance not in (0.15, 0.3):
            errors.append(f"{label}: レア枠の出現率は15%か30%だけです（N-ECO-303）")
        pool = rare.get("pool") if isinstance(rare, dict) else None
        if not isinstance(pool, list) or not pool:
            errors.append(f"{label}: レア枠のpoolが空です")
            pool = []
        keepsake = sum(row.get("weight", 0) for row in pool if row.get("tier") == "keepsake_tool")
        treasure = sum(row.get("weight", 0) for row in pool if row.get("tier") == "treasure_material")
        lore_weight = sum(row.get("weight", 0) for row in pool if row.get("tier") == "rare_lore")
        total = keepsake + treasure + lore_weight
        for row in pool:
            if row.get("tier") not in LOOT_TIERS:
                errors.append(f"{label}: レア枠tierが不正です: {row.get('tier')}")
        if total > 0:
            if abs(keepsake * 100.0 / total - 50.0) > 1.0 or abs(treasure * 100.0 / total - 35.0) > 1.0 or abs(lore_weight * 100.0 / total - 15.0) > 1.0:
                errors.append(f"{label}: レア枠の内容比は50/35/15です（N-ECO-304）")
        all_items = [row.get("item", "") for row in fixed] + [row.get("item", "") for row in pool] + [row.get("item", "") for row in (data.get("junk_pool") or [])]
        for item in all_items:
            if item in ending_fragment_items:
                errors.append(f"結末の欠片loot混入: {label} item={item}")
            if not item_exists(item, registered_items):
                errors.append(f"{label}: itemを解決できません: {item}")
            if affinity_error(item, owner or ""):
                errors.append(f"{label}: 他章の章固有素材を章affinityへ反して入れています: {item}")

    all_placements = list(placements.items()) + list(test_placements.items())
    for rid, (path, data) in sorted(all_placements):
        if not isinstance(data, dict) or data.get("type") != "loot_chest":
            continue
        table_id = data.get("loot_table")
        if not valid_resource(table_id):
            continue
        table = loot_tables.get(table_id)
        if table is None:
            continue
        _, table_data = table
        if not isinstance(table_data, dict):
            continue
        label = f"placement/{rid}"
        if table_data.get("content_owner") != data.get("content_owner"):
            errors.append(f"{label}: loot tableと配置のcontent_ownerが一致しません")
        rare = table_data.get("rare_slot") or {}
        chance = rare.get("chance")
        if data.get("detour") and chance != 0.3:
            errors.append(f"{label}: 寄り道の箱はレア30%のtableを参照します（N-ECO-303）")
        if not data.get("detour") and chance != 0.15:
            errors.append(f"{label}: 本線の箱はレア15%のtableを参照します（N-ECO-303）")


def validate_fragment_count(chapters, lore_pages, errors: list[str]) -> None:
    for rid, (_, data) in sorted(chapters.items()):
        if not isinstance(data, dict) or data.get("implementation_status") != "playable":
            continue
        ending = data.get("ending")
        if not isinstance(ending, dict):
            continue
        canonical = data.get("canonical_id")
        prefix = canonical.split("_", 1)[0] + "_end"
        actual = sum(1 for lore_id in lore_pages if lore_id.split(":", 1)[1].startswith(prefix))
        expected = ending.get("fragment_count")
        if actual != expected:
            errors.append(f"結末fragment数不一致: {rid} schema={expected} lore={actual}")


def validate_ending_fragment_loot(loot_root: Path, errors: list[str]) -> None:
    roots = [loot_root / name for name in ("loot_table", "loot_tables") if (loot_root / name).exists()]
    if loot_root.name in {"loot_table", "loot_tables"}:
        roots = [loot_root]
    for loot_dir in roots:
        for path in sorted(loot_dir.rglob("*.json")):
            try:
                text = path.read_text(encoding="utf-8")
            except Exception as exc:
                errors.append(f"loot tableを読めません: {path}: {exc}")
                continue
            if "ending_fragment" in text or re.search(r"chapter0[1-5]_end\d+", text):
                errors.append(f"結末の欠片loot混入: loot tableへ結末fragment参照があります: {path}")


def validate_canonical_contract_shape(text_contract, errors: list[str]) -> None:
    if not isinstance(text_contract, dict):
        errors.append("canonical text contract: JSON objectではありません")
        return
    unknown_keys(text_contract, {"version", "entries"}, "canonical text contract", errors)
    if text_contract.get("version") != 1:
        errors.append("canonical text contract: version=1が必要です")
    entries = text_contract.get("entries")
    if not isinstance(entries, dict) or not entries:
        errors.append("canonical text contract: entriesが空です")
        return
    kinds = {"preview_shared_direction", "preview_target", "ending_record", "village_report", "village_report_frame"}
    for tx, entry in sorted(entries.items()):
        if not tx.startswith("TX-") or not isinstance(entry, dict) or not entry.get("kind"):
            errors.append(f"canonical text contract: entry形が不正です: {tx}")
            continue
        kind = entry.get("kind")
        if kind not in kinds:
            errors.append(f"canonical text contract: kindが不正です: {tx} kind={kind}")
            continue
        label = f"canonical text contract/{tx}"
        if kind == "preview_shared_direction":
            targets = entry.get("targets")
            if not isinstance(targets, dict) or not targets:
                errors.append(f"{label}: targetsが空です")
            else:
                for target, variant in sorted(targets.items()):
                    if not valid_resource(target) or not isinstance(variant, dict):
                        errors.append(f"{label}: target entry形が不正です: {target}")
                        continue
                    require_keys(variant, {"narrator_line", "voice_fragment", "base_vocabulary", "palette", "scene"}, label + "/" + target, errors)
                    for key in ("narrator_line", "voice_fragment", "base_vocabulary", "palette", "scene"):
                        if key in variant and not isinstance(variant.get(key), str):
                            errors.append(f"{label}: {target}.{key}は文字列が必要です")
        elif kind == "preview_target":
            if not valid_resource(entry.get("target")):
                errors.append(f"{label}: targetがResourceLocationではありません: {entry.get('target')}")
            if tx == "TX-05-NOMI02":
                require_keys(entry, {"pages", "binding_note", "palette", "scene"}, label, errors)
                if not isinstance(entry.get("pages"), list) or not entry.get("pages"):
                    errors.append(f"{label}: pagesは非空配列が必要です")
            else:
                require_keys(entry, {"narrator_line", "voice_fragment", "base_vocabulary", "palette", "scene"}, label, errors)
            for key in ("narrator_line", "voice_fragment", "base_vocabulary", "palette", "scene", "binding_note", "conditional_narrator_line"):
                if key in entry and not isinstance(entry.get(key), str):
                    errors.append(f"{label}: {key}は文字列が必要です")
        elif kind == "ending_record":
            require_keys(entry, {"choice", "label", "record_main_line", "body_pages", "unchosen_echo"}, label, errors)
            if not isinstance(entry.get("body_pages"), list) or not entry.get("body_pages"):
                errors.append(f"{label}: body_pagesは非空配列が必要です")
        elif kind == "village_report":
            require_keys(entry, {"first_issue_label", "first_headline"}, label, errors)
        elif kind == "village_report_frame":
            require_keys(entry, {"paper_name", "issuer", "intro", "sections", "closing"}, label, errors)
            if not isinstance(entry.get("sections"), list) or not entry.get("sections"):
                errors.append(f"{label}: sectionsは非空配列が必要です")


def validate_chapter_canonical_text(chapters, text_contract, errors: list[str]) -> None:
    entries = text_contract.get("entries", {}) if isinstance(text_contract, dict) else {}
    for rid, (_, data) in sorted(chapters.items()):
        if not isinstance(data, dict):
            continue
        label = f"章schema/{rid}"
        ending = data.get("ending")
        if isinstance(ending, dict):
            for choice in ending.get("choices", []):
                if not isinstance(choice, dict):
                    continue
                tx = choice.get("canonical_text_id")
                entry = entries.get(tx)
                if not isinstance(entry, dict):
                    errors.append(f"canonical text contract参照失敗: {tx} がありません: {rid}/{choice.get('id')}")
                    continue
                for json_key, contract_key in (
                        ("label", "label"),
                        ("record_main_line", "record_main_line"),
                        ("body_pages", "body_pages"),
                        ("unchosen_echo", "unchosen_echo")):
                    if contract_key in entry and choice.get(json_key) != entry.get(contract_key):
                        errors.append(f"canonical text不一致: {label}.{json_key} が{tx} contractと一致しません")
        post_clear = data.get("post_clear")
        if isinstance(post_clear, dict):
            for template in post_clear.get("village_report_templates", []):
                if not isinstance(template, dict):
                    continue
                tx = template.get("canonical_text_id")
                entry = entries.get(tx)
                if not isinstance(entry, dict):
                    errors.append(f"canonical text contract参照失敗: {tx} がありません: {rid}/{template.get('id')}")
                    continue
                first_label = entry.get("first_issue_label")
                issue_label = template.get("issue_label")
                if first_label and issue_label and issue_label != first_label:
                    errors.append(f"canonical text不一致: {label}.issue_label が{tx} contractと一致しません")
                first_headline = entry.get("first_headline")
                if first_headline:
                    # TX-VIL-NP02は号数動的採番の定期号定型。第1号固定だけでなく、
                    # canonical contractへ列挙した救出住人別の見出し変形も許す。
                    allowed_headlines = {first_headline, *entry.get("additional_rescuer_headlines", [])}
                    if template.get("headline") not in allowed_headlines:
                        errors.append(f"canonical text不一致: {label}.headline が{tx} contractと一致しません")
                frame_tx = template.get("frame_text_id")
                frame_entry = entries.get(frame_tx)
                if not isinstance(frame_entry, dict) or frame_entry.get("kind") != "village_report_frame":
                    errors.append(f"canonical text contract参照失敗: village report frame {frame_tx} がありません: {rid}/{template.get('id')}")
                else:
                    frame = template.get("frame", {})
                    for json_key, contract_key in (
                            ("paper_name", "paper_name"),
                            ("issuer", "issuer"),
                            ("intro", "intro"),
                            ("sections", "sections"),
                            ("closing", "closing")):
                        if contract_key in frame_entry and frame.get(json_key) != frame_entry.get(contract_key):
                            errors.append(f"canonical text不一致: {label}.frame.{json_key} が{frame_tx} contractと一致しません")


def validate_preview_conditional_fixture(errors: list[str]) -> None:
    path = REPO_ROOT / "work/fixtures/content_definitions/preview_conditional_variant.json"
    data = read_json(path, errors, "preview conditional fixture")
    if not isinstance(data, dict):
        errors.append("preview conditional fixture: JSON objectではありません")
        return
    unknown_keys(data, {"schema", "scope", "target_chapter", "required_lore_ids", "narrator_line", "edge_asset_id"}, "preview conditional fixture", errors)
    if data.get("schema") != "preview_conditional_variant/v1":
        errors.append("preview conditional fixture: schemaが不正です")
    if data.get("scope") != "test":
        errors.append("preview conditional fixture: scope=testが必要です")
    if not valid_resource(data.get("target_chapter")):
        errors.append("preview conditional fixture: target_chapterが不正です")
    required = data.get("required_lore_ids")
    if not isinstance(required, list) or not required or not all(valid_resource(value) for value in required):
        errors.append("preview conditional fixture: required_lore_idsの形が不正です")
    if not isinstance(data.get("narrator_line"), str) or not data.get("narrator_line"):
        errors.append("preview conditional fixture: narrator_lineが必要です")
    if not valid_resource(data.get("edge_asset_id")):
        errors.append("preview conditional fixture: edge_asset_idが不正です")


def validate_test_chapters(test_chapters, chapters, reefs, merged_lore, placements, mob_stats, contract, registered_items, errors: list[str]) -> None:
    """HG-0108g：chapters_testのoverrideを検証する。本番canon文言とは混同しないようTX-TEST-接頭辞を強制し、
    本番planned章だけをoverrideできること・test scopeのadapter/effectだけを使うことを確認する。"""
    entries = contract.get("registries", {}) if isinstance(contract, dict) else {}
    adapter_scope = {}
    effect_scope = {}
    for row in entries.get("gameplay_adapter", {}).get("entries", []) if isinstance(entries.get("gameplay_adapter", {}), dict) else []:
        if isinstance(row, dict):
            adapter_scope[row.get("id")] = row.get("scope")
    for row in entries.get("ending_effect_type", {}).get("entries", []) if isinstance(entries.get("ending_effect_type", {}), dict) else []:
        if isinstance(row, dict):
            effect_scope[row.get("id")] = row.get("scope")
    effect_types_by_id = {}
    for rid, (_, data) in sorted(test_chapters.items()):
        if not isinstance(data, dict):
            continue
        label = f"chapters_test/{rid}"
        production = chapters.get(rid, (None, None))[1]
        if production is None:
            errors.append(f"{label}: override対象が本番chaptersへありません")
            continue
        if production.get("implementation_status") != "planned":
            errors.append(f"{label}: planned章だけをoverrideできます: {production.get('implementation_status')}")
        if data.get("implementation_status") != "playable":
            errors.append(f"{label}: test overrideはimplementation_status=playableが必要です")
        if data.get("canonical_id") != rid.split(":", 1)[1]:
            errors.append(f"{label}: canonical_idとファイルIDが一致しません")
        # overrideが効くのは宣言したsuiteだけ——宣言なしだとどのsuiteでも読まれず死にoverrideになる。
        verification = data.get("verification")
        suites = verification.get("suites") if isinstance(verification, dict) else None
        if not isinstance(suites, list) or not suites or not all(isinstance(row, str) and row for row in suites):
            errors.append(f"{label}: verification.suitesに有効なsuite宣言が必要です（overrideは宣言suiteだけで効く）")
        boss = data.get("boss")
        if not isinstance(boss, dict):
            errors.append(f"{label}: test playableにはbossが必要です")
        else:
            adapter = boss.get("adapter")
            if adapter_scope.get(adapter) != "test":
                errors.append(f"{label}: boss adapterはcontractのtest scope entryが必要です: {adapter}")
        for effect in data.get("effects", []) if isinstance(data.get("effects"), list) else []:
            if not isinstance(effect, dict):
                continue
            effect_types_by_id[effect.get("id")] = effect.get("type")
            scope = effect_scope.get(effect.get("type"))
            if scope is None:
                errors.append(f"{label}: effect typeがcontractへありません: {effect.get('type')}")
        ending = data.get("ending")
        if isinstance(ending, dict):
            for choice in ending.get("choices", []) if isinstance(ending.get("choices"), list) else []:
                if not isinstance(choice, dict):
                    continue
                tx = choice.get("canonical_text_id", "")
                if not str(tx).startswith("TX-TEST-"):
                    errors.append(f"{label}: test章のcanonical_text_idはTX-TEST-接頭辞が必要です（正典文言と混同しない）: {tx}")
        post_clear = data.get("post_clear")
        if isinstance(post_clear, dict):
            for template in post_clear.get("village_report_templates", []) if isinstance(post_clear.get("village_report_templates"), list) else []:
                if not isinstance(template, dict):
                    continue
                for key in ("canonical_text_id", "frame_text_id"):
                    tx = template.get(key, "")
                    if not str(tx).startswith("TX-TEST-"):
                        errors.append(f"{label}: test村報の{key}はTX-TEST-接頭辞が必要です: {tx}")
    # 構造検証は本番と同じvalidate_chaptersへ通す。merged loreでtest断片を解決する。
    validate_chapters(test_chapters, reefs, merged_lore, placements, mob_stats, contract, registered_items, errors, test_override=True)




def validate_reef_layouts(reefs, errors: list[str]) -> None:
    root_keys = {
        "chapter_id", "reef_type", "generation_status", "center", "scale_band",
        "anchors", "regions", "allocation_regions", "relations", "connections", "spaces", "terrain",
    }
    anchor_keys = {"name", "kind", "sequence", "position", "scale_band"}
    position_keys = {"x", "y", "z"}
    for rid, (path, data) in sorted(reefs.items()):
        label = f"reef_layout/{rid}"
        if not isinstance(data, dict):
            errors.append(f"{label}: JSON objectではありません")
            continue
        unknown_keys(data, root_keys, label, errors)
        require_keys(data, {"chapter_id", "reef_type", "generation_status", "center", "scale_band"}, label, errors)
        anchors = data.get("anchors", [])
        if not isinstance(anchors, list):
            errors.append(f"{label}: anchorsは配列が必要です")
            continue
        names = set()
        for index, anchor in enumerate(anchors):
            anchor_label = f"{label}/anchors[{index}]"
            if not isinstance(anchor, dict):
                errors.append(f"{anchor_label}: objectが必要です")
                continue
            unknown_keys(anchor, anchor_keys, anchor_label, errors)
            require_keys(anchor, anchor_keys, anchor_label, errors)
            name = anchor.get("name")
            if not isinstance(name, str) or not name or name in names:
                errors.append(f"{anchor_label}: nameが空または重複しています: {name}")
            names.add(name)
            position = anchor.get("position")
            if not isinstance(position, dict):
                errors.append(f"{anchor_label}/position: objectが必要です")
                continue
            unknown_keys(position, position_keys, anchor_label + "/position", errors)
            require_keys(position, position_keys, anchor_label + "/position", errors)
            for axis in ("x", "y", "z"):
                if not isinstance(position.get(axis), int) or isinstance(position.get(axis), bool):
                    errors.append(f"{anchor_label}/position: {axis}は整数が必要です")


def validate_chapter_affinity_rules(content_root: Path, chapters, reefs, registered_items: set[str], errors: list[str]) -> None:
    path = content_root / "chapter_affinity_rules.json"
    data = read_json(path, errors, "chapter_affinity_rules")
    if not isinstance(data, dict):
        errors.append("chapter_affinity_rules: JSON objectが必要です")
        return
    unknown_keys(data, {"schema_version", "rules", "destinations"}, "chapter_affinity_rules", errors)
    if data.get("schema_version") != 1:
        errors.append("chapter_affinity_rules: schema_versionは1が必要です")
    rules = data.get("rules")
    destinations = data.get("destinations")
    if not isinstance(rules, list) or not rules:
        errors.append("chapter_affinity_rules: rules配列が必要です")
        rules = []
    if not isinstance(destinations, dict) or not destinations:
        errors.append("chapter_affinity_rules: destinations objectが必要です")
        destinations = {}
    chapter_ids = {row.get("canonical_id") for _, row in chapters.values() if isinstance(row, dict)}
    rule_ids = set()
    for index, rule in enumerate(rules):
        label = f"chapter_affinity_rules/rules[{index}]"
        if not isinstance(rule, dict):
            errors.append(f"{label}: objectが必要です")
            continue
        unknown_keys(rule, AFFINITY_RULE_KEYS, label, errors)
        require_keys(rule, {"id", "match", "chapter", "destination"}, label, errors)
        rule_id = rule.get("id")
        if not isinstance(rule_id, str) or not rule_id:
            errors.append(f"{label}: idが必要です")
        elif rule_id in rule_ids:
            errors.append(f"{label}: idが重複しています: {rule_id}")
        rule_ids.add(rule_id)
        if not isinstance(rule.get("priority", 0), int):
            errors.append(f"{label}: priorityは整数が必要です")
        if rule.get("chapter") not in chapter_ids:
            errors.append(f"{label}: chapterを解決できません: {rule.get('chapter')}")
        if rule.get("destination") not in destinations:
            errors.append(f"{label}: destinationを解決できません: {rule.get('destination')}")
        match = rule.get("match")
        if not isinstance(match, dict):
            errors.append(f"{label}/match: objectが必要です")
            continue
        unknown_keys(match, AFFINITY_MATCH_KEYS, label + "/match", errors)
        item_ids = match.get("item_ids", [])
        item_tags = match.get("item_tags", [])
        if not isinstance(item_ids, list) or not isinstance(item_tags, list) or not (item_ids or item_tags):
            errors.append(f"{label}/match: item_idsかitem_tagsが必要です")
            continue
        for item_id in item_ids:
            if not item_exists(item_id, registered_items):
                errors.append(f"{label}/match: item_idを解決できません: {item_id}")
        for item_tag in item_tags:
            if not valid_resource(item_tag):
                errors.append(f"{label}/match: item_tagがResourceLocationではありません: {item_tag}")
    for destination_id, destination in destinations.items():
        label = f"chapter_affinity_rules/destinations/{destination_id}"
        if not isinstance(destination, dict):
            errors.append(f"{label}: objectが必要です")
            continue
        unknown_keys(destination, AFFINITY_DESTINATION_KEYS, label, errors)
        require_keys(destination, {"reef", "slots"}, label, errors)
        reef_id = destination.get("reef")
        reef = reefs.get(reef_id, (None, None))[1] if valid_resource(reef_id) else None
        if not isinstance(reef, dict):
            errors.append(f"{label}: reefを解決できません: {reef_id}")
            continue
        if destination.get("fallback", "path_corner") not in {"orchard", "path_corner", "stagnation"}:
            errors.append(f"{label}: fallbackが不正です: {destination.get('fallback')}")
        slots = destination.get("slots")
        if not isinstance(slots, list) or not slots:
            errors.append(f"{label}: slots配列が必要です")
            continue
        anchors = {row.get("name") for row in reef.get("anchors", []) if isinstance(row, dict)}
        slot_ids = set()
        guarantee_count = 0
        for index, slot in enumerate(slots):
            slot_label = f"{label}/slots[{index}]"
            if not isinstance(slot, dict):
                errors.append(f"{slot_label}: objectが必要です")
                continue
            unknown_keys(slot, AFFINITY_SLOT_KEYS, slot_label, errors)
            require_keys(slot, {"id", "anchor"}, slot_label, errors)
            slot_id = slot.get("id")
            if not isinstance(slot_id, str) or not slot_id:
                errors.append(f"{slot_label}: idが必要です")
            elif slot_id in slot_ids:
                errors.append(f"{slot_label}: idが重複しています: {slot_id}")
            slot_ids.add(slot_id)
            if slot.get("anchor") not in anchors:
                errors.append(f"{slot_label}: anchorを解決できません: {slot.get('anchor')}")
            if not isinstance(slot.get("weight", 1), int) or slot.get("weight", 1) <= 0:
                errors.append(f"{slot_label}: weightは1以上の整数が必要です")
            for key in ("capacity_per_owner", "max_per_owner"):
                if key in slot and (not isinstance(slot.get(key), int) or slot.get(key) < 0):
                    errors.append(f"{slot_label}: {key}は0以上の整数が必要です")
            if slot.get("guarantee_first") is True:
                guarantee_count += 1
        if guarantee_count > 1:
            errors.append(f"{label}: guarantee_firstは1件までです")


def validate_chapter_fog_rules(content_root: Path, chapters, reefs, registered_items: set[str], errors: list[str]) -> None:
    path = content_root / "chapter_fog_rules.json"
    data = read_json(path, errors, "chapter_fog_rules")
    if not isinstance(data, dict):
        errors.append("chapter_fog_rules: JSON objectが必要です")
        return
    unknown_keys(data, {"schema_version", "chapters"}, "chapter_fog_rules", errors)
    if data.get("schema_version") != 1:
        errors.append("chapter_fog_rules: schema_versionは1が必要です")
    chapter_rules = data.get("chapters")
    if not isinstance(chapter_rules, dict) or not chapter_rules:
        errors.append("chapter_fog_rules: chapters objectが必要です")
        return
    chapter_ids = {row.get("canonical_id") for _, row in chapters.values() if isinstance(row, dict)}

    def valid_rect(row, label: str, keys=FOG_RECT_KEYS) -> bool:
        if not isinstance(row, dict):
            errors.append(f"{label}: objectが必要です")
            return False
        unknown_keys(row, keys, label, errors)
        require_keys(row, {"x", "z", "width", "length"}, label, errors)
        ok = True
        for key in ("x", "z", "width", "length"):
            if not isinstance(row.get(key), int) or isinstance(row.get(key), bool):
                errors.append(f"{label}: {key}は整数が必要です")
                ok = False
        if ok and (row["width"] <= 0 or row["length"] <= 0):
            errors.append(f"{label}: width/lengthは正数が必要です")
            ok = False
        return ok

    def inside(outer, inner) -> bool:
        return (
            inner["x"] >= outer["x"] and inner["z"] >= outer["z"]
            and inner["x"] + inner["width"] <= outer["x"] + outer["width"]
            and inner["z"] + inner["length"] <= outer["z"] + outer["length"]
        )

    def has_cell_center(rect, cell_size: int) -> bool:
        # cell中心は cell * size + size / 2。矩形が薄い場合、角のcell範囲だけを見ても
        # 実際には1件も中心を含まないことがある。負座標では//がfloorになる。
        min_cell_x = rect["x"] // cell_size - 1
        max_cell_x = (rect["x"] + rect["width"] - 1) // cell_size + 1
        min_cell_z = rect["z"] // cell_size - 1
        max_cell_z = (rect["z"] + rect["length"] - 1) // cell_size + 1
        half = cell_size // 2
        for cell_x in range(min_cell_x, max_cell_x + 1):
            center_x = cell_x * cell_size + half
            if not rect["x"] <= center_x < rect["x"] + rect["width"]:
                continue
            for cell_z in range(min_cell_z, max_cell_z + 1):
                center_z = cell_z * cell_size + half
                if rect["z"] <= center_z < rect["z"] + rect["length"]:
                    return True
        return False

    for chapter_id, rule in sorted(chapter_rules.items()):
        label = f"chapter_fog_rules/chapters/{chapter_id}"
        if chapter_id not in chapter_ids:
            errors.append(f"{label}: chapterを解決できません")
        if not isinstance(rule, dict):
            errors.append(f"{label}: objectが必要です")
            continue
        unknown_keys(rule, FOG_CHAPTER_KEYS, label, errors)
        require_keys(rule, {"reef", "active_region", "renewable_materials", "mob"}, label, errors)
        reef_id = rule.get("reef")
        if not valid_resource(reef_id) or reef_id not in reefs:
            errors.append(f"{label}: reefを解決できません: {reef_id}")
        cell_size = rule.get("cell_size", 16)
        if cell_size != 16:
            errors.append(f"{label}: cell_sizeは16が必要です")
        sync_radius = rule.get("sync_radius_cells", 5)
        if not isinstance(sync_radius, int) or sync_radius < 1 or sync_radius > 7:
            errors.append(f"{label}: sync_radius_cellsは1〜7の整数が必要です")
        active = rule.get("active_region")
        active_ok = valid_rect(active, label + "/active_region")
        if active_ok:
            unknown_keys(active, FOG_RECT_KEYS, label + "/active_region", errors)
        for field, keys in (("initial_clear_regions", FOG_RECT_KEYS), ("density_regions", FOG_DENSITY_KEYS), ("spawn_zones", FOG_SPAWN_KEYS)):
            rows = rule.get(field, [])
            if not isinstance(rows, list):
                errors.append(f"{label}/{field}: 配列が必要です")
                continue
            for index, row in enumerate(rows):
                row_label = f"{label}/{field}[{index}]"
                if not valid_rect(row, row_label, keys):
                    continue
                if active_ok and not inside(active, row):
                    errors.append(f"{row_label}: active_region外へ出ています")
                if field == "initial_clear_regions" and active_ok and isinstance(cell_size, int) and cell_size > 0 and not has_cell_center(row, cell_size):
                    errors.append(f"{row_label}: cell中心が1件も入らず初期clearが空です")
                if field == "density_regions" and row.get("density") not in {1, 2, 3}:
                    errors.append(f"{row_label}: densityは1〜3が必要です")
                if field == "spawn_zones" and row.get("max_groups", 1) != 1:
                    errors.append(f"{row_label}: max_groupsは現行1が必要です")
        spawn_rows = rule.get("spawn_zones", []) if isinstance(rule.get("spawn_zones", []), list) else []
        total_groups = sum(row.get("max_groups", 1) for row in spawn_rows if isinstance(row, dict))
        if total_groups < 2 or total_groups > 4:
            errors.append(f"{label}: 同時spawn群は2〜4が必要です total={total_groups}")
        materials = rule.get("renewable_materials")
        if not isinstance(materials, list) or not materials:
            errors.append(f"{label}: renewable_materials配列が必要です")
        else:
            for item_id in materials:
                if not item_exists(item_id, registered_items):
                    errors.append(f"{label}: renewable_materialsのitemを解決できません: {item_id}")
        mob = rule.get("mob")
        if not isinstance(mob, dict):
            errors.append(f"{label}/mob: objectが必要です")
            continue
        unknown_keys(mob, FOG_MOB_KEYS, label + "/mob", errors)
        require_keys(mob, {"entity_id", "hp"}, label + "/mob", errors)
        if mob.get("entity_id", "") != "understory:unread_character":
            errors.append(f"{label}/mob: entity_idは現行understory:unread_characterが必要です")
        numeric_positive = ("hp", "contact_damage")
        for key in numeric_positive:
            if not isinstance(mob.get(key, 2.0), (int, float)) or mob.get(key, 2.0) <= 0:
                errors.append(f"{label}/mob: {key}は正数が必要です")
        int_positive = ("group_min", "group_max", "max_landed_letters_per_zone", "respawn_ticks", "scan_radius")
        for key in int_positive:
            default = {"group_min": 5, "group_max": 8, "max_landed_letters_per_zone": 8, "respawn_ticks": 600, "scan_radius": 96}[key]
            if not isinstance(mob.get(key, default), int) or mob.get(key, default) < 1:
                errors.append(f"{label}/mob: {key}は1以上の整数が必要です")
        if mob.get("group_max", 8) < mob.get("group_min", 5):
            errors.append(f"{label}/mob: group_maxはgroup_min以上が必要です")
        for key in ("paper_piece_drop_chance", "unanswered_letter_drop_chance"):
            value = mob.get(key, 0.8 if key == "paper_piece_drop_chance" else 0.02)
            if not isinstance(value, (int, float)) or value < 0 or value > 1:
                errors.append(f"{label}/mob: {key}は0〜1が必要です")


def validate_content(content_root: Path, schema_root: Path, loot_root: Path = DEFAULT_LOOT_ROOT) -> tuple[list[str], int, int]:
    errors: list[str] = []
    chapters = load_tree(content_root / "chapters", errors, "章schema")
    previews = load_tree(content_root / "preview_pages", errors, "予告頁")
    lore_pages = load_tree(content_root / "lore_pages", errors, "lore")
    test_lore_pages = load_tree(content_root / "lore_pages_test", errors, "検証lore")
    test_chapters = load_tree(content_root / "chapters_test", errors, "chapters_test")
    placements = load_tree(content_root / "placements", errors, "本番配置")
    test_placements = load_tree(content_root / "placements_test", errors, "検証配置")
    reefs = load_tree(content_root / "reef_layouts", errors, "環礁layout")
    mob_stats = load_tree(content_root / "mob_stats", errors, "mob stats")
    contract = read_json(schema_root / "content_registry_contract.json", errors, "content registry contract")
    text_contract = read_json(schema_root / "canonical_text_contract.json", errors, "canonical text contract")
    if not chapters:
        errors.append("章schema rootが空です")
    if not previews:
        errors.append("preview_pages rootが空です")
    validate_contract(contract, errors)
    validate_canonical_contract_shape(text_contract, errors)
    registered_items = registered_understory_items()
    validate_chapters(chapters, reefs, lore_pages, placements, mob_stats, contract or {}, registered_items, errors)
    validate_previews(previews, chapters, lore_pages, text_contract or {}, errors)
    validate_chapter_canonical_text(chapters, text_contract or {}, errors)
    merged_lore = dict(lore_pages)
    merged_lore.update(test_lore_pages)
    validate_test_chapters(test_chapters, chapters, reefs, merged_lore, placements, mob_stats, contract or {}, registered_items, errors)
    validate_lore(lore_pages, chapters, registered_items, errors)
    validate_test_lore(test_lore_pages, chapters, registered_items, errors)
    validate_placements(placements, test_placements, lore_pages, chapters, registered_items, errors)
    loot_tables = load_tree(content_root / "loot_tables", errors, "loot table")
    validate_loot_tables(loot_tables, placements, test_placements, chapters, lore_pages, registered_items, errors)
    validate_reef_layouts(reefs, errors)
    validate_chapter_affinity_rules(content_root, chapters, reefs, registered_items, errors)
    validate_chapter_fog_rules(content_root, chapters, reefs, registered_items, errors)
    validate_fragment_count(chapters, lore_pages, errors)
    validate_ending_fragment_loot(loot_root, errors)
    validate_preview_conditional_fixture(errors)
    return errors, len(chapters), len(previews)


def check(content_root: Path, schema_root: Path) -> int:
    errors, chapter_count, preview_count = validate_content(content_root, schema_root)
    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        print(f"content definitions check failed: {len(errors)} error(s)")
        return 1
    print(f"content definitions check passed: {chapter_count} chapters, {preview_count} preview definitions")
    return 0


def copy_inputs(content_root: Path, schema_root: Path, destination: Path) -> tuple[Path, Path]:
    content_target = destination / "understory_content"
    schema_target = destination / "schema"
    shutil.copytree(content_root, content_target)
    shutil.copytree(schema_root, schema_target)
    return content_target, schema_target


def write_json(path: Path, data) -> None:
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def expect_failure(name: str, content_root: Path, schema_root: Path, needle: str) -> bool:
    errors, _, _ = validate_content(content_root, schema_root)
    matched = any(needle in error for error in errors)
    status = "PASS" if matched else "FAIL"
    print(f"{status}: {name}")
    if not matched:
        print(f"  expected error containing: {needle}")
        for error in errors[:10]:
            print(f"  actual: {error}")
    return matched


def mutate_json(path: Path, mutation) -> None:
    data = json.loads(path.read_text(encoding="utf-8"))
    mutation(data)
    write_json(path, data)


def selftest(content_root: Path, schema_root: Path) -> int:
    results: list[bool] = []
    with tempfile.TemporaryDirectory(prefix="content-definitions-selftest-") as tmp:
        tmp_path = Path(tmp)

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "chapter-unknown-field")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d.__setitem__("unexpected", True))
        results.append(expect_failure("章schema未知field", root, schema, "未知field"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-status")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d.__setitem__("implementation_status", "broken"))
        results.append(expect_failure("implementation_status不正", root, schema, "implementation_statusが不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-reef")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d.__setitem__("reefs", ["understory:missing_reef"]))
        results.append(expect_failure("reef参照失敗", root, schema, "reef参照を解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-effect-dep")
        def bad_dep(d):
            d["effects"][0]["depends_on"] = ["missing_effect"]
        mutate_json(root / "chapters/chapter01_moon_forest.json", bad_dep)
        results.append(expect_failure("effect depends_on失敗", root, schema, "depends_onを解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "preview-drift")
        mutate_json(root / "preview_pages/chapter02_unread_harbor.json", lambda d: d.__setitem__("narrator_line", "改作した文"))
        results.append(expect_failure("preview正本文言ずれ", root, schema, "canonical text不一致"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "prologue-no-reading-form")
        mutate_json(root / "lore_pages/prologue_f01_moon_picture.json", lambda d: d.pop("reading_form", None))
        results.append(expect_failure("prologue reading_form欠落", root, schema, "reading_formの明示値が必要"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "reading-form-array")
        mutate_json(root / "lore_pages/prologue_f01_moon_picture.json", lambda d: d.__setitem__("reading_form", ["picture_book"]))
        results.append(expect_failure("reading_form配列で中断しない", root, schema, "reading_formが不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-reading-form")
        mutate_json(root / "lore_pages/prologue_f01_moon_picture.json", lambda d: d.__setitem__("reading_form", "novel"))
        results.append(expect_failure("reading_form語彙外", root, schema, "reading_formが不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "missing-owner")
        target = root / "placements/chapter01/village/archive_note.json"
        mutate_json(target, lambda d: d.pop("content_owner", None))
        results.append(expect_failure("content_owner欠落", root, schema, "content_owner不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "planned-no-issue")
        contract_path = schema / "content_registry_contract.json"
        def planned_no_issue(d):
            # HG-0108gでtest entryがactive化されても仕掛けが効くよう、planned entryを注入して検証する。
            d["registries"]["ending_effect_type"]["entries"].append(
                {"id": "selftest_planned_no_issue", "status": "planned", "scope": "test"})
        mutate_json(contract_path, planned_no_issue)
        results.append(expect_failure("planned entry対象Issue欠落", root, schema, "target_issueが必要"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "planned-playable")
        mutate_json(root / "chapters/chapter03_unheld_square.json", lambda d: d.__setitem__("implementation_status", "playable"))
        results.append(expect_failure("planned章のplayable偽装", root, schema, "playable章にはendingが必要"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "hiragana-violation")
        mutate_json(root / "preview_pages/final_seat.json", lambda d: d["pages"].__setitem__(0, "次の行き先"))
        results.append(expect_failure("final全ひらがな違反", root, schema, "漢字が混入"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "unreferenced-template")
        def remove_report_effect(d):
            d["effects"] = [row for row in d["effects"] if row.get("type") != "village_report"]
        mutate_json(root / "chapters/chapter01_moon_forest.json", remove_report_effect)
        results.append(expect_failure("村報template未参照", root, schema, "templateが発行effectから参照されていません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-contamination")
        loot_dir = tmp_path / "loot-contamination" / "loot"
        (loot_dir / "loot_table").mkdir(parents=True, exist_ok=True)
        (loot_dir / "loot_table" / "bad.json").write_text('{"pools":[{"entries":[{"name":"understory:chapter01_end01"}]}]}\n', encoding="utf-8")
        results.append(expect_loot_failure(root, schema, loot_dir, "結末の欠片loot混入"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-bad-chance")
        mutate_json(root / "loot_tables/chapter01/standard.json", lambda d: d["rare_slot"].__setitem__("chance", 0.2))
        results.append(expect_failure("lootレア率不正", root, schema, "レア枠の出現率は15%か30%だけです"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-fragment-item")
        def bad_fragment_slot(d):
            d["fixed_slots"][0]["item"] = "minecraft:written_book"
        mutate_json(root / "loot_tables/chapter01/standard.json", bad_fragment_slot)
        results.append(expect_failure("loot結末の欠片混入", root, schema, "結末の欠片loot混入"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-detour-mismatch")
        mutate_json(root / "placements/chapter01/moonlit_islet/loot_chest_shrine.json", lambda d: d.__setitem__("loot_table", "understory:chapter01/standard"))
        results.append(expect_failure("寄り道箱の確率不整合", root, schema, "寄り道の箱はレア30%のtableを参照します"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-fixed-count")
        def too_few_slots(d):
            d["fixed_slots"] = d["fixed_slots"][:2]
        mutate_json(root / "loot_tables/chapter01/standard.json", too_few_slots)
        results.append(expect_failure("loot固定枠不足", root, schema, "固定枠は3〜4スロットです"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-missing-ref")
        mutate_json(root / "placements/chapter01/moon_forest/loot_chest_hill.json", lambda d: d.pop("loot_table", None))
        results.append(expect_failure("loot_chest参照欠落", root, schema, "loot_chestへloot_table参照が必要です"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "loot-tier-ratio")
        def bad_ratio(d):
            for row in d["rare_slot"]["pool"]:
                if row["tier"] == "keepsake_tool":
                    row["weight"] = 15
                elif row["tier"] == "rare_lore":
                    row["weight"] = 50
        mutate_json(root / "loot_tables/chapter01/standard.json", bad_ratio)
        results.append(expect_failure("lootレア枠比率不正", root, schema, "レア枠の内容比は50/35/15です"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "ending-text-drift")
        def bad_ending_text(d):
            d["ending"]["choices"][0]["record_main_line"] = "改作した主行"
        mutate_json(root / "chapters/chapter01_moon_forest.json", bad_ending_text)
        results.append(expect_failure("結末記録正本文言ずれ", root, schema, "canonical text不一致"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "village-report-text-drift")
        def bad_report_text(d):
            d["post_clear"]["village_report_templates"][0]["headline"] = "改作した見出し"
        mutate_json(root / "chapters/chapter01_moon_forest.json", bad_report_text)
        results.append(expect_failure("村報正本文言ずれ", root, schema, "canonical text不一致"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "effect-cycle")
        def cyclic(d):
            d["effects"][0]["depends_on"] = ["farm_full"]
            for row in d["effects"]:
                if row.get("id") == "farm_full":
                    row["depends_on"] = ["moon_cycle_full"]
        mutate_json(root / "chapters/chapter01_moon_forest.json", cyclic)
        results.append(expect_failure("effect依存循環", root, schema, "depends_onが循環"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-rescuer-home")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["rescuer"].__setitem__("home_structure", "missing_structure"))
        results.append(expect_failure("rescuer home構造kind不正", root, schema, "structure_kind/missing_structure"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-variant-shape")
        def bad_variant(d):
            d["conditional_variants"][0]["required_lore_ids"] = []
        mutate_json(root / "preview_pages/chapter05_unsung_tower.json", bad_variant)
        results.append(expect_failure("preview条件差分shape不正", root, schema, "required_lore_idsが不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-primary-channel")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d.__setitem__("primary_channel", "C9"))
        results.append(expect_failure("primary_channel不正", root, schema, "primary_channelが不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-effect-schema")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["effects"][0].__setitem__("schema_version", 0))
        results.append(expect_failure("effect schema_version不正", root, schema, "schema_versionは1以上"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-measurement-hook")
        def bad_hook(d):
            d["post_clear"]["measurement_hooks"]["epilogue_viewed"] = "missing_measurement_hook"
        mutate_json(root / "chapters/chapter01_moon_forest.json", bad_hook)
        results.append(expect_failure("measurement hook参照失敗", root, schema, "measurement_hooks参照を解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-item-ref")
        def bad_item(d):
            d["content_metrics"]["chapter_item_ids"] = ["understory:missing_item"]
        mutate_json(root / "chapters/chapter01_moon_forest.json", bad_item)
        results.append(expect_failure("item参照失敗", root, schema, "item参照を解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "test-owner-boundary")
        target = root / "placements_test/test/vs16/world_page.json"
        mutate_json(target, lambda d: d.__setitem__("content_owner", "chapter01_moon_forest"))
        results.append(expect_failure("test配置owner境界", root, schema, "test境界違反"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-rescuer-role")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["rescuer"].__setitem__("role", "missing_role"))
        results.append(expect_failure("rescuer role contract不正", root, schema, "npc_role/missing_role"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "missing-rescuer-behavior")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["rescuer"].pop("behavior", None))
        results.append(expect_failure("playable rescuer behavior欠落", root, schema, "rescuer behaviorが必要"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-rescuer-source")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["rescuer"].__setitem__("source_placement", "understory:missing_source"))
        results.append(expect_failure("rescuer source配置参照失敗", root, schema, "source_placementを解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-fragment-lore-list")
        def drop_fragment(d):
            d["ending"]["fragment_lore_ids"] = d["ending"]["fragment_lore_ids"][:-1]
        mutate_json(root / "chapters/chapter01_moon_forest.json", drop_fragment)
        results.append(expect_failure("ending fragment件数不一致", root, schema, "fragment_countとfragment_lore_ids件数が一致しません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-blackout")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["ending"]["blackout"].__setitem__("sound_interval_ticks", 999))
        results.append(expect_failure("blackout tick不正", root, schema, "sound_interval_ticksはduration以下"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-effect-target")
        def bad_target(d):
            d["effects"][0]["target_choices"] = ["new_moon"]
        mutate_json(root / "chapters/chapter01_moon_forest.json", bad_target)
        results.append(expect_failure("effect target選択肢不一致", root, schema, "target_choicesとchoice effect参照が一致しません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-village-frame")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["post_clear"]["village_report_templates"][0]["frame"].__setitem__("intro", "改作した枠文"))
        results.append(expect_failure("村報frame正本文言ずれ", root, schema, "frame.intro"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-preview-cue")
        mutate_json(root / "preview_pages/chapter02_unread_harbor.json", lambda d: d["cue"].__setitem__("duration_ticks", 0))
        results.append(expect_failure("preview cue不正", root, schema, "duration_ticksは1以上"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-preview-palette")
        mutate_json(root / "preview_pages/chapter02_unread_harbor.json", lambda d: d.__setitem__("palette", "改作した色"))
        results.append(expect_failure("preview palette正本ずれ", root, schema, "canonical text不一致"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "contract-missing-field")
        contract_target = schema / "canonical_text_contract.json"
        mutate_json(contract_target, lambda d: d["entries"]["TX-01-NOMI02"]["targets"]["understory:chapter02_unread_harbor"].pop("narrator_line", None))
        results.append(expect_failure("canonical contract必須field欠落", root, schema, "必須fieldがありません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-verification-suite")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["verification"]["suites"].__setitem__(0, "smoke"))
        results.append(expect_failure("verification suite形式不正", root, schema, "verification suiteが不正"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "unregistered-verification-suite")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["verification"]["suites"].append("vs999"))
        results.append(expect_failure("verification suite中央登録漏れ", root, schema, "中央回帰集合へ登録されていません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-verification-file")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["verification"]["measurement_trigger_files"].__setitem__(0, "missing/trigger.json"))
        results.append(expect_failure("verification file参照失敗", root, schema, "measurement_trigger_files参照を解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "missing-choice-field")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["ending"]["choices"][0].pop("canonical_text_id", None))
        results.append(expect_failure("choice必須field欠落", root, schema, "必須fieldがありません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "missing-effect-target-field")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["effects"][0].pop("target_choices", None))
        results.append(expect_failure("effect target_choices必須field欠落", root, schema, "必須fieldがありません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-place-sequence-type")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d.__setitem__("place_sequence", "picking_hill"))
        results.append(expect_failure("place_sequence型不正", root, schema, "place_sequenceは配列が必要"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-effect-config-type")
        mutate_json(root / "chapters/chapter01_moon_forest.json", lambda d: d["effects"][0].__setitem__("config", "bad"))
        results.append(expect_failure("effect config型不正", root, schema, "configはobjectが必要"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-affinity-item")
        mutate_json(root / "chapter_affinity_rules.json", lambda d: d["rules"][0]["match"]["item_ids"].__setitem__(0, "understory:missing_affinity_item"))
        results.append(expect_failure("affinity item参照失敗", root, schema, "item_idを解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-affinity-anchor")
        mutate_json(root / "chapter_affinity_rules.json", lambda d: d["destinations"]["chapter02_unread_harbor"]["slots"][0].__setitem__("anchor", "missing_anchor"))
        results.append(expect_failure("affinity anchor参照失敗", root, schema, "anchorを解決できません"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "bad-reef-anchor-field")
        mutate_json(root / "reef_layouts/unread_harbor.json", lambda d: d["anchors"][-1].pop("kind"))
        results.append(expect_failure("reef anchor必須field欠落", root, schema, "必須fieldがありません"))

        # HG-0108g: chapters_test test境界のbad例。
        root, schema = copy_inputs(content_root, schema_root, tmp_path / "testchapter-playable-override")
        test_target = root / "chapters_test/chapter01_moon_forest.json"
        test_target.write_text((root / "chapters_test/chapter03_unheld_square.json").read_text(encoding="utf-8"), encoding="utf-8")
        mutate_json(test_target, lambda d: d.__setitem__("canonical_id", "chapter01_moon_forest"))
        results.append(expect_failure("test overrideのplayable本番章上書き", root, schema, "planned章だけをoverrideできます"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "testchapter-canon-text")
        def canon_leak(d):
            d["ending"]["choices"][0]["canonical_text_id"] = "TX-END-REC01"
        mutate_json(root / "chapters_test/chapter03_unheld_square.json", canon_leak)
        results.append(expect_failure("test章の正典text id混入", root, schema, "TX-TEST-接頭辞が必要です"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "testchapter-production-adapter")
        mutate_json(root / "chapters_test/chapter03_unheld_square.json", lambda d: d.__setitem__("boss", dict(d["boss"], adapter="moon_wolf_chapter01")))
        results.append(expect_failure("test章のproduction adapter使用", root, schema, "test scope entryが必要です"))

        root, schema = copy_inputs(content_root, schema_root, tmp_path / "fog-initial-clear-empty")
        def empty_initial_clear(d):
            row = d["chapters"]["chapter02_unread_harbor"]["initial_clear_regions"][0]
            row["z"] = -101
            row["length"] = 11
        mutate_json(root / "chapter_fog_rules.json", empty_initial_clear)
        results.append(expect_failure("霧初期clearのcell中心0件", root, schema, "初期clearが空"))


    passed = sum(1 for result in results if result)
    if passed == len(results):
        print(f"content definitions selftest passed: {passed} bad examples failed as expected")
        return 0
    print(f"content definitions selftest failed: {passed}/{len(results)} bad examples failed as expected")
    return 1


def expect_loot_failure(root: Path, schema: Path, loot_dir: Path, needle: str) -> bool:
    errors, _, _ = validate_content(root, schema, loot_dir)
    matched = any(needle in error for error in errors)
    status = "PASS" if matched else "FAIL"
    print(f"{status}: 結末fragment loot混入")
    if not matched:
        print(f"  expected error containing: {needle}")
        for error in errors[:10]:
            print(f"  actual: {error}")
    return matched


def main() -> int:
    parser = argparse.ArgumentParser(description="The Understory content definitions lint")
    parser.add_argument("command", choices=("check", "selftest"))
    parser.add_argument("--content-root", type=Path, default=DEFAULT_CONTENT_ROOT)
    parser.add_argument("--schema-root", type=Path, default=DEFAULT_SCHEMA_ROOT)
    args = parser.parse_args()
    if args.command == "check":
        return check(args.content_root, args.schema_root)
    return selftest(args.content_root, args.schema_root)


if __name__ == "__main__":
    sys.exit(main())
