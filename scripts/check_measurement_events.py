#!/usr/bin/env python3
"""HG-0107h measurement event catalog lint。

docs/41 §3.2-2/§6.6、`MeasurementEvents`、client echo whitelist、
trigger table、`work/measurement/event_classification.json` を突合し、
49 event全件が implemented/manual/justified_deferred へ分類されていることを検査する。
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
DOC41 = REPO_ROOT / "docs/41_playtest_plan.md"
EVENTS_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementEvents.java"
ECHO_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/network/MeasurementClientEventPayload.java"
CLASSIFICATION = REPO_ROOT / "work/measurement/event_classification.json"
CONTENT_LINT = REPO_ROOT / "scripts/check_measurement_content.py"

EVENT_NAME = re.compile(r"^[a-z][a-z0-9_]*(?:\.[a-z0-9_]+)+$")
JAVA_EVENT = re.compile(r'public static final String (\w+) = "([^"]+)";')
JAVA_SOURCE = re.compile(r'Map\.entry\((\w+), "(server|client|hybrid|observer)"\)')
ECHO_KIND = re.compile(r"^\s*([A-Z][A-Z0-9_]*)\(\d+\)([,;])", re.MULTILINE)
EXPECTED_EVENTS = 49
EXPECTED_ECHO_KINDS = {"FPS_SAMPLE", "UI_BIND_CLOSE", "INSPECT_LORE", "SE_FIRED", "SYNC_ECHO"}
CLIENT_EVENT_ECHO = {
    "inspect.lore": "INSPECT_LORE",
    "ui.bind.close": "UI_BIND_CLOSE",
    "se.fired": "SE_FIRED",
    "multi.event.sync": "SYNC_ECHO",
}
ALLOWED_STATUSES = {"implemented", "manual", "justified_deferred"}
ALLOWED_METHODS = {"server", "client", "hybrid", "manual", "deferred"}


def load_json(path: Path, errors: list[str]):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"JSONを読めません: {path}: {exc}")
        return None


def doc_events(errors: list[str]) -> set[str]:
    try:
        lines = DOC41.read_text(encoding="utf-8").splitlines()
    except Exception as exc:
        errors.append(f"docs/41を読めません: {exc}")
        return set()
    events: set[str] = set()
    in_322 = False
    in_66 = False
    for line in lines:
        if line.startswith("#### 3.2-2 "):
            in_322 = True
            continue
        if in_322 and line.startswith("#### 3.2-3 "):
            in_322 = False
            continue
        if line.startswith("### 6.6 "):
            in_66 = True
            continue
        if in_66 and line.startswith("### 6.7 "):
            in_66 = False
            continue
        if not (in_322 or in_66) or not line.startswith("|"):
            continue
        cells = line.split("|")
        if len(cells) < 2:
            continue
        first_cell = cells[1]
        for candidate in re.findall(r"`([^`]+)`", first_cell):
            if EVENT_NAME.fullmatch(candidate):
                events.add(candidate)
    return events


def java_catalog(errors: list[str]) -> tuple[set[str], dict[str, str]]:
    try:
        text = EVENTS_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"MeasurementEvents.javaを読めません: {exc}")
        return set(), {}
    constants = dict(JAVA_EVENT.findall(text))
    events = set(constants.values())
    sources: dict[str, str] = {}
    for constant_name, source in JAVA_SOURCE.findall(text):
        event = constants.get(constant_name)
        if event:
            sources[event] = source
    return events, sources



def echo_kinds(errors: list[str]) -> set[str]:
    try:
        text = ECHO_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"MeasurementClientEventPayload.javaを読めません: {exc}")
        return set()
    enum_start = text.find("public enum EchoKind")
    enum_end = text.find("\n    }", enum_start)
    if enum_start < 0 or enum_end < 0:
        errors.append("MeasurementClientEventPayload.java: EchoKind enumを読めません")
        return set()
    return {match[0] for match in ECHO_KIND.findall(text[enum_start:enum_end])}


def validate_classification(errors: list[str]) -> tuple[dict[str, dict], list[dict]]:
    data = load_json(CLASSIFICATION, errors)
    if not isinstance(data, dict):
        return {}, []
    if data.get("schema_version") != 1:
        errors.append("event_classification.json: schema_versionは1が必要です")
    rows = data.get("classifications")
    if not isinstance(rows, dict):
        errors.append("event_classification.json: classifications objectがありません")
        rows = {}
    normalized: dict[str, dict] = {}
    for event, row in rows.items():
        label = f"event_classification.json:{event}"
        if not isinstance(event, str) or not EVENT_NAME.fullmatch(event):
            errors.append(f"{label}: event名が不正です")
            continue
        if not isinstance(row, dict):
            errors.append(f"{label}: objectが必要です")
            continue
        status = row.get("status")
        method = row.get("method")
        if status not in ALLOWED_STATUSES:
            errors.append(f"{label}: statusが不正です: {status}")
        if method not in ALLOWED_METHODS:
            errors.append(f"{label}: methodが不正です: {method}")
        elif status == "implemented" and method not in {"server", "client", "hybrid"}:
            errors.append(f"{label}: implementedはserver/client/hybridである必要があります method={method}")
        elif status == "manual" and method != "manual":
            errors.append(f"{label}: manualはmethod=manualである必要があります method={method}")
        elif status == "justified_deferred" and method != "deferred":
            errors.append(f"{label}: justified_deferredはmethod=deferredである必要があります method={method}")
        if not isinstance(row.get("owner"), str) or not row.get("owner"):
            errors.append(f"{label}: ownerがありません")
        normalized[event] = row
    declared_statuses = data.get("statuses")
    if sorted(declared_statuses or []) != sorted(ALLOWED_STATUSES):
        errors.append("event_classification.json: statusesはimplemented/manual/justified_deferredの3種だけである必要があります")
    deferred = data.get("deferred_capabilities")
    if not isinstance(deferred, list):
        errors.append("event_classification.json: deferred_capabilities配列がありません")
        deferred = []
    for index, row in enumerate(deferred):
        label = f"event_classification.json:deferred_capabilities[{index}]"
        if not isinstance(row, dict):
            errors.append(f"{label}: objectが必要です")
            continue
        if not row.get("id") or not row.get("reason"):
            errors.append(f"{label}: id/reasonがありません")
        if row.get("status") != "justified_deferred":
            errors.append(f"{label}: statusはjustified_deferredである必要があります")
        if row.get("id") == "unimplemented_molder_effect_types":
            effect_types = row.get("effect_types")
            if not isinstance(effect_types, list) or any(not isinstance(item, str) or not item for item in effect_types):
                errors.append(f"{label}: effect_typesは空でない文字列の配列である必要があります")
    return normalized, deferred


def validate_trigger_table(errors: list[str]) -> None:
    scripts_dir = str(REPO_ROOT / "scripts")
    if scripts_dir not in sys.path:
        sys.path.insert(0, scripts_dir)
    try:
        import check_measurement_content  # pylint: disable=import-error
    except Exception as exc:
        errors.append(f"check_measurement_content.pyをimportできません: {exc}")
        return
    content_errors: list[str] = []
    rows, canonical = check_measurement_content.validate_triggers(content_errors)
    if content_errors:
        errors.extend(f"trigger table: {error}" for error in content_errors)
    if canonical and len(rows) >= 26 and len(canonical) == 26:
        non_implemented = sorted(
            moment_id for moment_id, row in rows.items()
            if row.get("owner") not in {"hg0107d", "hg0107e", "c204", "c205", "c206", "c207", "c208"}
        )
        if non_implemented:
            errors.append(f"trigger tableに未接続ownerのM-IDがあります: {non_implemented}")


def check() -> int:
    errors: list[str] = []
    docs = doc_events(errors)
    java, java_sources = java_catalog(errors)
    classifications, deferred = validate_classification(errors)
    echoes = echo_kinds(errors)

    if docs and len(docs) != EXPECTED_EVENTS:
        errors.append(f"docs/41のevent数は49である必要があります count={len(docs)} missing_or_extra={sorted(docs)}")
    if java and len(java) != EXPECTED_EVENTS:
        errors.append(f"MeasurementEventsのevent数は49である必要があります count={len(java)}")
    if len(classifications) != EXPECTED_EVENTS:
        errors.append(f"event_classification.jsonは49件分類する必要があります count={len(classifications)}")

    for name, rows in (("docs/41", docs), ("MeasurementEvents", java), ("event_classification", set(classifications))):
        if not rows:
            continue
        reference = docs or java or set(classifications)
        missing = sorted(reference - rows)
        extra = sorted(rows - reference)
        if missing:
            errors.append(f"{name}に正典eventが不足しています: {missing}")
        if extra:
            errors.append(f"{name}に正典外eventがあります: {extra}")

    if docs and java:
        if sorted(docs - java):
            errors.append(f"MeasurementEventsにdocs/41のeventが不足しています: {sorted(docs - java)}")
        if sorted(java - docs):
            errors.append(f"MeasurementEventsにdocs/41へないeventがあります: {sorted(java - docs)}")
    if set(classifications) and java:
        missing_classification = sorted(java - set(classifications))
        unknown_classification = sorted(set(classifications) - java)
        if missing_classification:
            errors.append(f"implemented/manual/justified_deferredへ未分類のeventがあります: {missing_classification}")
        if unknown_classification:
            errors.append(f"event_classification.jsonにMeasurementEventsへないeventがあります: {unknown_classification}")
        for event in sorted(set(classifications) & java):
            row = classifications[event]
            source = java_sources.get(event)
            if source is None:
                errors.append(f"MeasurementEvents:{event}: SOURCES entryがありません")
                continue
            status = row.get("status")
            method = row.get("method")
            if status == "implemented" and method != source:
                errors.append(f"event_classification.json:{event}: method={method}とMeasurementEvents source={source}が不一致です")
            if status == "manual" and source != "observer":
                errors.append(f"event_classification.json:{event}: manual eventのMeasurementEvents sourceはobserverである必要があります source={source}")

    if echoes != EXPECTED_ECHO_KINDS:
        errors.append(
            "client echo whitelistが不正です "
            f"missing={sorted(EXPECTED_ECHO_KINDS - echoes)} extra={sorted(echoes - EXPECTED_ECHO_KINDS)}"
        )
    for event, kind in CLIENT_EVENT_ECHO.items():
        row = classifications.get(event)
        if row and row.get("status") == "implemented" and kind not in echoes:
            errors.append(f"{event}に必要なclient echo kindがありません: {kind}")

    for row in deferred:
        related = row.get("related_event")
        if related not in java:
            errors.append(f"deferred capabilityのrelated_eventが49 eventへありません: {row.get('id')} related={related}")

    validate_trigger_table(errors)

    if errors:
        for error in errors:
            print(f"FAIL {error}", file=sys.stderr)
        print(f"measurement event check failed errors={len(errors)}", file=sys.stderr)
        return 1
    counts = {status: sum(1 for row in classifications.values() if row.get("status") == status) for status in sorted(ALLOWED_STATUSES)}
    print(
        "measurement event check passed: "
        f"{EXPECTED_EVENTS} events classified implemented={counts['implemented']} "
        f"manual={counts['manual']} justified_deferred={counts['justified_deferred']}; "
        "client echo whitelist and canonical 26 M-ID plus implemented chapter trigger table are consistent"
    )
    return 0


def copy_clean_repo(destination: Path) -> None:
    shutil.copytree(REPO_ROOT, destination, ignore=shutil.ignore_patterns(
        ".git", "run", "run-*", ".gradle", "build", "node_modules", "__pycache__"))


def selftest() -> int:
    with tempfile.TemporaryDirectory(prefix="understory-event-lint-") as temp:
        copied = Path(temp) / "repo"
        copy_clean_repo(copied)
        script = copied / "scripts/check_measurement_events.py"

        def run() -> subprocess.CompletedProcess[str]:
            return subprocess.run(
                [sys.executable, str(script), "check"], cwd=copied,
                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)

        clean = run()
        if clean.returncode != 0:
            print("selftest failed: clean tree did not pass\n" + clean.stdout, file=sys.stderr)
            return 1

        class_file = copied / "work/measurement/event_classification.json"
        original = class_file.read_text(encoding="utf-8")
        data = json.loads(original)
        data["classifications"].pop("session.meta")
        class_file.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        missing = run()
        if missing.returncode == 0 or "未分類" not in missing.stdout:
            print("selftest failed: missing classification was not detected", file=sys.stderr)
            return 1

        class_file.write_text(original, encoding="utf-8")
        data = json.loads(original)
        data["classifications"]["session.meta"]["status"] = "unknown_status"
        class_file.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        bad_status = run()
        if bad_status.returncode == 0 or "statusが不正" not in bad_status.stdout:
            print("selftest failed: invalid status was not detected", file=sys.stderr)
            return 1

        class_file.write_text(original, encoding="utf-8")
        data = json.loads(original)
        data["classifications"]["session.meta"]["method"] = "manual"
        class_file.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        mismatched_method = run()
        if mismatched_method.returncode == 0 or "implementedはserver/client/hybrid" not in mismatched_method.stdout:
            print("selftest failed: status/method mismatch was not detected", file=sys.stderr)
            return 1

        class_file.write_text(original, encoding="utf-8")
        data = json.loads(original)
        data["classifications"]["session.meta"]["method"] = "hybrid"
        class_file.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        mismatched_source = run()
        if mismatched_source.returncode == 0 or "MeasurementEvents source=serverが不一致" not in mismatched_source.stdout:
            print("selftest failed: Java source/classification method mismatch was not detected", file=sys.stderr)
            return 1

        class_file.write_text(original, encoding="utf-8")
        events_java = copied / "mod/src/main/java/com/understory/measurement/MeasurementEvents.java"
        java_original = events_java.read_text(encoding="utf-8")
        events_java.write_text(java_original.replace(
            "    private static final Set<String> EVENTS = Set.of(",
            "    public static final String TEST_EXTRA = \"test.extra\";\n\n"
            "    private static final Set<String> EVENTS = Set.of(",
            1,
        ), encoding="utf-8")
        extra_event = run()
        if extra_event.returncode == 0 or "event数は49" not in extra_event.stdout:
            print("selftest failed: extra MeasurementEvents entry was not detected", file=sys.stderr)
            return 1

        events_java.write_text(java_original, encoding="utf-8")
        echo_java = copied / "mod/src/main/java/com/understory/network/MeasurementClientEventPayload.java"
        echo_original = echo_java.read_text(encoding="utf-8")
        echo_java.write_text(echo_original.replace("        SYNC_ECHO(5);", "        SYNC_ECHO(5),\n        EXTRA_ECHO(6);", 1), encoding="utf-8")
        extra_echo = run()
        if extra_echo.returncode == 0 or "client echo whitelist" not in extra_echo.stdout:
            print("selftest failed: extra echo kind was not detected", file=sys.stderr)
            return 1

    print("measurement event lint selftest passed: clean tree passes; missing/invalid/mismatched classification, Java source mismatch, extra event, and echo whitelist expansion fail")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    return check() if args.command == "check" else selftest()


if __name__ == "__main__":
    raise SystemExit(main())
