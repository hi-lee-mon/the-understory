#!/usr/bin/env python3
"""measurement event contract lint。

`work/measurement/event_contract.json`、event catalog、aggregation reader、
valid/invalid fixtureを突合し、実装イベント行と集計が読むfieldのずれをCIで防ぐ。
"""

from __future__ import annotations

import argparse
import ast
import contextlib
import copy
import io
import json
import re
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
SCRIPTS_DIR = str(REPO_ROOT / "scripts")
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import measurement_contract  # pylint: disable=wrong-import-position
import check_measurement_events  # pylint: disable=wrong-import-position

ANALYZER = REPO_ROOT / "scripts/analyze_measurement_log.py"
VALID_FIXTURE = REPO_ROOT / "work/fixtures/measurement_contract/valid/events.jsonl"
POSTHOC_VALID_FIXTURE = REPO_ROOT / "work/fixtures/measurement_contract/valid/posthoc_rows.jsonl"
INVALID_MANIFEST = REPO_ROOT / "work/fixtures/measurement_contract/invalid/manifest.json"
IMPLEMENTATION_SOURCES = (
    REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementService.java",
    REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementGameplayService.java",
)
MEASUREMENT_SERVICE = IMPLEMENTATION_SOURCES[0]
MEASUREMENT_GAMEPLAY = IMPLEMENTATION_SOURCES[1]
ECHO_PAYLOAD = REPO_ROOT / "mod/src/main/java/com/understory/network/MeasurementClientEventPayload.java"
ECHO_METRIC_EVENTS = ("perf.mspt", "session.end", "session.logout", "player.quit")
EXPECTED_EVENTS = 49
ENVELOPE_LITERAL_KEYS = {
    "build", "data", "dim", "event", "layer", "session_id", "tester_id", "tick", "ts", "wall_ms", "x", "y", "z",
}
DYNAMIC_LITERAL_PREFIXES = ("echo_accepted_", "echo_drop_")

def analyzer_data_reads() -> set[str]:
    """集計scriptがdata payloadから読む文字列keyをASTで抽出する。"""
    tree = ast.parse(ANALYZER.read_text(encoding="utf-8"), filename=str(ANALYZER))
    keys: set[str] = set()
    for node in ast.walk(tree):
        if not isinstance(node, ast.Call):
            continue
        if (isinstance(node.func, ast.Attribute) and node.func.attr == "get"
                and node.args and isinstance(node.args[0], ast.Constant)
                and isinstance(node.args[0].value, str)):
            target = node.func.value
            is_data_of = (isinstance(target, ast.Call) and isinstance(target.func, ast.Name)
                          and target.func.id == "data_of")
            is_plain_data = isinstance(target, ast.Name) and target.id == "data"
            if is_data_of or is_plain_data:
                keys.add(node.args[0].value)
        if (isinstance(node.func, ast.Name) and node.func.id == "first_number"
                and len(node.args) > 1):
            first = node.args[0]
            if (isinstance(first, ast.Call) and isinstance(first.func, ast.Name)
                    and first.func.id == "data_of"):
                keys.update(arg.value for arg in node.args[1:]
                            if isinstance(arg, ast.Constant) and isinstance(arg.value, str))
    return keys


def validate_event_catalog_consistency(contract: dict, errors: list[str]) -> None:
    nested_errors: list[str] = []
    docs = check_measurement_events.doc_events(nested_errors)
    java, _java_sources = check_measurement_events.java_catalog(nested_errors)
    classifications, _deferred = check_measurement_events.validate_classification(nested_errors)
    errors.extend(f"event catalog lint読込: {error}" for error in nested_errors)
    contract_events = set(contract.get("events", {}))
    if len(contract_events) != EXPECTED_EVENTS:
        errors.append(f"event_contract.jsonは49 eventを持つ必要があります count={len(contract_events)}")
    for name, events in (("docs/41", docs), ("MeasurementEvents", java), ("event_classification", set(classifications))):
        if not events:
            continue
        missing = sorted(events - contract_events)
        extra = sorted(contract_events - events)
        if missing:
            errors.append(f"event_contract.jsonに{name}のeventが不足しています: {missing}")
        if extra:
            errors.append(f"event_contract.jsonに{name}へないeventがあります: {extra}")


def validate_aggregation_contract(contract: dict, errors: list[str]) -> None:
    reads = analyzer_data_reads()
    declared = set(contract.get("fields", {}))
    declared.update(contract.get("aggregation_compatibility_fields", {}))
    exclusions = set(contract.get("aggregation_static_exclusions", []))
    undeclared = sorted(reads - declared - exclusions)
    if undeclared:
        errors.append(f"analyze_measurement_log.pyがcontract未宣言のdata fieldを読んでいます: {undeclared}")
    missing_consumer: dict[str, list[str]] = {}
    for event, row in sorted(contract.get("events", {}).items()):
        missing = [key for key in row.get("aggregation", []) if key not in reads]
        if missing:
            missing_consumer[event] = missing
    if missing_consumer:
        errors.append("contractのaggregation fieldをanalyze_measurement_log.pyが読んでいません: "
                      + json.dumps(missing_consumer, ensure_ascii=False, sort_keys=True))


def implementation_literal_keys(text: str) -> set[str]:
    keys = set(re.findall(r'\.addProperty\("([^"]+)"', text))
    keys.update(re.findall(r'\.add\("([^"]+)"', text))
    keys.difference_update(ENVELOPE_LITERAL_KEYS)
    return {key for key in keys if not key.startswith(DYNAMIC_LITERAL_PREFIXES)}


def validate_implementation_literals(contract: dict, errors: list[str], sources: tuple[Path, ...] = IMPLEMENTATION_SOURCES) -> None:
    declared = set(contract.get("fields", {})) | set(contract.get("global_optional_data", []))
    undeclared_by_file: dict[str, list[str]] = {}
    for source in sources:
        if not source.exists():
            errors.append(f"measurement implementation sourceがありません: {source}")
            continue
        undeclared = sorted(implementation_literal_keys(source.read_text(encoding="utf-8")) - declared)
        if undeclared:
            try:
                label = str(source.relative_to(REPO_ROOT))
            except ValueError:
                label = str(source)
            undeclared_by_file[label] = undeclared
    if undeclared_by_file:
        errors.append("measurement implementationがcontract未宣言のdata field literalを出力しています: "
                      + json.dumps(undeclared_by_file, ensure_ascii=False, sort_keys=True))


def validate_dynamic_echo_metrics(contract: dict, errors: list[str]) -> None:
    service_text = MEASUREMENT_SERVICE.read_text(encoding="utf-8")
    drop_reasons = sorted(set(re.findall(r'dropEcho\(session,\s*"([^"]+)"\)', service_text)))
    payload_text = ECHO_PAYLOAD.read_text(encoding="utf-8")
    enum_match = re.search(r'enum\s+EchoKind\s*\{(?P<body>.*?);', payload_text, re.DOTALL)
    if enum_match is None:
        errors.append("MeasurementClientEventPayload.EchoKindを読めません")
        return
    kinds = sorted(match.group(1).lower() for match in re.finditer(r'^\s*([A-Z][A-Z0-9_]*)\s*\(', enum_match.group("body"), re.MULTILINE))
    expected = {"echo_accepted_events", "echo_dropped_events", "orphan_echo_dropped_events"}
    expected.update(f"echo_drop_{reason}" for reason in drop_reasons)
    expected.update(f"echo_accepted_{kind}" for kind in kinds)
    missing_registry = sorted(key for key in expected if key not in contract.get("fields", {}))
    if missing_registry:
        errors.append(f"dynamic echo metricsがfield registryへありません: {missing_registry}")
    missing_by_event: dict[str, list[str]] = {}
    for event in ECHO_METRIC_EVENTS:
        event_row = contract.get("events", {}).get(event, {})
        declared = set(event_row.get("optional", {})) | set(event_row.get("required", {}))
        missing = sorted(key for key in expected if key not in declared)
        if missing:
            missing_by_event[event] = missing
    if missing_by_event:
        errors.append("dynamic echo metricsがterminal/perf eventのrequired/optionalへありません: "
                      + json.dumps(missing_by_event, ensure_ascii=False, sort_keys=True))


def validate_dynamic_molder_metrics(contract: dict, errors: list[str]) -> None:
    text = MEASUREMENT_GAMEPLAY.read_text(encoding="utf-8")
    effect_types = {"enemy_strength"}
    scopes = {"combat"}
    numeric_value_keys: set[str] = set()
    for match in re.finditer(r'emitNumericMolderEffect\((?P<args>.*?)\);', text, re.DOTALL):
        literals = re.findall(r'"([^"]+)"', match.group("args"))
        if len(literals) >= 3:
            effect_types.add(literals[0])
            scopes.add(literals[1])
            numeric_value_keys.add(literals[2])
    for match in re.finditer(r'emitBooleanMolderEffect\((?P<args>.*?)\);', text, re.DOTALL):
        literals = re.findall(r'"([^"]+)"', match.group("args"))
        if len(literals) >= 2:
            effect_types.add(literals[0])
            scopes.add(literals[1])

    fields = contract.get("fields", {})
    effect_enum = set(fields.get("effect_type", {}).get("enum", []))
    scope_enum = set(fields.get("scope", {}).get("enum", []))
    missing_effect = sorted(effect_types - effect_enum)
    missing_scope = sorted(scopes - scope_enum)
    if missing_effect:
        errors.append(f"implementationのmolder effect_typeがcontract enumへありません: {missing_effect}")
    if missing_scope:
        errors.append(f"implementationのmolder scopeがcontract enumへありません: {missing_scope}")

    optional = set(contract.get("events", {}).get("molder.effect", {}).get("optional", {}))
    missing_dynamic: list[str] = []
    for value_key in sorted(numeric_value_keys):
        for suffix in ("before", "after"):
            key = f"{value_key}_{suffix}"
            if key not in fields or key not in optional:
                missing_dynamic.append(key)
    if missing_dynamic:
        errors.append(f"dynamic molder numeric fieldがcontractまたはoptionalへありません: {missing_dynamic}")


def validate_fixture(contract: dict, errors: list[str]) -> None:
    if not VALID_FIXTURE.exists():
        errors.append(f"valid fixtureがありません: {VALID_FIXTURE}")
        return
    count, row_errors = measurement_contract.validate_files([VALID_FIXTURE], contract)
    errors.extend(row_errors)
    rows = []
    for line in VALID_FIXTURE.read_text(encoding="utf-8").splitlines():
        if line.strip():
            rows.append(json.loads(line))
    events = [row.get("event") for row in rows]
    if count != EXPECTED_EVENTS or len(set(events)) != EXPECTED_EVENTS:
        errors.append(f"valid fixtureは49 event各行1件である必要があります rows={count} unique={len(set(events))}")
    missing = sorted(set(contract.get("events", {})) - set(events))
    if missing:
        errors.append(f"valid fixtureにeventがありません: {missing}")
    if not POSTHOC_VALID_FIXTURE.exists():
        errors.append(f"posthoc valid fixtureがありません: {POSTHOC_VALID_FIXTURE}")
        return
    posthoc_count, posthoc_errors = measurement_contract.validate_files([POSTHOC_VALID_FIXTURE], contract)
    errors.extend(posthoc_errors)
    posthoc_events = set()
    if posthoc_count == 3:
        for line in POSTHOC_VALID_FIXTURE.read_text(encoding="utf-8").splitlines():
            if line.strip():
                posthoc_events.add(json.loads(line).get("event"))
    if posthoc_count != 3 or posthoc_events != {"player.quit", "survey.point", "observer.intervention"}:
        errors.append(f"posthoc valid fixtureはplayer.quit/survey.point/observer.interventionの3行が必要です rows={posthoc_count} events={sorted(posthoc_events)}")


def check() -> int:
    errors: list[str] = []
    try:
        contract = measurement_contract.load_contract()
    except Exception as exc:
        print(f"event_contract.jsonを読めません: {exc}", file=sys.stderr)
        return 1
    errors.extend(measurement_contract.validate_contract_shape(contract))
    validate_event_catalog_consistency(contract, errors)
    validate_aggregation_contract(contract, errors)
    validate_implementation_literals(contract, errors)
    validate_dynamic_echo_metrics(contract, errors)
    validate_dynamic_molder_metrics(contract, errors)
    validate_fixture(contract, errors)
    if errors:
        print("measurement contract check failed:", file=sys.stderr)
        for error in errors[:200]:
            print(f"- {error}", file=sys.stderr)
        if len(errors) > 200:
            print(f"- ... {len(errors) - 200} more", file=sys.stderr)
        return 1
    print("measurement contract check passed: 49 events, valid fixture, event catalog, implementation field literals, aggregation field reads")
    return 0


def validate_inputs(inputs: list[str]) -> int:
    contract = measurement_contract.load_contract()
    shape_errors = measurement_contract.validate_contract_shape(contract)
    files, input_errors = measurement_contract.input_files(inputs)
    count, row_errors = measurement_contract.validate_files(files, contract)
    errors = shape_errors + input_errors + row_errors
    if errors:
        print(f"measurement contract validation failed: rows={count}", file=sys.stderr)
        for error in errors[:200]:
            print(f"- {error}", file=sys.stderr)
        if len(errors) > 200:
            print(f"- ... {len(errors) - 200} more", file=sys.stderr)
        return 1
    print(f"measurement contract validation passed: rows={count} files={len(files)}")
    return 0


def load_valid_rows() -> dict[str, dict]:
    rows: dict[str, dict] = {}
    for line in VALID_FIXTURE.read_text(encoding="utf-8").splitlines():
        if line.strip():
            row = json.loads(line)
            rows[row["event"]] = row
    return rows


def expect_invalid_file(path: Path, name: str, expected_fragment: str, failures: list[str]) -> None:
    buffer = io.StringIO()
    with contextlib.redirect_stdout(buffer), contextlib.redirect_stderr(buffer):
        code = validate_inputs([str(path)])
    output = buffer.getvalue()
    if code == 0:
        failures.append(f"{name}: invalid fixtureが通ってしまいました")
    elif expected_fragment not in output:
        failures.append(f"{name}: 期待したfail理由がありません: {expected_fragment}")


def selftest() -> int:
    failures: list[str] = []
    buffer = io.StringIO()
    with contextlib.redirect_stdout(buffer), contextlib.redirect_stderr(buffer):
        clean_code = check()
    if clean_code != 0:
        failures.append("clean tree check did not pass\n" + buffer.getvalue())
    valid = load_valid_rows()
    if len(valid) != EXPECTED_EVENTS:
        failures.append(f"valid fixture event count is not 49: {len(valid)}")
        return finish_selftest(failures)

    if not INVALID_MANIFEST.exists():
        failures.append(f"invalid fixture manifestがありません: {INVALID_MANIFEST}")
    else:
        manifest = json.loads(INVALID_MANIFEST.read_text(encoding="utf-8"))
        cases = manifest.get("cases", [])
        if len(cases) != 11:
            failures.append(f"invalid fixtureは11 case必要です count={len(cases)}")
        for case in cases:
            name = case.get("file", "<missing>")
            path = INVALID_MANIFEST.parent / name
            if not path.exists():
                failures.append(f"{name}: invalid fixture fileがありません")
                continue
            expect_invalid_file(path, name, case.get("expected_fragment", ""), failures)

    # valid fixture自身にnullable欠測の実例を持たせ、nullを0や空文字へ潰さない契約を固定する。
    nullable_examples = (
        ("perf.mspt", "fps"),
        ("perf.gen", "ms_per_chunk"),
        ("perf.gen", "new_chunk_count"),
        ("multi.event.sync", "network_rtt_ms"),
    )
    for event, key in nullable_examples:
        if valid[event]["data"].get(key) is not None:
            failures.append(f"valid fixtureにnullable欠測例がありません: {event}.{key}")

    # implementation literal scanも、contractへない新規keyをfailへ写すことをselftestで固定する。
    with tempfile.TemporaryDirectory() as tmp:
        source = Path(tmp) / "SyntheticMeasurement.java"
        source.write_text('class Synthetic { void x() { data.addProperty("contract_test_unknown", 1); } }\n', encoding="utf-8")
        errors: list[str] = []
        validate_implementation_literals(measurement_contract.load_contract(), errors, (source,))
        if not errors or "contract_test_unknown" not in errors[0]:
            failures.append("implementation literal scanがcontract未宣言keyをfailへ写しませんでした")

    contract = measurement_contract.load_contract()
    broken_echo = copy.deepcopy(contract)
    broken_echo.get("fields", {}).pop("echo_accepted_events", None)
    errors = []
    validate_dynamic_echo_metrics(broken_echo, errors)
    if not any("echo_accepted_events" in error for error in errors):
        failures.append("dynamic echo metrics scanがaggregate counter欠落をfailへ写しませんでした")
    broken_molder = copy.deepcopy(contract)
    broken_molder.get("events", {}).get("molder.effect", {}).get("optional", {}).pop("decay_rate_percent_before", None)
    errors = []
    validate_dynamic_molder_metrics(broken_molder, errors)
    if not any("decay_rate_percent_before" in error for error in errors):
        failures.append("dynamic molder metrics scanがvalueKey_before欠落をfailへ写しませんでした")
    return finish_selftest(failures)


def finish_selftest(failures: list[str]) -> int:
    if failures:
        print("measurement contract selftest failed: " + "; ".join(failures), file=sys.stderr)
        return 1
    print("measurement contract selftest passed: valid fixture passes; 11 invalid fixtures fail; implementation/dynamic scan and nullable missingness are verified")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest", "validate"))
    parser.add_argument("inputs", nargs="*", help="validate時のmeasurement jsonlまたはディレクトリ")
    args = parser.parse_args()
    if args.command == "check":
        return check()
    if args.command == "selftest":
        return selftest()
    if not args.inputs:
        print("validateには入力が必要です", file=sys.stderr)
        return 2
    return validate_inputs(args.inputs)


if __name__ == "__main__":
    sys.exit(main())
