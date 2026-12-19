#!/usr/bin/env python3
"""公開jarの命名・metadata・権利表記を検査する。

fast gateではrepo上の静的な設定を見る。standard gateではbuild済みjarを開き、
実際の配布物へLICENSE・権利台帳・第三者表記が入り、検証harnessと検証専用
contentが入っていないことを確認する。measurementクラスの配布分離は別工程であり、
このscriptでは判断しない。
"""

from __future__ import annotations

import io
import re
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE_PROPERTIES = Path("mod/gradle.properties")
BUILD_GRADLE = Path("mod/build.gradle")
MODS_TEMPLATE = Path("mod/src/main/templates/META-INF/neoforge.mods.toml")
LIBS_DIR = Path("mod/build/libs")
VERSION_RE = re.compile(r"^\d+\.\d+\.\d+$")
ARCHIVES_NAME_SNIPPET = 'archivesName = "${mod_id}-${minecraft_version}"'
REQUIRED_ROOT_ENTRIES = ("LICENSE", "LICENSES-AUDIO.md", "THIRD_PARTY_NOTICES.md")
GECKOLIB_JAR_RE = re.compile(r"^META-INF/jarjar/geckolib-neoforge-1\.21\.1-.+\.jar$")
VERIFICATION_EXCLUDED_PATHS = (
    "com/understory/verify/",
    "data/understory/understory_content/placements_test/",
    "data/understory/understory_content/chapters_test/",
    "data/understory/understory_content/lore_pages_test/",
)
VERIFICATION_EXCLUDE_SNIPPETS = tuple(f"exclude '{path}**'" for path in VERIFICATION_EXCLUDED_PATHS)
FIXTURE_LICENSE = "MIT License\nCopyright (c) 2026 hi-lee-mon\nTHIRD_PARTY_NOTICES.md\nLICENSES-AUDIO.md\n"


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def parse_gradle_properties(root: Path) -> dict[str, str]:
    path = root / GRADLE_PROPERTIES
    values: dict[str, str] = {}
    if not path.is_file():
        return values
    for raw_line in read_text(path).splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values


def static_check(root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    props = parse_gradle_properties(root)
    mod_version = props.get("mod_version", "")
    mod_license = props.get("mod_license", "")
    if not VERSION_RE.fullmatch(mod_version):
        violations.append(f"mod_versionはx.y.z形式である必要があります: {mod_version}")
    if "spike" in mod_version.lower():
        violations.append("mod_versionにspikeが残っています")
    if mod_license != "MIT":
        violations.append(f"mod_licenseはMITである必要があります: {mod_license}")
    geckolib_version = props.get("geckolib_version", "")
    if not geckolib_version:
        violations.append("geckolib_versionがgradle.propertiesへありません")

    build_gradle_path = root / BUILD_GRADLE
    if not build_gradle_path.is_file():
        violations.append(f"{BUILD_GRADLE}がありません")
    else:
        build_gradle = read_text(build_gradle_path)
        if ARCHIVES_NAME_SNIPPET not in build_gradle:
            violations.append("jar名がunderstory-{mc_version}-{mod_version}形式へなっていません")
        for snippet in VERIFICATION_EXCLUDE_SNIPPETS:
            if snippet not in build_gradle:
                violations.append(f"公開jarの検証harness除外設定がありません: {snippet}")

    mods_template_path = root / MODS_TEMPLATE
    if not mods_template_path.is_file():
        violations.append(f"{MODS_TEMPLATE}がありません")
    else:
        template = read_text(mods_template_path)
        if "spike" in template.lower() or "技術検証スパイク" in template:
            violations.append("mods.toml templateにspike説明が残っています")
        if "棄てられたものの国" not in template:
            violations.append("mods.toml templateのdescriptionが現在のThe Understoryを表していません")

    license_path = root / "LICENSE"
    if not license_path.is_file():
        violations.append("LICENSEがありません")
    else:
        license_text = read_text(license_path)
        if "MIT License" not in license_text or "hi-lee-mon" not in license_text:
            violations.append("LICENSEがMIT本体と著作権表示を含んでいません")
        if "THIRD_PARTY_NOTICES.md" not in license_text or "LICENSES-AUDIO.md" not in license_text:
            violations.append("LICENSEから権利台帳への参照がありません")

    audio_path = root / "LICENSES-AUDIO.md"
    if not audio_path.is_file() or not read_text(audio_path).strip():
        violations.append("LICENSES-AUDIO.mdがないか空です")

    notices_path = root / "THIRD_PARTY_NOTICES.md"
    if not notices_path.is_file():
        violations.append("THIRD_PARTY_NOTICES.mdがありません")
    else:
        notices = read_text(notices_path)
        for required in ("Rounded M+", "SIL Open Font License", "GeckoLib", "MIT License"):
            if required not in notices:
                violations.append(f"THIRD_PARTY_NOTICES.mdに必要表記がありません: {required}")
        if geckolib_version and f"geckolib-neoforge-1.21.1-{geckolib_version}.jar" not in notices:
            violations.append("THIRD_PARTY_NOTICES.mdのGeckoLib版がgradle.propertiesと一致しません")
    return violations


def zip_text(archive: zipfile.ZipFile, name: str) -> str:
    return archive.read(name).decode("utf-8", errors="replace")


def inspect_built_jar(
    jar_path: Path,
    mod_version: str,
    minecraft_version: str,
    geckolib_version: str = "",
    source_root: Path | None = None,
) -> list[str]:
    violations: list[str] = []
    expected_name = f"understory-{minecraft_version}-{mod_version}.jar"
    if jar_path.name != expected_name:
        violations.append(f"jar名が正典形ではありません: {jar_path.name} != {expected_name}")

    try:
        with zipfile.ZipFile(jar_path) as archive:
            entries = set(archive.namelist())
            for required in REQUIRED_ROOT_ENTRIES:
                if required not in entries:
                    violations.append(f"jarへ{required}が同梱されていません")
            if "LICENSE" in entries:
                license_text = zip_text(archive, "LICENSE")
                if "MIT License" not in license_text or "hi-lee-mon" not in license_text:
                    violations.append("jar内LICENSEの内容が不正です")
                if "THIRD_PARTY_NOTICES.md" not in license_text or "LICENSES-AUDIO.md" not in license_text:
                    violations.append("jar内LICENSEから権利台帳への参照がありません")
            if "THIRD_PARTY_NOTICES.md" in entries:
                notices = zip_text(archive, "THIRD_PARTY_NOTICES.md")
                if "Rounded M+" not in notices or "GeckoLib" not in notices:
                    violations.append("jar内THIRD_PARTY_NOTICES.mdの第三者表記が不足しています")
            if "LICENSES-AUDIO.md" in entries and not zip_text(archive, "LICENSES-AUDIO.md").strip():
                violations.append("jar内LICENSES-AUDIO.mdが空です")
            if source_root is not None:
                for required in REQUIRED_ROOT_ENTRIES:
                    source = source_root / required
                    if required in entries and source.is_file() and archive.read(required) != source.read_bytes():
                        violations.append(f"jar内{required}がrepoの正本と一致しません")

            mods_entry = "META-INF/neoforge.mods.toml"
            if mods_entry not in entries:
                violations.append("jarにneoforge.mods.tomlがありません")
            else:
                mods_toml = zip_text(archive, mods_entry)
                if f'version="{mod_version}"' not in mods_toml:
                    violations.append("neoforge.mods.tomlのversionがmod_versionと一致しません")
                if 'license="MIT"' not in mods_toml:
                    violations.append("neoforge.mods.tomlのlicenseがMITではありません")
                if "spike" in mods_toml.lower() or "技術検証スパイク" in mods_toml:
                    violations.append("neoforge.mods.tomlにspike説明が残っています")
                if "棄てられたものの国" not in mods_toml:
                    violations.append("neoforge.mods.tomlのdescriptionが現在のThe Understoryを表していません")

            build_entry = "META-INF/understory-build.properties"
            if build_entry not in entries:
                violations.append("jarにunderstory-build.propertiesがありません")
            elif f"mod_version={mod_version}" not in zip_text(archive, build_entry):
                violations.append("understory-build.propertiesのmod_versionが一致しません")

            ofl_entry = "assets/understory/font/ofl.txt"
            if ofl_entry not in entries:
                violations.append("jarへRounded M+のOFL本文が同梱されていません")
            else:
                ofl = zip_text(archive, ofl_entry)
                if "Copyright 2016 The Rounded M+ Project Authors" not in ofl or "SIL OPEN FONT LICENSE" not in ofl:
                    violations.append("font OFL本文の内容が不正です")

            for forbidden in VERIFICATION_EXCLUDED_PATHS:
                matched = sorted(name for name in entries if name.startswith(forbidden))
                if matched:
                    violations.append(f"jarへ検証harness/test resourceが残っています: {forbidden} ({len(matched)}件)")

            geckolib_entries = sorted(name for name in entries if GECKOLIB_JAR_RE.fullmatch(name))
            if len(geckolib_entries) != 1:
                violations.append(f"jarJar同梱GeckoLib jarが1件ではありません: {geckolib_entries}")
            else:
                if geckolib_version:
                    expected_geckolib = f"META-INF/jarjar/geckolib-neoforge-1.21.1-{geckolib_version}.jar"
                    if geckolib_entries[0] != expected_geckolib:
                        violations.append(f"jarJar同梱GeckoLib版がgradle.propertiesと一致しません: {geckolib_entries[0]}")
                nested_bytes = archive.read(geckolib_entries[0])
                try:
                    with zipfile.ZipFile(io.BytesIO(nested_bytes)) as nested:
                        if "GECKOLIB_LICENSE" not in nested.namelist():
                            violations.append("GeckoLib jar内にGECKOLIB_LICENSEがありません")
                        elif "MIT License" not in nested.read("GECKOLIB_LICENSE").decode("utf-8", errors="replace"):
                            violations.append("GECKOLIB_LICENSEがMIT Licenseを含んでいません")
                except zipfile.BadZipFile:
                    violations.append("GeckoLib jarを開けません")
    except zipfile.BadZipFile:
        violations.append(f"build jarを開けません: {jar_path}")
    return violations


def verify_built_jar(root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    props = parse_gradle_properties(root)
    mod_version = props.get("mod_version", "")
    minecraft_version = props.get("minecraft_version", "")
    geckolib_version = props.get("geckolib_version", "")
    libs = root / LIBS_DIR
    if not libs.is_dir():
        return [f"build済みjar directoryがありません: {LIBS_DIR}"]
    jars = sorted(path for path in libs.glob("understory*.jar") if path.is_file())
    if len(jars) != 1:
        violations.append(f"build済みunderstory jarが1件ではありません: {[path.name for path in jars]}")
    expected = libs / f"understory-{minecraft_version}-{mod_version}.jar"
    if not expected.is_file():
        violations.append(f"期待するbuild jarがありません: {expected.name}")
    else:
        violations.extend(inspect_built_jar(expected, mod_version, minecraft_version, geckolib_version, root))
    return violations


def geckolib_fixture_bytes(include_license: bool = True) -> bytes:
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as nested:
        if include_license:
            nested.writestr("GECKOLIB_LICENSE", "MIT License\nCopyright (c) 2026 GeckoLib\n")
    return buffer.getvalue()


def write_fixture_jar(
    path: Path,
    mod_version: str = "0.2.0",
    *,
    remove: set[str] | None = None,
    spike: bool = False,
    gecko_license: bool = True,
    include_verification_class: bool = False,
    test_resource_path: str | None = None,
) -> None:
    remove = remove or set()
    description = "Phase 1 技術検証スパイク。" if spike else "棄てられたものの国を舞台にする次元MOD。"
    entries = {
        "META-INF/neoforge.mods.toml": f'version="{mod_version}"\nlicense="MIT"\ndescription="{description}"\n',
        "META-INF/understory-build.properties": f"mod_version={mod_version}\ncommit_sha=fixture\n",
        "LICENSE": FIXTURE_LICENSE,
        "LICENSES-AUDIO.md": "# audio ledger\n",
        "THIRD_PARTY_NOTICES.md": "Rounded M+\nSIL Open Font License\nGeckoLib\nMIT License\nMETA-INF/jarjar/geckolib-neoforge-1.21.1-4.9.6.jar\n",
        "assets/understory/font/ofl.txt": "Copyright 2016 The Rounded M+ Project Authors.\nSIL OPEN FONT LICENSE Version 1.1\n",
    }
    for name in remove:
        entries.pop(name, None)
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as archive:
        for name, text in entries.items():
            archive.writestr(name, text)
        archive.writestr("META-INF/jarjar/geckolib-neoforge-1.21.1-4.9.6.jar", geckolib_fixture_bytes(gecko_license))
        if include_verification_class:
            archive.writestr("com/understory/verify/VerificationChecker.class", b"fixture")
        if test_resource_path is not None:
            archive.writestr(test_resource_path, "{}\n")


def write_static_fixture(root: Path, *, omit_license: bool = False) -> None:
    (root / "mod/src/main/templates/META-INF").mkdir(parents=True, exist_ok=True)
    (root / "mod").mkdir(exist_ok=True)
    (root / GRADLE_PROPERTIES).write_text("mod_version=0.2.0\nmod_license=MIT\ngeckolib_version=4.9.6\n", encoding="utf-8")
    (root / BUILD_GRADLE).write_text(
        ARCHIVES_NAME_SNIPPET + "\n" + "\n".join(VERIFICATION_EXCLUDE_SNIPPETS) + "\n",
        encoding="utf-8",
    )
    (root / MODS_TEMPLATE).write_text("description='''\n棄てられたものの国を舞台にする次元MOD。\n'''\n", encoding="utf-8")
    if not omit_license:
        (root / "LICENSE").write_text(FIXTURE_LICENSE, encoding="utf-8")
    (root / "LICENSES-AUDIO.md").write_text("# audio ledger\n", encoding="utf-8")
    (root / "THIRD_PARTY_NOTICES.md").write_text("Rounded M+\nSIL Open Font License\nGeckoLib\nMIT License\nMETA-INF/jarjar/geckolib-neoforge-1.21.1-4.9.6.jar\n", encoding="utf-8")


def expect_failed(name: str, violations: list[str], failures: list[str], expected: str = "") -> None:
    if not violations:
        failures.append(f"{name}がfailしませんでした")
    elif expected and not any(expected in violation for violation in violations):
        failures.append(f"{name}が期待理由でfailしませんでした: {violations}")


def selftest() -> int:
    failures: list[str] = []
    expected_verification_paths = (
        "com/understory/verify/",
        "data/understory/understory_content/placements_test/",
        "data/understory/understory_content/chapters_test/",
        "data/understory/understory_content/lore_pages_test/",
    )
    if VERIFICATION_EXCLUDED_PATHS != expected_verification_paths:
        failures.append(f"検証harness除外path正本がcanonicalとずれています: {VERIFICATION_EXCLUDED_PATHS}")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_static_fixture(root)
        if static_check(root):
            failures.append("valid static fixtureがpassしませんでした")
        (root / "LICENSE").write_text("MIT License\nCopyright (c) 2026 hi-lee-mon\n", encoding="utf-8")
        expect_failed("LICENSE台帳参照なしstatic fixture", static_check(root), failures, "LICENSEから権利台帳への参照")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_static_fixture(root, omit_license=True)
        expect_failed("LICENSEなしstatic fixture", static_check(root), failures, "LICENSEがありません")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_static_fixture(root)
        (root / GRADLE_PROPERTIES).write_text("mod_version=0.1.0-spike\nmod_license=MIT\ngeckolib_version=4.9.6\n", encoding="utf-8")
        expect_failed("spike版static fixture", static_check(root), failures, "mod_versionにspike")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_static_fixture(root)
        (root / BUILD_GRADLE).write_text("archivesName = mod_id\n", encoding="utf-8")
        expect_failed("旧jar命名static fixture", static_check(root), failures, "understory-{mc_version}-{mod_version}")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        write_static_fixture(root)
        (root / BUILD_GRADLE).write_text(ARCHIVES_NAME_SNIPPET + "\n", encoding="utf-8")
        expect_failed("検証harness除外設定なしstatic fixture", static_check(root), failures, "検証harness除外設定")

    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        libs = root / LIBS_DIR
        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar")
        (root / "mod").mkdir(parents=True, exist_ok=True)
        write_static_fixture(root)
        (root / GRADLE_PROPERTIES).write_text("mod_version=0.2.0\nmod_license=MIT\nminecraft_version=1.21.1\ngeckolib_version=4.9.6\n", encoding="utf-8")
        if verify_built_jar(root):
            failures.append("valid built jar fixtureがpassしませんでした")

        write_fixture_jar(libs / "understory-0.2.0.jar")
        expect_failed("jar名不正fixture", inspect_built_jar(libs / "understory-0.2.0.jar", "0.2.0", "1.21.1", "4.9.6"), failures, "jar名が正典形")
        (libs / "understory-0.2.0.jar").unlink()

        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar", remove={"LICENSE"})
        expect_failed("jar内LICENSEなしfixture", verify_built_jar(root), failures, "jarへLICENSE")

        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar", spike=True)
        expect_failed("spike説明fixture", verify_built_jar(root), failures, "spike説明")

        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar", gecko_license=False)
        expect_failed("GeckoLib licenseなしfixture", verify_built_jar(root), failures, "GECKOLIB_LICENSE")

        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar", include_verification_class=True)
        expect_failed("検証class混入fixture", verify_built_jar(root), failures, "com/understory/verify/")

        for forbidden_resource in VERIFICATION_EXCLUDED_PATHS[1:]:
            write_fixture_jar(
                libs / "understory-1.21.1-0.2.0.jar",
                test_resource_path=forbidden_resource + "fixture.json",
            )
            expect_failed(f"test resource混入fixture {forbidden_resource}", verify_built_jar(root), failures, forbidden_resource)

        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar")
        (root / GRADLE_PROPERTIES).write_text("mod_version=0.2.0\nmod_license=MIT\nminecraft_version=1.21.1\ngeckolib_version=9.9.9\n", encoding="utf-8")
        expect_failed("GeckoLib版ずれfixture", verify_built_jar(root), failures, "jarJar同梱GeckoLib版")

        (root / GRADLE_PROPERTIES).write_text("mod_version=0.2.0\nmod_license=MIT\nminecraft_version=1.21.1\ngeckolib_version=4.9.6\n", encoding="utf-8")
        (root / "LICENSE").write_text("MIT License\nCopyright (c) 2026 someone-else\n", encoding="utf-8")
        expect_failed("repo正本とのbyteずれfixture", verify_built_jar(root), failures, "repoの正本と一致")

        write_static_fixture(root)
        (root / GRADLE_PROPERTIES).write_text("mod_version=0.2.0\nmod_license=MIT\nminecraft_version=1.21.1\ngeckolib_version=4.9.6\n", encoding="utf-8")
        write_fixture_jar(libs / "understory-1.21.1-0.2.0.jar")
        write_fixture_jar(libs / "understory-extra.jar")
        expect_failed("複数jar fixture", verify_built_jar(root), failures, "1件ではありません")

    if failures:
        for failure in failures:
            print(f"release package selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("release package selftest PASS: valid fixture passes; static/jar naming/license/license-reference/spike/GeckoLib/version/byte-diff/multi-jar/verification-payload fixtures fail")
    return 0


def print_result(command: str, violations: list[str]) -> int:
    if violations:
        for violation in violations:
            print(f"release package {command} FAIL: {violation}", file=sys.stderr)
        return 1
    print(f"release package {command} PASS")
    return 0


def main() -> int:
    if len(sys.argv) != 2 or sys.argv[1] not in {"check", "verify-built-jar", "selftest"}:
        print("使い方: python3 scripts/check_release_package.py [check|verify-built-jar|selftest]", file=sys.stderr)
        return 2
    command = sys.argv[1]
    if command == "selftest":
        return selftest()
    if command == "check":
        return print_result(command, static_check())
    return print_result(command, verify_built_jar())


if __name__ == "__main__":
    raise SystemExit(main())
