#!/usr/bin/env python3
"""依存の既知脆弱性を OSV へ照合する簡易監査。

既定では、このリポジトリが直接選んだ依存（MOD同梱・必須/optional依存・ビルド基盤）の
脆弱性だけを失敗扱いにする。NeoForge/Minecraft 由来の推移依存は警告として表示する。
推移依存まで失敗扱いにする場合は --strict を付ける。

使い方:
  scripts/security-audit.py [--strict]
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MOD_DIR = ROOT / "mod"
GRADLE_RUN = ROOT / "scripts" / "gradle-run.sh"
OSV_BATCH_URL = "https://api.osv.dev/v1/querybatch"
OSV_VULN_URL = "https://api.osv.dev/v1/vulns/"
DEPENDENCY_LINE = re.compile(r"(?:\+---|\\---)\s+(.+?)\s*$")
MODULE_SPLIT = re.compile(r"^([^:\s]+):([^:\s]+):(.+)$")

Module = tuple[str, str, str]


def read_gradle_properties() -> dict[str, str]:
    values: dict[str, str] = {}
    for line in (MOD_DIR / "gradle.properties").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values


def read_build_plugin_versions() -> dict[str, str]:
    build_text = (MOD_DIR / "build.gradle").read_text(encoding="utf-8")
    settings_text = (MOD_DIR / "settings.gradle").read_text(encoding="utf-8")
    versions: dict[str, str] = {}
    moddev = re.search(r"id\s+['\"]net\.neoforged\.moddev['\"]\s+version\s+['\"]([^'\"]+)['\"]", build_text)
    if moddev:
        versions["moddev"] = moddev.group(1)
    foojay = re.search(r"id\s+['\"]org\.gradle\.toolchains\.foojay-resolver-convention['\"]\s+version\s+['\"]([^'\"]+)['\"]", settings_text)
    if foojay:
        versions["foojay"] = foojay.group(1)
    return versions


def direct_modules() -> list[Module]:
    props = read_gradle_properties()
    plugins = read_build_plugin_versions()
    mc = props["minecraft_version"]
    jei = props["jei_version"]
    modules = [
        ("software.bernie.geckolib", "geckolib-neoforge-1.21.1", props["geckolib_version"]),
        ("mezz.jei", f"jei-{mc}-neoforge", jei),
        ("mezz.jei", f"jei-{mc}-neoforge-api", jei),
        ("mezz.jei", f"jei-{mc}-common-api", jei),
        ("vazkii.patchouli", "Patchouli", props["patchouli_version"]),
        ("net.neoforged", "neoforge", props["neo_version"]),
        # 本番同梱しないtest専用依存も、CI/開発環境を通る供給網として監査する。
        ("org.junit.jupiter", "junit-jupiter", props["junit_jupiter_version"]),
        ("org.junit.platform", "junit-platform-launcher", props["junit_platform_version"]),
    ]
    if "moddev" in plugins:
        modules.append(("net.neoforged", "moddev-gradle", plugins["moddev"]))
    if "foojay" in plugins:
        modules.append(("org.gradle.toolchains", "foojay-resolver", plugins["foojay"]))
    return modules


def dependency_report(configuration: str) -> str:
    command = [
        str(GRADLE_RUN),
        "-q",
        "dependencies",
        "--configuration",
        configuration,
    ]
    result = subprocess.run(command, cwd=ROOT, text=True, capture_output=True, check=False)
    if result.returncode != 0:
        sys.stderr.write(result.stdout)
        sys.stderr.write(result.stderr)
        raise SystemExit(f"Gradle dependency report failed: {configuration}")
    return result.stdout


def parse_modules(report: str) -> set[Module]:
    modules: set[Module] = set()
    for line in report.splitlines():
        match = DEPENDENCY_LINE.search(line)
        if not match:
            continue
        spec = match.group(1).strip()
        spec = re.sub(r"\s+\(\*\)\s*$", "", spec)
        spec = re.sub(r"\s+\(n\)\s*$", "", spec)
        module_match = MODULE_SPLIT.match(spec)
        if not module_match:
            continue
        group, name, version_spec = module_match.groups()
        if " -> " in version_spec:
            version = version_spec.rsplit(" -> ", 1)[1].strip()
        else:
            version = version_spec.strip()
        if not version or version.startswith("{") or version.startswith("[") or version.endswith("+"):
            continue
        modules.add((group, name, version))
    return modules


def query_osv(modules: list[Module]) -> list[dict]:
    vulnerabilities: list[dict] = []
    for start in range(0, len(modules), 500):
        chunk = modules[start : start + 500]
        payload = {
            "queries": [
                {
                    "package": {"name": f"{group}:{name}", "ecosystem": "Maven"},
                    "version": version,
                }
                for group, name, version in chunk
            ]
        }
        request = urllib.request.Request(
            OSV_BATCH_URL,
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
        )
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                body = json.load(response)
        except urllib.error.URLError as exc:
            raise SystemExit(f"OSV query failed: {exc}") from exc
        for module, result in zip(chunk, body.get("results", []), strict=True):
            for vuln in result.get("vulns", []) or []:
                vulnerabilities.append({"module": module, "vuln": vuln})
    return vulnerabilities


def detailed_vulnerability(vuln: dict, cache: dict[str, dict]) -> dict:
    vuln_id = vuln.get("id")
    if not vuln_id:
        return vuln
    if vuln_id in cache:
        return cache[vuln_id]
    try:
        with urllib.request.urlopen(OSV_VULN_URL + urllib.parse.quote(vuln_id, safe=""), timeout=30) as response:
            detail = json.load(response)
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError):
        detail = vuln
    cache[vuln_id] = detail
    return detail


def fixed_versions(vuln: dict, module: Module) -> list[str]:
    group, name, _version = module
    fixed: list[str] = []
    for affected in vuln.get("affected", []) or []:
        package = affected.get("package", {})
        if package.get("name") != f"{group}:{name}":
            continue
        for version_range in affected.get("ranges", []) or []:
            for event in version_range.get("events", []) or []:
                if "fixed" in event:
                    fixed.append(event["fixed"])
    return sorted(set(fixed))


def print_findings(findings: list[dict], limit: int | None = None) -> None:
    rows = findings if limit is None else findings[:limit]
    detail_cache: dict[str, dict] = {}
    for finding in rows:
        group, name, version = finding["module"]
        vuln = detailed_vulnerability(finding["vuln"], detail_cache)
        aliases = ",".join(vuln.get("aliases", [])[:4])
        summary = vuln.get("summary", "")
        fixed = ",".join(fixed_versions(vuln, finding["module"])[:4]) or "fixed-version-unknown"
        print(f"- {vuln.get('id', 'unknown')} {group}:{name}:{version} fixed={fixed} {aliases} {summary}")
    if limit is not None and len(findings) > limit:
        print(f"- ... 他 {len(findings) - limit} 件")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--strict", action="store_true", help="推移依存の脆弱性も失敗扱いにする")
    args = parser.parse_args()

    direct = sorted(set(direct_modules()))
    report = dependency_report("runtimeClasspath")
    runtime_modules = sorted(parse_modules(report))
    if not runtime_modules:
        raise SystemExit("依存レポートから Maven モジュールを抽出できませんでした")

    print(f"OSV照合: direct={len(direct)} runtime-transitive-scan={len(runtime_modules)} modules")
    direct_findings = query_osv(direct)
    runtime_findings = query_osv(runtime_modules)

    print(f"direct依存の既知脆弱性: {len(direct_findings)}件")
    print_findings(direct_findings)
    print(f"推移依存を含む既知脆弱性: {len(runtime_findings)}件（NeoForge/Minecraft側依存。既定では警告）")
    print_findings(runtime_findings, limit=None if args.strict else 20)

    if direct_findings:
        return 1
    if args.strict and runtime_findings:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
