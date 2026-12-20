"""release evidence生成・検証で共用する小さい関数群。"""

from __future__ import annotations

import hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE_PROPERTIES = Path("mod/gradle.properties")
LIBS_DIR = Path("mod/build/libs")
EVIDENCE_ROOT = Path("mod/build/release-evidence")
REPRODUCIBLE_BUILD_COMMAND = "python3 scripts/check_reproducible_build.py verify-built-jar"
REPRODUCIBLE_BUILD_KEYS = ("jar_name", "first_sha256", "rebuilt_sha256", "result", "command")


def reproducible_build_lines(values: dict[str, str]) -> list[str]:
    return [f"{key}={values.get(key, '')}" for key in REPRODUCIBLE_BUILD_KEYS]

REQUIRED_EVIDENCE_FILES = (
    "SHA256SUMS.txt",
    "REPRODUCIBLE_BUILD.txt",
    "release-evidence.md",
    "verification.txt",
    "SIGNATURE_STATUS.txt",
    "WORKFLOW_RUN.txt",
)

RELEASE_RUN_ENV_KEYS = (
    "UNDERSTORY_RELEASE_SERVER_URL",
    "UNDERSTORY_RELEASE_REPOSITORY",
    "UNDERSTORY_RELEASE_RUN_ID",
    "UNDERSTORY_RELEASE_RUN_ATTEMPT",
    "UNDERSTORY_RELEASE_RUN_SHA",
    "UNDERSTORY_RELEASE_RUN_REF",
)

TAG_CI_RELEASE_GATES = (
    ("asset_regeneration", "asset再生成一致", "python3 scripts/check_asset_provenance.py verify-regeneration"),
    ("release_package", "release package検査", "python3 scripts/check_release_package.py verify-built-jar"),
    ("measurement_release_gate", "measurement公開gate", "python3 scripts/check_measurement_release_gate.py check"),
    ("built_jar_startup", "built jar startup smoke", "scripts/check-production-jar-startup.sh"),
    ("osv_audit", "OSV direct依存監査", "scripts/security-audit.py"),
)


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


def require_versions(props: dict[str, str]) -> tuple[str, str, list[str]]:
    mod_version = props.get("mod_version", "")
    minecraft_version = props.get("minecraft_version", "")
    violations: list[str] = []
    if not mod_version:
        violations.append("gradle.propertiesにmod_versionがありません")
    if not minecraft_version:
        violations.append("gradle.propertiesにminecraft_versionがありません")
    return mod_version, minecraft_version, violations


def expected_jar_name(mod_version: str, minecraft_version: str) -> str:
    return f"understory-{minecraft_version}-{mod_version}.jar"


def find_built_jar(root: Path) -> tuple[Path | None, list[str]]:
    props = parse_gradle_properties(root)
    mod_version, minecraft_version, violations = require_versions(props)
    libs = root / LIBS_DIR
    if not libs.is_dir():
        violations.append(f"build済みjar directoryがありません: {LIBS_DIR}")
        return None, violations
    jars = sorted(path for path in libs.glob("understory*.jar") if path.is_file())
    if len(jars) != 1:
        violations.append(f"build済みunderstory jarが1件ではありません: {[path.name for path in jars]}")
        return None, violations
    expected_name = expected_jar_name(mod_version, minecraft_version)
    jar = jars[0]
    if jar.name != expected_name:
        violations.append(f"jar名が正典形ではありません: {jar.name} != {expected_name}")
        return None, violations
    return jar, violations


def evidence_dir_for(root: Path, jar_name: str) -> Path:
    return root / EVIDENCE_ROOT / jar_name.removesuffix(".jar")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()



def parse_signature_status(text: str) -> dict[str, str]:
    values: dict[str, str] = {}
    for raw_line in text.splitlines():
        if "=" not in raw_line:
            continue
        key, value = raw_line.split("=", 1)
        values[key.strip()] = value.strip()
    return values
