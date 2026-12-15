#!/usr/bin/env python3
"""公開build jarの計測release gate検査。

通常buildのjarへ `playtest=true` markerが残らないこと、
三段gateのstatic契約（config・JVM property・build markerのAND）が保たれることを検査する。
実行時のconfig-only/property-only matrixは `scripts/run-vs39-measurement-foundation.sh` が担う。
"""

from __future__ import annotations

import argparse
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
LIBS = REPO_ROOT / "mod/build/libs"
GATE_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementGate.java"
SERVICE_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementService.java"
CLIENT_STATE_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/client/MeasurementClientState.java"
GRADLE = REPO_ROOT / "mod/build.gradle"
VS39 = REPO_ROOT / "scripts/run-vs39-measurement-foundation.sh"
MARKER = "META-INF/understory-measurement-build.properties"


def jar_paths() -> list[Path]:
    if not LIBS.exists():
        return []
    return sorted(path for path in LIBS.glob("*.jar") if not path.name.endswith("-sources.jar"))


def read_marker_from_jar(path: Path) -> str | None:
    try:
        with zipfile.ZipFile(path) as jar:
            try:
                return jar.read(MARKER).decode("utf-8")
            except KeyError:
                return None
    except zipfile.BadZipFile:
        return None


def validate_static_contract(errors: list[str]) -> None:
    try:
        gate = GATE_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"MeasurementGate.javaを読めません: {exc}")
        return
    if "config.enabled() && propertyEnabled && playtestBuild" not in gate:
        errors.append("MeasurementGateがconfig/property/build markerのANDになっていません")
    if "if (property && playtest)" not in gate:
        errors.append("MeasurementGateがproperty+playtestの両方がある時だけconfigを読んでいません")
    if 'System.getProperty("understory.measurement.playtest", "false")' not in gate:
        errors.append("MeasurementGateのJVM property defaultがfalseではありません")

    try:
        gradle = GRADLE.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"mod/build.gradleを読めません: {exc}")
        return
    for needle in (
        "inputs.property('understoryPlaytest', playtest)",
        'file.text = "playtest=${playtest}\\n"',
        "project.findProperty('understoryPlaytest').toString().toBoolean()",
    ):
        if needle not in gradle:
            errors.append(f"mod/build.gradleのmeasurement marker契約が不足しています: {needle}")

    try:
        vs39 = VS39.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"run-vs39-measurement-foundation.shを読めません: {exc}")
        return
    for case in ("config_only", "property_only", "no_playtest_marker"):
        if case not in vs39:
            errors.append(f"VS-39 matrixに三段gate否定caseがありません: {case}")

    try:
        service = SERVICE_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"MeasurementService.javaを読めません: {exc}")
        service = ""
    for needle in (
        "private final long monotonicOriginNanos = System.nanoTime()",
        "sync_error_bound_ms",
        "estimated_one_way_ms",
        'data.addProperty("recv_ts_source", "server_clock_estimate")',
        "NetworkRegistry.hasChannel(player.connection, MeasurementSyncMarkerPayload.TYPE.id())",
    ):
        if needle not in service:
            errors.append(f"MeasurementServiceのD93/D95契約が不足しています: {needle}")

    try:
        client_state = CLIENT_STATE_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"MeasurementClientState.javaを読めません: {exc}")
        client_state = ""
    if "NetworkRegistry.hasChannel(minecraft.getConnection(), MeasurementClientEventPayload.TYPE.id())" not in client_state:
        errors.append("MeasurementClientStateがclient echo送信前にhasChannelを確認していません")
    if "NetworkRegistry.hasChannel(minecraft.getConnection(), MeasurementClientHelloPayload.TYPE.id())" not in client_state:
        errors.append("MeasurementClientStateがhello送信前にhasChannelを確認していません")


def validate_jars(errors: list[str]) -> list[Path]:
    jars = jar_paths()
    if not jars:
        errors.append(f"検査対象jarがありません: {LIBS}。先に scripts/gradle-run.sh build を実行してください")
        return jars
    for jar in jars:
        marker = read_marker_from_jar(jar)
        if marker is None:
            errors.append(f"{jar}: {MARKER} が見つかりません")
            continue
        lines = {line.strip() for line in marker.splitlines() if line.strip()}
        if lines != {"playtest=false"}:
            errors.append(f"{jar}: 公開build markerは playtest=false 1行だけである必要があります: {sorted(lines)}")
        if "playtest=true" in lines:
            errors.append(f"{jar}: 公開buildへ playtest=true markerが残っています")
    return jars


def check() -> int:
    errors: list[str] = []
    jars = validate_jars(errors)
    validate_static_contract(errors)
    if errors:
        for error in errors:
            print(f"FAIL {error}", file=sys.stderr)
        print(f"measurement release gate check failed errors={len(errors)}", file=sys.stderr)
        return 1
    print(
        "measurement release gate check passed: "
        f"public jar marker is playtest=false ({len(jars)} jar); "
        "runtime config/property-only matrix is covered by VS-39"
    )
    return 0


def fixture_jar(path: Path, marker: str | None) -> None:
    with zipfile.ZipFile(path, "w") as jar:
        jar.writestr("dummy.txt", "x")
        if marker is not None:
            jar.writestr(MARKER, marker)


def selftest() -> int:
    with tempfile.TemporaryDirectory(prefix="understory-release-gate-") as temp:
        root = Path(temp)
        good = root / "good.jar"
        bad = root / "bad.jar"
        missing = root / "missing.jar"
        extra = root / "extra.jar"
        fixture_jar(good, "playtest=false\n")
        fixture_jar(bad, "playtest=true\n")
        fixture_jar(extra, "playtest=false\nunexpected=true\n")
        fixture_jar(missing, None)
        if read_marker_from_jar(good) != "playtest=false\n":
            print("selftest failed: good marker was not read", file=sys.stderr)
            return 1
        if read_marker_from_jar(bad) is None or "playtest=true" not in read_marker_from_jar(bad):
            print("selftest failed: bad marker was not read", file=sys.stderr)
            return 1
        if read_marker_from_jar(missing) is not None:
            print("selftest failed: missing marker was not detected as missing", file=sys.stderr)
            return 1

        script = REPO_ROOT / "scripts/check_measurement_release_gate.py"
        copied = root / "repo"
        shutil.copytree(REPO_ROOT, copied, ignore=shutil.ignore_patterns(
            ".git", "run", "run-*", ".gradle", "build", "node_modules", "__pycache__"))
        libs = copied / "mod/build/libs"
        libs.mkdir(parents=True)
        shutil.copy2(REPO_ROOT / "scripts/run-vs39-measurement-foundation.sh", copied / "scripts/run-vs39-measurement-foundation.sh")
        shutil.copy2(good, libs / "understory-test.jar")
        result = subprocess.run(
            [sys.executable, str(copied / "scripts/check_measurement_release_gate.py"), "check"],
            cwd=copied, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
        if result.returncode != 0:
            print("selftest failed: clean false-marker jar did not pass\n" + result.stdout, file=sys.stderr)
            return 1
        shutil.copy2(bad, libs / "understory-test.jar")
        bad_result = subprocess.run(
            [sys.executable, str(copied / "scripts/check_measurement_release_gate.py"), "check"],
            cwd=copied, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
        if bad_result.returncode == 0 or "playtest=true" not in bad_result.stdout:
            print("selftest failed: true marker jar was not rejected", file=sys.stderr)
            return 1
        shutil.copy2(extra, libs / "understory-test.jar")
        extra_result = subprocess.run(
            [sys.executable, str(copied / "scripts/check_measurement_release_gate.py"), "check"],
            cwd=copied, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
        if extra_result.returncode == 0 or "1行だけ" not in extra_result.stdout:
            print("selftest failed: marker with extra lines was not rejected", file=sys.stderr)
            return 1
        shutil.copy2(missing, libs / "understory-test.jar")
        missing_result = subprocess.run(
            [sys.executable, str(copied / "scripts/check_measurement_release_gate.py"), "check"],
            cwd=copied, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
        if missing_result.returncode == 0 or "見つかりません" not in missing_result.stdout:
            print("selftest failed: missing marker jar was not rejected", file=sys.stderr)
            return 1
    print("measurement release gate selftest passed: false marker passes; true, extra-line, and missing markers fail")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    return check() if args.command == "check" else selftest()


if __name__ == "__main__":
    raise SystemExit(main())
