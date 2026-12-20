#!/usr/bin/env python3
"""Select applicable review-checklist items from changed paths."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from classify_change_risk import diff_paths
from review_checklist_ids import CHECKLIST, checklist_body_items


def checklist_items() -> dict[str, str]:
    return {
        item.item_id: item.title
        for item in checklist_body_items(CHECKLIST.read_text(encoding="utf-8"))
    }


CORE_IDS = [
    "C1", "C2", "C3", "C4", "C5",
    "D1", "D2", "D3",
    "E1", "E2", "E3",
]

PROCESS_CONTEXT_PREFIXES = (
    "work/handoff/",
    "work/scrum/",
    "work/audits/",
    "work/design/",
    "work/todo/",
)
PROCESS_CONTEXT_EXACT = {"state.md", "agents.md", "docs/42_risk_register.md"}


def is_process_context_path(path: str) -> bool:
    return path in PROCESS_CONTEXT_EXACT or path.startswith(PROCESS_CONTEXT_PREFIXES)

TRIGGER_RULES: list[tuple[str, tuple[str, ...], list[str]]] = [
    (
        "canon-content",
        (
            "docs/52",
            "understory_content/lore_pages/",
            "understory_content/chapters/",
            "understory_content/placements/",
            "canonical_text",
            "check_canon",
            "work/canon/",
        ),
        [
            "C7", "C13", "C32", "C35", "D127", "D128", "D130", "D147", "D148",
            "D172", "D181", "D182", "D196", "D216", "D221", "D231", "D232", "E13",
        ],
    ),
    (
        "privacy-container",
        (
            "privacy",
            "ownerprivacy",
            "payloadprivacy",
            "container",
            "inventory",
            "menu",
            "chest",
            "hopper",
            "ender",
            "trashbin",
            "salvage",
            "namingstand",
            "naming_stand",
            "discard/",
            "delivery",
            "letter/",
            "mailbox",
            "postbox",
            "compass",
        ),
        [
            "C6", "C8", "C14", "C19", "C21", "C25", "C26", "C27", "C28",
            "C29", "C30", "C31", "C32", "D79", "D89", "D90", "D92", "D108",
            "D147", "D175", "D177", "D179", "D180", "D182", "D217", "D218", "D222",
            "D223", "E15",
        ],
    ),
    (
        "persistence-schema",
        (
            "attachment/",
            "saveddata",
            "schema",
            "migration",
            "codec",
            "chapterprogress",
            "playerchapterstates",
            "villagereportdata",
        ),
        [
            "C3b", "D4", "D15", "D37", "D38", "D39", "D40", "D41", "D42",
            "D43", "D44", "D68", "D69", "D72", "D74", "D91", "D101", "D132",
            "D160", "D174", "D179", "D180", "D181", "D186", "D188", "D189", "D197",
            "D203", "D208", "D214", "D217", "D219", "D220", "D221", "E19", "E25",
        ],
    ),
    (
        "worldgen-terrain",
        (
            "worldgen",
            "terrain",
            "height",
            "biome",
            "chunk",
            "structure",
            "anchor",
            "placement",
        ),
        [
            "C9", "C10", "C11", "C12", "D5", "D9", "D10", "D11", "D20",
            "D21", "D24", "D25", "D26", "D28", "D32", "D149", "D150",
            "D153", "D154", "D155", "D156", "D157", "D158", "D159", "D160", "D161",
            "D162", "D163", "D164", "D165", "D166", "D167", "D168", "D169", "D170",
            "D171", "D172", "D174", "D192", "D193", "D195", "D202", "D204", "D206",
            "D208", "D215", "E11", "E16", "E20", "E21", "E24",
        ],
    ),
    (
        "entity-lifecycle",
        (
            "entity",
            "mob",
            "npc",
            "wolf",
            "nomi",
            "companion",
            "lifecycle",
            "deferred",
            "spawn",
        ),
        [
            "D6", "D22", "D23", "D33", "D34", "D35", "D45", "D46", "D47",
            "D48", "D49", "D50", "D51", "D52", "D53", "D54", "D55", "D56",
            "D57", "D60", "D61", "D62", "D63", "D64", "D65", "D66", "D67",
            "D139", "D141", "D142", "D143", "D144", "D146", "D148", "D151",
            "D174", "D186", "D190", "D192", "D193", "D197", "D198", "D199", "D200",
            "D203", "D204", "D206", "D208", "D209", "D210", "D211", "D212", "D213",
            "D214", "D224", "D226", "D260", "D261", "E9", "E18", "E28", "E30",
        ],
    ),
    (
        "network-measurement",
        (
            "payload",
            "network",
            "measurement",
            "jsonl",
            "eventcatalog",
            "event_catalog",
            "logger",
        ),
        [
            "D16", "D93", "D95", "D96", "D97", "D98", "D99", "D100", "D102",
            "D103", "D104", "D105", "D106", "D110", "D111", "D112", "D113", "D114",
            "D115", "D116", "D117", "D118", "D119", "D187", "D201", "D207", "D225",
            "D227", "D228", "D230", "E22", "E23", "E43", "E44",
        ],
    ),
    (
        "gradle-build",
        (
            "mod/build.gradle",
            "mod/gradle.properties",
            "verification-metadata",
        ),
        ["D234", "D235"],
    ),
    (
        "asset-generation",
        (
            "scripts/generate_",
            "scripts/asset_ogg",
            "work/assets/",
            "assets/understory/sounds/",
        ),
        [
            "D120", "D237", "D238", "D239", "E5", "E13",
        ],
    ),
    (
        "verification-automation",
        (
            "scripts/check_",
            "scripts/run-vs",
            "run-verification-gate",
            "verify/",
            "fixture",
            ".github/workflows/",
        ),
        [
            "D120", "D137", "D152", "D156", "D158", "D160", "D161", "D162", "D164",
            "D178", "D191", "D192", "D194", "D205", "D215", "D230", "D231", "D232",
            "D233", "D234", "D237", "D239", "E4", "E5", "E6", "E7", "E8", "E12", "E17", "E18",
            "E25", "E26", "E27", "E28", "E29", "E30", "E31", "E41", "E43", "E44",
        ],
    ),
    (
        "ui-client",
        (
            "/client/",
            "screen",
            "font",
            "tooltip",
            "shader",
            "sound",
            "work/ui_specimen/",
            "models/block/",
            "models/item/",
            "blockstates/",
            ".png",
        ),
        [
            "C18", "C20", "C22", "C33", "C34", "D13", "D14", "D29", "D30",
            "D31", "D198", "D202", "D206", "D225", "D229", "D232", "D258", "D259", "D260", "E13", "E14",
            "E22", "E23", "U1", "U2", "U3", "U4", "U5", "U6", "U7", "U8",
        ],
    ),
    (
        "process-handoff",
        (
            "work/handoff/",
            "work/scrum/",
            "work/audits/",
            "work/design/",
            "work/todo/",
            "docs/42_risk_register.md",
            "handoff_graph",
            "process_metrics",
            "pr_merge_readiness",
            "review_context",
            "check_review_checklist_sync",
            "classify_change_risk",
            "agents.md",
            "state.md",
        ),
        [
            "D120", "D123", "D124", "D125", "D126", "D134", "D135", "D136", "D138",
            "D230", "D231", "D236", "D256", "D257", "E7", "E31",
        ],
    ),
]


def ordered_checklist_ids() -> list[str]:
    return list(checklist_items().keys())


def select_contexts(paths: list[str]) -> dict[str, list[str]]:
    """Return checklist IDs grouped by trigger name."""
    lowered = [path.lower() for path in paths]
    selected: dict[str, list[str]] = {"core": list(CORE_IDS)}
    for group, needles, ids in TRIGGER_RULES:
        candidate_paths = lowered
        if group != "process-handoff":
            candidate_paths = [path for path in lowered if not is_process_context_path(path)]
        if any(needle in path for path in candidate_paths for needle in needles):
            selected[group] = list(ids)

    order = {item_id: index for index, item_id in enumerate(ordered_checklist_ids())}
    seen: set[str] = set()
    deduped: dict[str, list[str]] = {}
    for group, ids in selected.items():
        unique = []
        for item_id in sorted(ids, key=lambda value: order.get(value, 999)):
            if item_id in seen:
                continue
            seen.add(item_id)
            unique.append(item_id)
        deduped[group] = unique
    return deduped


def compact_report(selection: dict[str, list[str]]) -> str:
    items = checklist_items()
    lines: list[str] = []
    for group, ids in selection.items():
        lines.append(f"## {group}")
        for item_id in ids:
            lines.append(f"- {item_id} {items.get(item_id, '(checklist本文を参照)')}")
    return "\n".join(lines)


def full_report(selection: dict[str, list[str]]) -> str:
    wanted = {item_id for ids in selection.values() for item_id in ids}
    return "\n".join(
        item.line
        for item in checklist_body_items(CHECKLIST.read_text(encoding="utf-8"))
        if item.item_id in wanted
    )


def selftest() -> int:
    failures: list[str] = []

    def ids_for(paths: list[str]) -> set[str]:
        selection = select_contexts(paths)
        return {item_id for ids in selection.values() for item_id in ids}

    ui_ids = ids_for(["mod/src/main/java/com/understory/client/BookScreen.java"])
    for expected in ("U1", "U8", "C18", "E14", "D260"):
        if expected not in ui_ids:
            failures.append(f"UI path does not select {expected}")
    block_model_ids = ids_for(["mod/src/main/resources/assets/understory/models/block/example.json"])
    if "D259" not in block_model_ids:
        failures.append("block model path does not select D259")

    schema_ids = ids_for(["mod/src/main/java/com/understory/attachment/PlayerChapterStates.java"])
    for expected in ("C3b", "D4", "D132"):
        if expected not in schema_ids:
            failures.append(f"persistence path does not select {expected}")

    script_ids = ids_for(["scripts/check_content_definitions.py"])
    for expected in ("D137", "D234", "E26", "E27", "E31"):
        if expected not in script_ids:
            failures.append(f"lint script path does not select {expected}")

    gradle_ids = ids_for(["mod/build.gradle", "mod/gradle/verification-metadata.xml"])
    for expected in ("D234", "D235"):
        if expected not in gradle_ids:
            failures.append(f"gradle build path does not select {expected}")

    items = checklist_items()
    trigger_ids = set(CORE_IDS)
    for _, _, ids in TRIGGER_RULES:
        trigger_ids.update(ids)
    unknown_trigger_ids = sorted(item_id for item_id in trigger_ids if item_id not in items)
    if unknown_trigger_ids:
        failures.append(f"trigger rules reference checklist items missing from body: {','.join(unknown_trigger_ids)}")
    for expected in ("D192", "D226", "D233"):
        if expected not in items:
            failures.append(f"restored checklist item missing from extraction table: {expected}")
    manual_report = compact_report({"manual": ["D192", "D226", "D233"]})
    for expected in ("D192", "D226", "D233"):
        if f"- {expected} " not in manual_report:
            failures.append(f"compact report does not expand restored item {expected}")
    if "(checklist本文を参照)" in manual_report:
        failures.append("compact report still marks restored representative items as missing")

    verification_ids = ids_for(["scripts/run-vs-restart-regression.sh"])
    for expected in ("D192", "D233", "E41"):
        if expected not in verification_ids:
            failures.append(f"verification runner path does not select {expected}")

    sync_script_ids = ids_for(["scripts/check_review_checklist_sync.py"])
    if "D236" not in sync_script_ids:
        failures.append("checklist sync script path does not select D236")

    entity_ids = ids_for(["mod/src/main/java/com/understory/nomi/NomiEntity.java"])
    for expected in ("D190", "D192", "D224", "D226", "D260", "D261"):
        if expected not in entity_ids:
            failures.append(f"entity path does not select {expected}")

    delivery_ids = ids_for(["mod/src/main/java/com/understory/discard/OriginDeliveryService.java"])
    for expected in ("D147", "D175", "D217", "D218"):
        if expected not in delivery_ids:
            failures.append(f"delivery path does not select {expected}")

    compass_ids = ids_for(["mod/src/main/java/com/understory/item/EdgeCompassItem.java"])
    if "D223" not in compass_ids:
        failures.append("compass path does not select D223")

    structure_ids = ids_for(["mod/src/main/resources/data/understory/structure/harbor/harbor_ship_bow.nbt"])
    for expected in ("D153", "D172", "D215"):
        if expected not in structure_ids:
            failures.append(f"structure path does not select {expected}")

    measurement_ids = ids_for(["mod/src/main/java/com/understory/measurement/MeasurementEvents.java"])
    for expected in ("D227", "D230", "E43", "E44"):
        if expected not in measurement_ids:
            failures.append(f"measurement path does not select {expected}")

    sound_ids = ids_for(["mod/src/main/java/com/understory/sound/AmbientAudioService.java"])
    for expected in ("D229", "D232"):
        if expected not in sound_ids:
            failures.append(f"sound path does not select {expected}")

    asset_ids = ids_for(["scripts/asset_ogg.py"])
    for expected in ("D237", "D238", "D239"):
        if expected not in asset_ids:
            failures.append(f"asset generation path does not select {expected}")

    process_ids = ids_for(["scripts/review_context.py"])
    for expected in ("D230", "D231", "D236"):
        if expected not in process_ids:
            failures.append(f"process path does not select {expected}")

    todo_process_cases = (
        ("work/todo/xhigh_queue.md", None),
        ("work/todo/xhigh_measurement_physical_removal_474.md", "D227"),
        ("work/todo/xhigh_forecast_page_canon_347.md", "C7"),
        ("work/todo/xhigh_chest_design.md", "C6"),
    )
    for todo_path, unexpected in todo_process_cases:
        todo_process_ids = ids_for([todo_path])
        for expected in ("D123", "D134", "D136", "D256", "D257", "E31"):
            if expected not in todo_process_ids:
                failures.append(f"x-high todo path does not select {expected}: {todo_path}")
        if unexpected and unexpected in todo_process_ids:
            failures.append(f"x-high todo path must not select product item {unexpected}: {todo_path}")

    risk_process_ids = ids_for(["docs/42_risk_register.md"])
    for expected in ("D123", "D134", "D136", "D256", "D257", "E31"):
        if expected not in risk_process_ids:
            failures.append(f"risk register path does not select {expected}")

    for process_path in ("work/audits/example.md", "work/design/example.md"):
        audit_process_ids = ids_for([process_path])
        for expected in ("D123", "D134", "D136", "D256", "D257", "E31"):
            if expected not in audit_process_ids:
                failures.append(f"audit/design path does not select {expected}: {process_path}")

    runtime_ids = ids_for(["mod/src/main/java/com/understory/measurement/MeasurementEvents.java"])
    if "D136" in runtime_ids:
        failures.append("runtime path must not select process-only D136")

    handoff_privacy_ids = ids_for(["work/handoff/nodes/HG-0110-multiplayer-owner-privacy-pattern.md"])
    if "D136" not in handoff_privacy_ids:
        failures.append("handoff node path does not select process-handoff")
    for unexpected in ("C6", "D79"):
        if unexpected in handoff_privacy_ids:
            failures.append(f"handoff-only path must not select product privacy item {unexpected}")

    schema_contract_ids = ids_for(["work/schema/content_registry_contract.json"])
    if "C3b" not in schema_contract_ids:
        failures.append("machine schema contract does not select persistence-schema")

    workflow_ids = ids_for([".github/workflows/build-security.yml"])
    for unexpected in ("U1", "C18"):
        if unexpected in workflow_ids:
            failures.append(f"workflow path must not select ui-client item {unexpected}")

    process_metrics_ids = ids_for(["scripts/process_metrics.py"])
    for unexpected in ("D117", "D119"):
        if unexpected in process_metrics_ids:
            failures.append(f"process metrics path must not select gameplay measurement item {unexpected}")
    for expected in ("D136", "D138"):
        if expected not in process_metrics_ids:
            failures.append(f"process metrics path does not select {expected}")

    canon_ids = ids_for(["mod/src/main/resources/data/understory/understory_content/lore_pages/chapter01_f02.json"])
    for expected in ("C7", "D128"):
        if expected not in canon_ids:
            failures.append(f"canon resource path does not select {expected}")

    core_ids = ids_for(["README.md"])
    for expected in ("C1", "D1", "E1"):
        if expected not in core_ids:
            failures.append(f"core review items missing: {expected}")

    selection = select_contexts(["mod/src/main/java/com/understory/client/BookScreen.java"])
    flattened = [item_id for ids in selection.values() for item_id in ids]
    if len(flattened) != len(set(flattened)):
        failures.append("selected checklist IDs contain duplicates")
    report = compact_report(selection)
    if "U1" not in report or "## ui-client" not in report:
        failures.append("compact report does not include group and item summary")

    if failures:
        for failure in failures:
            print(f"selftest failed: {failure}")
        return 1
    print("review context selftest passed")
    return 0


def read_paths_file(path_arg: str) -> list[str]:
    if path_arg == "-":
        raw = sys.stdin.read()
    else:
        raw = Path(path_arg).read_text(encoding="utf-8")
    return [line.strip() for line in raw.splitlines() if line.strip()]


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--git-base", help="diff this git ref against HEAD using three-dot diff")
    source.add_argument("--paths-file", help="read newline-separated paths; use - for stdin")
    source.add_argument("--selftest", action="store_true", help="run selector selftest")
    parser.add_argument("--full", action="store_true", help="print full checklist rows instead of compact summaries")
    args = parser.parse_args(argv)

    if args.selftest:
        return selftest()
    if args.git_base:
        paths = diff_paths(args.git_base)
    else:
        paths = read_paths_file(args.paths_file)
    selection = select_contexts(paths)
    print(full_report(selection) if args.full else compact_report(selection))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
