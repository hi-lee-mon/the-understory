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
RUNTIME_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/MeasurementRuntime.java"
LEGACY_BUILD_INFO_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/measurement/MeasurementBuildInfo.java"
THE_UNDERSTORY_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/TheUnderstory.java"
NETWORK_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/network/UnderstoryNetwork.java"
UNDERSTORY_CLIENT_JAVA = REPO_ROOT / "mod/src/main/java/com/understory/client/UnderstoryClient.java"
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


def mask_guarded_if_blocks(source: str, guard: str) -> tuple[str, int]:
    chars = list(source)
    count = 0
    search_from = 0
    while True:
        start = source.find(guard, search_from)
        if start < 0:
            break
        brace = source.find("{", start + len(guard))
        if brace < 0:
            break
        depth = 0
        end = None
        for index in range(brace, len(source)):
            char = source[index]
            if char == "{":
                depth += 1
            elif char == "}":
                depth -= 1
                if depth == 0:
                    end = index + 1
                    break
        if end is None:
            break
        for index in range(start, end):
            if chars[index] != "\n":
                chars[index] = " "
        count += 1
        search_from = end
    return "".join(chars), count


def mask_method(source: str, signature: str) -> tuple[str, bool]:
    start = source.find(signature)
    if start < 0:
        return source, False
    brace = source.find("{", start + len(signature))
    if brace < 0:
        return source, False
    chars = list(source)
    depth = 0
    end = None
    for index in range(brace, len(source)):
        char = source[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                end = index + 1
                break
    if end is None:
        return source, False
    for index in range(start, end):
        if chars[index] != "\n":
            chars[index] = " "
    return "".join(chars), True


def validate_registration_guards(errors: list[str]) -> None:
    try:
        runtime = RUNTIME_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"MeasurementRuntime.javaを読めません: {exc}")
        runtime = ""
    for needle in (
        "public static boolean measurementClassesPresent()",
        "public static boolean measurementCollectionAvailable()",
        "return get().playtestBuild() && measurementClassesPresent();",
        "com/understory/measurement/MeasurementService.class",
    ):
        if needle not in runtime:
            errors.append(f"MeasurementRuntimeの公開build境界契約が不足しています: {needle}")
    if LEGACY_BUILD_INFO_JAVA.exists():
        errors.append("MeasurementBuildInfoが残っています。measurement build判定はMeasurementRuntimeへ集約してください")

    try:
        main = THE_UNDERSTORY_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"TheUnderstory.javaを読めません: {exc}")
        main = ""
    if "boolean measurementListenersActive = MeasurementRuntime.measurementCollectionAvailable();" not in main:
        errors.append("TheUnderstoryのmeasurement listener登録guardがありません")
    masked_main, main_guard_count = mask_guarded_if_blocks(main, "if (measurementListenersActive)")
    if main_guard_count != 3:
        errors.append(f"TheUnderstoryのmeasurement listener guard数が不正です: {main_guard_count}")
    if "com.understory.measurement." in masked_main or "com.understory.client.MeasurementClientState" in masked_main:
        errors.append("TheUnderstoryにguard外のmeasurement listener登録があります")
    registration_order = (
        "MeasurementCommands::register",
        "MeasurementService::onServerStarted",
        "MeasurementService::onServerTick",
        "MeasurementService::onChunkLoad",
        "MeasurementService::onPlayerLoggedIn",
        "MeasurementService::onPlayerLoggedOut",
        "MeasurementService::onServerStopping",
        "MeasurementService::onServerStopped",
        "MeasurementGameplayService::onPlayerTick",
        "MeasurementGameplayService::onPlayerRespawn",
        "MeasurementGameplayService::onInvitationTrigger",
        "MeasurementGameplayService::onPlayerLoggedOut",
        "MeasurementGameplayService::onServerStopped",
        "MeasurementGameplayService::onPlayLevelSoundAtEntity",
        "MeasurementGameplayService::onPlayLevelSoundAtPosition",
        "MeasurementClientState::onClientTick",
        "MeasurementContent::onAddReloadListener",
    )
    positions: list[int] = []
    for needle in registration_order:
        position = main.find(needle)
        if position < 0:
            errors.append(f"measurement listener登録がありません: {needle}")
        positions.append(position)
    present_positions = [position for position in positions if position >= 0]
    if len(present_positions) == len(registration_order) and present_positions != sorted(present_positions):
        errors.append("measurement listener登録順がcanonicalとずれています")

    try:
        network = NETWORK_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"UnderstoryNetwork.javaを読めません: {exc}")
        network = ""
    network_guard = "if (com.understory.MeasurementRuntime.measurementCollectionAvailable())"
    if network_guard + " {" not in network or "registerMeasurementPayloads(registrar);" not in network:
        errors.append("measurement payload登録guardがありません")
    masked_network_calls, network_guard_count = mask_guarded_if_blocks(network, network_guard)
    if network_guard_count != 1:
        errors.append(f"measurement payload登録guard数が不正です: {network_guard_count}")
    if "registerMeasurementPayloads(registrar);" in masked_network_calls:
        errors.append("measurement payload登録呼び出しがguard外にあります")
    if "CloseBookPayload.TYPE" in network and network_guard in network:
        if network.index("CloseBookPayload.TYPE") > network.index(network_guard):
            errors.append("measurement payload guardがbaseline payload登録を巻き込んでいます")
    masked_network, measurement_method_found = mask_method(network, "private static void registerMeasurementPayloads")
    if not measurement_method_found:
        errors.append("registerMeasurementPayloadsメソッドがありません")
    for needle in (
        "MeasurementControlPayload",
        "MeasurementSyncMarkerPayload",
        "MeasurementClientHelloPayload",
        "MeasurementClientEventPayload",
        "MeasurementClientState",
        "MeasurementService",
    ):
        if needle in masked_network:
            errors.append(f"measurement payload/handler登録がguard外へ漏れています: {needle}")
    if "registrar.versioned(VERSION).optional()" not in network:
        errors.append("measurement payloadがoptional登録ではありません")

    try:
        client = UNDERSTORY_CLIENT_JAVA.read_text(encoding="utf-8")
    except Exception as exc:
        errors.append(f"UnderstoryClient.javaを読めません: {exc}")
        client = ""
    masked_client, client_guard_count = mask_guarded_if_blocks(
        client,
        "if (com.understory.MeasurementRuntime.measurementCollectionAvailable())",
    )
    if client_guard_count != 2:
        errors.append(f"UnderstoryClientのmeasurement client guard数が不正です: {client_guard_count}")
    if "MeasurementClientState" in masked_client:
        errors.append("UnderstoryClientにguard外のmeasurement client登録があります")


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

    validate_registration_guards(errors)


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

        watched = (
            Path("mod/src/main/java/com/understory/TheUnderstory.java"),
            Path("mod/src/main/java/com/understory/network/UnderstoryNetwork.java"),
            Path("mod/src/main/java/com/understory/client/UnderstoryClient.java"),
        )
        originals = {rel: (copied / rel).read_text(encoding="utf-8") for rel in watched}

        def run_copied_check() -> subprocess.CompletedProcess[str]:
            return subprocess.run(
                [sys.executable, str(copied / "scripts/check_measurement_release_gate.py"), "check"],
                cwd=copied, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)

        def restore_sources() -> None:
            for rel, text in originals.items():
                (copied / rel).write_text(text, encoding="utf-8")

        def expect_guard_failure(name: str, expected: str) -> bool:
            mutation_result = run_copied_check()
            if mutation_result.returncode == 0 or expected not in mutation_result.stdout:
                print(f"selftest failed: {name} was not rejected for {expected}\n" + mutation_result.stdout, file=sys.stderr)
                return False
            return True

        main_rel = Path("mod/src/main/java/com/understory/TheUnderstory.java")
        broken = originals[main_rel].replace(
            "        if (measurementListenersActive) {\n            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementCommands::register);",
            "            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementCommands::register);",
            1,
        )
        (copied / main_rel).write_text(broken, encoding="utf-8")
        if not expect_guard_failure("unguarded main measurement listener", "guard外のmeasurement listener"):
            return 1
        restore_sources()

        broken = originals[main_rel].replace("MeasurementCommands::register", "__ORDER_TMP__")
        broken = broken.replace("MeasurementService::onServerStarted", "MeasurementCommands::register")
        broken = broken.replace("__ORDER_TMP__", "MeasurementService::onServerStarted")
        (copied / main_rel).write_text(broken, encoding="utf-8")
        if not expect_guard_failure("measurement listener order mutation", "登録順"):
            return 1
        restore_sources()

        network_rel = Path("mod/src/main/java/com/understory/network/UnderstoryNetwork.java")
        network_guard = "if (com.understory.MeasurementRuntime.measurementCollectionAvailable()) {"
        broken = originals[network_rel].replace(network_guard, "", 1)
        (copied / network_rel).write_text(broken, encoding="utf-8")
        if not expect_guard_failure("unguarded measurement payload", "measurement payload登録guard"):
            return 1
        restore_sources()

        broken = originals[network_rel].replace(
            "            registerMeasurementPayloads(registrar);\n        }",
            "        }\n        registerMeasurementPayloads(registrar);",
            1,
        )
        (copied / network_rel).write_text(broken, encoding="utf-8")
        if not expect_guard_failure("measurement payload call outside guard", "guard外"):
            return 1
        restore_sources()

        guard_line = "        " + network_guard + "\n"
        broken = originals[network_rel].replace(guard_line, "", 1)
        insert_at = broken.index("        registrar.playToClient(\n                InvitationVisibilityPayload.TYPE")
        broken = broken[:insert_at] + guard_line + broken[insert_at:]
        (copied / network_rel).write_text(broken, encoding="utf-8")
        if not expect_guard_failure("baseline payload swallowed by measurement guard", "baseline payload"):
            return 1
        restore_sources()

        client_rel = Path("mod/src/main/java/com/understory/client/UnderstoryClient.java")
        broken = originals[client_rel].replace(
            "        if (com.understory.MeasurementRuntime.measurementCollectionAvailable()) {\n            NeoForge.EVENT_BUS.addListener(MeasurementClientState::onScreenClosing);",
            "            NeoForge.EVENT_BUS.addListener(MeasurementClientState::onScreenClosing);",
            1,
        )
        (copied / client_rel).write_text(broken, encoding="utf-8")
        if not expect_guard_failure("unguarded measurement client listener", "measurement client"):
            return 1
        restore_sources()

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
    print("measurement release gate selftest passed: false marker passes; true/extra-line/missing markers and unguarded/order/baseline/client registration fixtures fail")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "selftest"))
    args = parser.parse_args()
    return check() if args.command == "check" else selftest()


if __name__ == "__main__":
    raise SystemExit(main())
