#!/usr/bin/env python3
"""生成対象外assetの来歴coverageと参照整合を検査する。"""
from __future__ import annotations

import hashlib
import json
import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "work/assets/static_asset_manifest.json"
ASSET_ROOT_REL = "mod/src/main/resources/assets"
GENERATED_MANIFEST_REL = "work/assets/generated_asset_manifest.json"
VANILLA_ALLOWLIST_REL = "work/assets/vanilla_reference_allowlist.json"
TOP_LEVEL_KEYS = {"schema_version", "asset_root", "generated_manifest", "vanilla_reference_allowlist", "entries"}
ALLOWLIST_TOP_LEVEL_KEYS = {"schema_version", "minecraft_version", "neo_version", "source", "verification_note", "entries"}
ALLOWLIST_ENTRY_KEYS = {"kind", "id"}
ALLOWLIST_KINDS = {"model", "texture", "font"}
BASE_ENTRY_KEYS = {"id", "classification", "kind", "license", "provenance", "author", "rights_note", "files"}
ENTRY_KEYS = BASE_ENTRY_KEYS | {"license_file", "notice_file", "sha256"}
CLASSIFICATIONS = {"project-authored", "third-party-bundled"}
KINDS = {"resource-json", "texture", "font-bundle", "license-text"}
PROJECT_LICENSE = "project-original-authored"
PROJECT_AUTHOR = "the-understory-project"
PROJECT_PROVENANCE_BY_KIND = {
    "resource-json": "hand-authored-project-resource-definition",
    "texture": "hand-authored-project-pixel-art",
}
RESOURCE_PATH_RE = re.compile(r"^[a-z0-9_./-]+$")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
HEX_DIGEST_LENGTH = 64


def valid_asset_relative_path(path: str) -> bool:
    parts = path.split("/")
    if path.startswith("/") or "\\" in path or any(part in {"", ".", ".."} for part in parts):
        return False
    return RESOURCE_PATH_RE.fullmatch(path) is not None


def validate_hash_file(repo_root: Path, asset_root: str, path: str, expected: str) -> str | None:
    file_path = repo_root / asset_root / path
    if not file_path.is_file():
        return f"sha256対象fileがありません: {path}"
    actual = hashlib.sha256(file_path.read_bytes()).hexdigest()
    if actual != expected:
        return f"sha256が一致しません: {path}"
    return None


def validate_manifest_data(data: object, repo_root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    if not isinstance(data, dict):
        return ["manifest top-levelはobjectである必要があります"]
    extra_top_level = set(data) - TOP_LEVEL_KEYS
    if extra_top_level:
        violations.append(f"manifest top-levelに未知keyがあります: {sorted(extra_top_level)}")
    if data.get("schema_version") != 1:
        violations.append("schema_versionは1である必要があります")
    if data.get("asset_root") != ASSET_ROOT_REL:
        violations.append(f"asset_rootは{ASSET_ROOT_REL}である必要があります")
    if data.get("generated_manifest") != GENERATED_MANIFEST_REL:
        violations.append(f"generated_manifestは{GENERATED_MANIFEST_REL}である必要があります")
    if data.get("vanilla_reference_allowlist") != VANILLA_ALLOWLIST_REL:
        violations.append(f"vanilla_reference_allowlistは{VANILLA_ALLOWLIST_REL}である必要があります")
    entries = data.get("entries")
    if not isinstance(entries, list) or not entries:
        violations.append("entriesは1件以上のlistである必要があります")
        return violations

    seen_ids: set[str] = set()
    seen_files: dict[str, str] = {}
    asset_root = str(data.get("asset_root", ASSET_ROOT_REL))
    for index, entry in enumerate(entries):
        label = f"entries[{index}]"
        if not isinstance(entry, dict):
            violations.append(f"{label}はobjectである必要があります")
            continue
        missing = BASE_ENTRY_KEYS - set(entry)
        extra = set(entry) - ENTRY_KEYS
        if missing:
            violations.append(f"{label}に必須keyがありません: {sorted(missing)}")
        if extra:
            violations.append(f"{label}に未知keyがあります: {sorted(extra)}")
        entry_id = entry.get("id")
        if not isinstance(entry_id, str) or not entry_id:
            violations.append(f"{label}.idは空でない文字列である必要があります")
            entry_id = label
        elif entry_id in seen_ids:
            violations.append(f"{entry_id}: idが重複しています")
        else:
            seen_ids.add(entry_id)

        classification = entry.get("classification")
        if classification not in CLASSIFICATIONS:
            violations.append(f"{entry_id}: classificationが不正です: {classification}")
        kind = entry.get("kind")
        if kind not in KINDS:
            violations.append(f"{entry_id}: kindが不正です: {kind}")
        for key in ("license", "provenance", "author", "rights_note"):
            if not isinstance(entry.get(key), str) or not entry.get(key):
                violations.append(f"{entry_id}.{key}は空でない文字列である必要があります")

        if classification == "project-authored":
            if entry.get("license") != PROJECT_LICENSE:
                violations.append(f"{entry_id}: project-authoredのlicenseは{PROJECT_LICENSE}である必要があります")
            if entry.get("author") != PROJECT_AUTHOR:
                violations.append(f"{entry_id}: project-authoredのauthorは{PROJECT_AUTHOR}である必要があります")
            expected_provenance = PROJECT_PROVENANCE_BY_KIND.get(str(kind))
            if expected_provenance is not None and entry.get("provenance") != expected_provenance:
                violations.append(f"{entry_id}: project-authored {kind}のprovenanceは{expected_provenance}である必要があります")
            if "license_file" in entry or "notice_file" in entry:
                violations.append(f"{entry_id}: project-authoredにlicense_file/notice_fileを書けません")
        elif classification == "third-party-bundled":
            if entry.get("license") == PROJECT_LICENSE or entry.get("author") == PROJECT_AUTHOR:
                violations.append(f"{entry_id}: third-party-bundledにproject-authoredのlicense/authorを書けません")
            provenance = entry.get("provenance")
            if not isinstance(provenance, str) or not provenance.startswith("upstream-"):
                violations.append(f"{entry_id}: third-party-bundledのprovenanceはupstream-で始める必要があります")
            license_file = entry.get("license_file")
            notice_file = entry.get("notice_file")
            if not isinstance(license_file, str) or not license_file or not isinstance(notice_file, str) or not notice_file:
                violations.append(f"{entry_id}: third-party-bundledにはlicense_fileとnotice_fileが必要です")

        files = entry.get("files")
        if not isinstance(files, list) or not files:
            violations.append(f"{entry_id}.filesは1件以上のlistである必要があります")
            continue
        if files != sorted(files):
            violations.append(f"{entry_id}.filesはsort済みである必要があります")
        local_seen: set[str] = set()
        for path in files:
            if not isinstance(path, str) or not path:
                violations.append(f"{entry_id}.filesに空でない文字列以外があります")
                continue
            if not valid_asset_relative_path(path):
                violations.append(f"{entry_id}.filesのpathが不正です: {path}")
                continue
            if path in local_seen:
                violations.append(f"{entry_id}.files内で重複しています: {path}")
            local_seen.add(path)
            owner = seen_files.get(path)
            if owner is not None:
                violations.append(f"{path}: {owner}と{entry_id}で重複登録されています")
            else:
                seen_files[path] = str(entry_id)
            if kind == "resource-json" and not path.endswith(".json"):
                violations.append(f"{entry_id}: resource-jsonにJSON以外があります: {path}")
            if kind == "texture" and not path.endswith(".png"):
                violations.append(f"{entry_id}: textureにPNG以外があります: {path}")
            if kind == "font-bundle" and not (path.endswith(".ttf") or path.endswith(".txt")):
                violations.append(f"{entry_id}: font-bundleにttf/txt以外があります: {path}")
            if kind == "license-text" and not path.endswith(".txt"):
                violations.append(f"{entry_id}: license-textにtxt以外があります: {path}")
            if not (repo_root / asset_root / path).is_file():
                violations.append(f"{entry_id}: manifest登録assetがありません: {path}")

        license_file = entry.get("license_file")
        if isinstance(license_file, str) and license_file:
            if license_file not in files or not license_file.endswith(".txt"):
                violations.append(f"{entry_id}.license_fileはfiles内のtxtである必要があります")
        notice_file = entry.get("notice_file")
        if isinstance(notice_file, str) and notice_file:
            if notice_file.startswith("/") or ".." in notice_file.split("/"):
                violations.append(f"{entry_id}.notice_fileのpathが不正です")
            elif not (repo_root / notice_file).is_file():
                violations.append(f"{entry_id}.notice_fileがありません: {notice_file}")

        hashes = entry.get("sha256")
        if kind == "resource-json":
            if hashes is not None:
                violations.append(f"{entry_id}: resource-jsonにsha256を書けません")
        else:
            if not isinstance(hashes, dict):
                violations.append(f"{entry_id}: binary entryにはsha256 objectが必要です")
            else:
                if set(hashes) != set(files):
                    violations.append(f"{entry_id}: sha256 keyがfilesと一致しません")
                for path, expected in hashes.items():
                    if not isinstance(expected, str) or SHA256_RE.fullmatch(expected) is None:
                        violations.append(f"{entry_id}: sha256が64桁hexではありません: {path}")
                    elif len(expected) == HEX_DIGEST_LENGTH:
                        mismatch = validate_hash_file(repo_root, asset_root, path, expected)
                        if mismatch:
                            violations.append(f"{entry_id}: {mismatch}")
        if kind == "font-bundle":
            if not any(path.endswith(".ttf") for path in files):
                violations.append(f"{entry_id}: font-bundleにttfがありません")
            txt_files = [path for path in files if path.endswith(".txt")]
            if len(txt_files) != 1:
                violations.append(f"{entry_id}: font-bundleのlicense txtは1件である必要があります")
    return violations


def load_manifest(manifest_path: Path = MANIFEST, repo_root: Path = ROOT) -> tuple[dict, list[str]]:
    try:
        data = json.loads(manifest_path.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        return {}, [f"static asset manifestを読めません: {exc}"]
    return data, validate_manifest_data(data, repo_root)


def static_files(data: dict) -> dict[str, str]:
    result: dict[str, str] = {}
    for entry in data.get("entries", []):
        if not isinstance(entry, dict):
            continue
        files = entry.get("files", [])
        if not isinstance(files, list):
            continue
        for path in files:
            result[path] = str(entry.get("id"))
    return result


def generated_asset_paths(data: dict, repo_root: Path = ROOT) -> tuple[set[str], list[str]]:
    generated_manifest = repo_root / str(data.get("generated_manifest", GENERATED_MANIFEST_REL))
    try:
        generated_data = json.loads(generated_manifest.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        return set(), [f"generated asset manifestを読めません: {exc}"]
    entries = generated_data.get("entries")
    if not isinstance(entries, list):
        return set(), ["generated asset manifestのentriesがlistではありません"]
    generated_root = generated_data.get("asset_root")
    static_root = data.get("asset_root")
    try:
        prefix = str(Path(str(generated_root)).relative_to(Path(str(static_root))))
    except ValueError:
        return set(), [f"generated asset_rootがstatic asset_root配下ではありません: {generated_root}"]
    outputs: set[str] = set()
    violations: list[str] = []
    for entry in entries:
        if not isinstance(entry, dict) or not isinstance(entry.get("outputs"), list):
            violations.append("generated asset manifestのentry outputsが不正です")
            continue
        for output in entry["outputs"]:
            if not isinstance(output, str) or not valid_asset_relative_path(output):
                violations.append(f"generated asset manifestのoutput pathが不正です: {output}")
                continue
            outputs.add(f"{prefix}/{output}")
    return outputs, violations


def validate_coverage(data: dict, repo_root: Path = ROOT) -> tuple[list[str], int, int, int]:
    violations: list[str] = []
    asset_root = repo_root / str(data.get("asset_root", ASSET_ROOT_REL))
    static = static_files(data)
    generated, generated_violations = generated_asset_paths(data, repo_root)
    violations.extend(generated_violations)
    overlap = sorted(set(static) & generated)
    if overlap:
        violations.append(f"generated/staticでasset登録が重複しています: {overlap}")
    all_files = {
        str(path.relative_to(asset_root))
        for path in asset_root.rglob("*")
        if path.is_file()
    }
    uncovered = sorted(all_files - generated - set(static))
    if uncovered:
        violations.append(f"asset provenance coverageがありません: {uncovered}")
    return violations, len(all_files), len(generated), len(static)


def validate_json_assets(data: dict, repo_root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    asset_root = repo_root / str(data.get("asset_root", ASSET_ROOT_REL))
    for path in sorted(asset_root.rglob("*.json")):
        rel = path.relative_to(asset_root)
        try:
            json.loads(path.read_text())
        except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            violations.append(f"asset JSONをparseできません: {rel}: {exc}")
    return violations


def split_resource_location(value: object) -> tuple[str, str] | None:
    if not isinstance(value, str) or not value:
        return None
    if ":" in value:
        namespace, path = value.split(":", 1)
    else:
        namespace, path = "minecraft", value
    if not namespace or not path or RESOURCE_PATH_RE.fullmatch(namespace) is None or RESOURCE_PATH_RE.fullmatch(path) is None:
        return None
    if path.startswith("/") or path.endswith("/") or "//" in path or ".." in path.split("/"):
        return None
    return namespace, path


def gradle_property(repo_root: Path, key: str) -> str | None:
    properties = repo_root / "mod/gradle.properties"
    try:
        for line in properties.read_text().splitlines():
            if line.startswith(f"{key}="):
                return line.split("=", 1)[1].strip()
    except OSError:
        return None
    return None


def canonical_resource_id(namespace: str, path: str) -> str:
    return f"{namespace}:{path}"


def load_vanilla_allowlist(data: dict, repo_root: Path = ROOT) -> tuple[dict[str, set[str]], list[str]]:
    empty: dict[str, set[str]] = {kind: set() for kind in ALLOWLIST_KINDS}
    allowlist_path = repo_root / str(data.get("vanilla_reference_allowlist", VANILLA_ALLOWLIST_REL))
    try:
        allowlist = json.loads(allowlist_path.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        return empty, [f"vanilla reference allowlistを読めません: {exc}"]
    violations: list[str] = []
    if not isinstance(allowlist, dict):
        return empty, ["vanilla reference allowlist top-levelはobjectである必要があります"]
    extra_top_level = set(allowlist) - ALLOWLIST_TOP_LEVEL_KEYS
    if extra_top_level:
        violations.append(f"vanilla reference allowlist top-levelに未知keyがあります: {sorted(extra_top_level)}")
    if allowlist.get("schema_version") != 1:
        violations.append("vanilla reference allowlist schema_versionは1である必要があります")
    minecraft_version = gradle_property(repo_root, "minecraft_version")
    neo_version = gradle_property(repo_root, "neo_version")
    if minecraft_version is None or neo_version is None:
        violations.append("mod/gradle.propertiesからminecraft_version/neo_versionを読めません")
    else:
        if allowlist.get("minecraft_version") != minecraft_version:
            violations.append("vanilla reference allowlistのminecraft_versionがgradle.propertiesと一致しません")
        if allowlist.get("neo_version") != neo_version:
            violations.append("vanilla reference allowlistのneo_versionがgradle.propertiesと一致しません")
        source = allowlist.get("source")
        if not isinstance(source, str) or f"neoforge-{neo_version}-client-extra" not in source:
            violations.append("vanilla reference allowlistのsourceが対象NeoForge client-extra jarを示していません")
    if not isinstance(allowlist.get("verification_note"), str) or not allowlist.get("verification_note"):
        violations.append("vanilla reference allowlist verification_noteは空でない文字列である必要があります")
    entries = allowlist.get("entries")
    if not isinstance(entries, list) or not entries:
        violations.append("vanilla reference allowlist entriesは1件以上のlistである必要があります")
        return empty, violations
    sortable: list[tuple[str, str]] = []
    for entry in entries:
        if isinstance(entry, dict):
            sortable.append((str(entry.get("kind")), str(entry.get("id"))))
    if sortable != sorted(sortable):
        violations.append("vanilla reference allowlist entriesはkind/id順にsort済みである必要があります")
    seen: set[tuple[str, str]] = set()
    allowed: dict[str, set[str]] = {kind: set() for kind in ALLOWLIST_KINDS}
    for index, entry in enumerate(entries):
        label = f"vanilla entries[{index}]"
        if not isinstance(entry, dict):
            violations.append(f"{label}はobjectである必要があります")
            continue
        if set(entry) != ALLOWLIST_ENTRY_KEYS:
            violations.append(f"{label}のkeyは{sorted(ALLOWLIST_ENTRY_KEYS)}である必要があります")
            continue
        kind = entry.get("kind")
        resource_id = entry.get("id")
        if kind not in ALLOWLIST_KINDS:
            violations.append(f"{label}.kindが不正です: {kind}")
            continue
        parsed = split_resource_location(resource_id)
        if parsed is None:
            violations.append(f"{label}.idが不正です: {resource_id}")
            continue
        namespace, path = parsed
        if namespace != "minecraft":
            violations.append(f"{label}.idはminecraft namespaceである必要があります: {resource_id}")
            continue
        key = (str(kind), canonical_resource_id(namespace, path))
        if key in seen:
            violations.append(f"{label}.idが重複しています: {resource_id}")
        seen.add(key)
        allowed[str(kind)].add(canonical_resource_id(namespace, path))
    return allowed, violations


def namespace_file(asset_root: Path, namespace: str, kind: str, path: str, suffix: str = "") -> Path:
    return asset_root / namespace / kind / f"{path}{suffix}"


def walk_model_refs(value: object):
    if isinstance(value, dict):
        for key, child in value.items():
            if key == "model" and isinstance(child, str):
                yield child
            yield from walk_model_refs(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk_model_refs(child)


def validate_nonlocal_reference(namespace: str, path: str, kind: str, source: Path, reference: str, vanilla_allowed: dict[str, set[str]], used_vanilla: dict[str, set[str]]) -> list[str]:
    if namespace == "minecraft":
        resource_id = canonical_resource_id(namespace, path)
        used_vanilla.setdefault(kind, set()).add(resource_id)
        if resource_id not in vanilla_allowed.get(kind, set()):
            return [f"{source}: vanilla reference allowlistへ未登録です: {reference}"]
    elif namespace != "understory":
        return [f"{source}: 外部namespace参照は未確認です: {reference}"]
    return []


def validate_model_reference(asset_root: Path, source: Path, reference: str, vanilla_allowed: dict[str, set[str]], used_vanilla: dict[str, set[str]]) -> list[str]:
    parsed = split_resource_location(reference)
    if parsed is None:
        return [f"{source}: model参照が不正です: {reference}"]
    namespace, path = parsed
    if namespace == "understory" and not namespace_file(asset_root, namespace, "models", path, ".json").is_file():
        return [f"{source}: model参照がありません: {reference}"]
    return validate_nonlocal_reference(namespace, path, "model", source, reference, vanilla_allowed, used_vanilla)


def validate_texture_reference(asset_root: Path, source: Path, reference: str, vanilla_allowed: dict[str, set[str]], used_vanilla: dict[str, set[str]]) -> list[str]:
    parsed = split_resource_location(reference)
    if parsed is None:
        return [f"{source}: texture参照が不正です: {reference}"]
    namespace, path = parsed
    if namespace == "understory" and not namespace_file(asset_root, namespace, "textures", path, ".png").is_file():
        return [f"{source}: texture参照がありません: {reference}"]
    return validate_nonlocal_reference(namespace, path, "texture", source, reference, vanilla_allowed, used_vanilla)


def resolve_texture_value(textures: dict, raw: object) -> str | None:
    current = raw
    seen: set[str] = set()
    while isinstance(current, str) and current.startswith("#"):
        key = current[1:]
        if key in seen or key not in textures:
            return None
        seen.add(key)
        current = textures.get(key)
    return current if isinstance(current, str) else None


def walk_face_texture_refs(model: dict):
    elements = model.get("elements")
    if not isinstance(elements, list):
        return
    for element in elements:
        if not isinstance(element, dict):
            continue
        faces = element.get("faces")
        if not isinstance(faces, dict):
            continue
        for face in faces.values():
            if isinstance(face, dict) and isinstance(face.get("texture"), str):
                yield face["texture"]


def validate_reference_integrity(data: dict, repo_root: Path = ROOT) -> list[str]:
    violations: list[str] = []
    asset_root = repo_root / str(data.get("asset_root", ASSET_ROOT_REL))
    vanilla_allowed, allowlist_violations = load_vanilla_allowlist(data, repo_root)
    violations.extend(allowlist_violations)
    if not any(vanilla_allowed.values()) and allowlist_violations:
        return violations

    used_vanilla: dict[str, set[str]] = {kind: set() for kind in ALLOWLIST_KINDS}

    for source in sorted(asset_root.glob("*/blockstates/*.json")):
        rel = source.relative_to(asset_root)
        try:
            blockstate = json.loads(source.read_text())
        except (OSError, json.JSONDecodeError):
            continue
        for reference in walk_model_refs(blockstate):
            violations.extend(validate_model_reference(asset_root, rel, reference, vanilla_allowed, used_vanilla))

    for source in sorted(asset_root.glob("*/models/**/*.json")):
        rel = source.relative_to(asset_root)
        try:
            model = json.loads(source.read_text())
        except (OSError, json.JSONDecodeError):
            continue
        parent = model.get("parent")
        if parent is not None:
            violations.extend(validate_model_reference(asset_root, rel, parent, vanilla_allowed, used_vanilla))
        overrides = model.get("overrides")
        if overrides is not None:
            if not isinstance(overrides, list):
                violations.append(f"{rel}: overridesはlistである必要があります")
            else:
                for index, override in enumerate(overrides):
                    if not isinstance(override, dict):
                        violations.append(f"{rel}: overrides[{index}]はobjectである必要があります")
                        continue
                    reference = override.get("model")
                    if not isinstance(reference, str) or not reference:
                        violations.append(f"{rel}: overrides[{index}].modelは空でない文字列である必要があります")
                        continue
                    violations.extend(validate_model_reference(asset_root, rel, reference, vanilla_allowed, used_vanilla))
        textures = model.get("textures", {})
        if not isinstance(textures, dict):
            violations.append(f"{rel}: texturesはobjectである必要があります")
            textures = {}
        texture_keys = set(textures)
        for key, raw in sorted(textures.items()):
            reference = resolve_texture_value(textures, raw)
            if reference is None:
                violations.append(f"{rel}: texture変数を解決できません: {key}")
            elif not reference.startswith("#"):
                violations.extend(validate_texture_reference(asset_root, rel, reference, vanilla_allowed, used_vanilla))
        for reference in sorted(set(walk_face_texture_refs(model))):
            if not reference.startswith("#"):
                violations.append(f"{rel}: element face textureは#変数である必要があります: {reference}")
            elif reference[1:] not in texture_keys:
                violations.append(f"{rel}: 未定義のtexture変数をfaceで使っています: {reference}")

    for source in sorted(asset_root.glob("*/font/*.json")):
        rel = source.relative_to(asset_root)
        try:
            font = json.loads(source.read_text())
        except (OSError, json.JSONDecodeError):
            continue
        providers = font.get("providers", [])
        if not isinstance(providers, list):
            violations.append(f"{rel}: font providersがlistではありません")
            continue
        for provider in providers:
            if not isinstance(provider, dict):
                violations.append(f"{rel}: font providerがobjectではありません")
                continue
            provider_type = provider.get("type")
            if not isinstance(provider_type, str) or not provider_type:
                violations.append(f"{rel}: font provider typeは空でない文字列である必要があります")
                continue
            reference = provider.get("id") if provider_type == "reference" else None
            if provider_type == "reference" and (not isinstance(reference, str) or not reference):
                violations.append(f"{rel}: reference font providerにはidが必要です")
            elif reference is not None:
                parsed = split_resource_location(reference)
                if parsed is None:
                    violations.append(f"{rel}: font referenceが不正です: {reference}")
                else:
                    namespace, path = parsed
                    if namespace == "understory" and not namespace_file(asset_root, namespace, "font", path, ".json").is_file():
                        violations.append(f"{rel}: font referenceがありません: {reference}")
                    violations.extend(validate_nonlocal_reference(namespace, path, "font", rel, reference, vanilla_allowed, used_vanilla))
            font_file = provider.get("file")
            if provider_type in {"ttf", "bitmap"} and (not isinstance(font_file, str) or not font_file):
                violations.append(f"{rel}: {provider_type} font providerにはfileが必要です")
            if font_file is not None:
                parsed = split_resource_location(font_file)
                if parsed is None:
                    violations.append(f"{rel}: font file参照が不正です: {font_file}")
                else:
                    namespace, path = parsed
                    if namespace == "understory" and not namespace_file(asset_root, namespace, "font", path).is_file():
                        violations.append(f"{rel}: font fileがありません: {font_file}")
                    violations.extend(validate_nonlocal_reference(namespace, path, "font", rel, font_file, vanilla_allowed, used_vanilla))
    for kind in sorted(ALLOWLIST_KINDS):
        unused = sorted(vanilla_allowed.get(kind, set()) - used_vanilla.get(kind, set()))
        if unused:
            violations.append(f"vanilla reference allowlistに未使用entryがあります: {kind}: {unused}")
    return violations


def run_check(manifest_path: Path = MANIFEST, repo_root: Path = ROOT) -> int:
    data, violations = load_manifest(manifest_path, repo_root)
    total = generated_count = static_count = 0
    if data and not violations:
        coverage_violations, total, generated_count, static_count = validate_coverage(data, repo_root)
        violations.extend(coverage_violations)
        violations.extend(validate_json_assets(data, repo_root))
        violations.extend(validate_reference_integrity(data, repo_root))
    if violations:
        for violation in violations:
            print(f"static asset integrity FAIL: {violation}", file=sys.stderr)
        return 1
    print(f"static asset integrity PASS: assets={total} generated={generated_count} static={static_count} uncovered=0")
    return 0


def write_json(path: Path, data: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")


def selftest() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory(prefix="static-asset-fixture-") as temp:
        repo = Path(temp)
        asset_root = repo / ASSET_ROOT_REL
        texture = asset_root / "understory/textures/block/test.png"
        blockstate = asset_root / "understory/blockstates/test.json"
        model = asset_root / "understory/models/block/test.json"
        texture.parent.mkdir(parents=True)
        blockstate.parent.mkdir(parents=True)
        model.parent.mkdir(parents=True)
        texture.write_bytes(b"png fixture")
        blockstate.write_text(json.dumps({"variants": {"": {"model": "understory:block/test"}}}))
        model.write_text(json.dumps({"parent": "minecraft:block/cube_all", "textures": {"all": "understory:block/test"}}))
        write_json(repo / GENERATED_MANIFEST_REL, {"schema_version": 1, "asset_root": "mod/src/main/resources/assets/understory", "entries": []})
        (repo / "mod").mkdir(parents=True, exist_ok=True)
        (repo / "mod/gradle.properties").write_text("minecraft_version=1.21.1\nneo_version=21.1.268\n")
        write_json(repo / VANILLA_ALLOWLIST_REL, {
            "schema_version": 1,
            "minecraft_version": "1.21.1",
            "neo_version": "21.1.268",
            "source": "mod/build/moddev/artifacts/neoforge-21.1.268-client-extra-aka-minecraft-resources.jar",
            "verification_note": "fixture",
            "entries": [{"kind": "model", "id": "minecraft:block/cube_all"}],
        })
        texture_hash = hashlib.sha256(texture.read_bytes()).hexdigest()
        valid = {
            "schema_version": 1,
            "asset_root": ASSET_ROOT_REL,
            "generated_manifest": GENERATED_MANIFEST_REL,
            "vanilla_reference_allowlist": VANILLA_ALLOWLIST_REL,
            "entries": [
                {
                    "id": "fixture-json",
                    "classification": "project-authored",
                    "kind": "resource-json",
                    "license": PROJECT_LICENSE,
                    "provenance": "hand-authored-project-resource-definition",
                    "author": PROJECT_AUTHOR,
                    "rights_note": "fixture",
                    "files": [
                        "understory/blockstates/test.json",
                        "understory/models/block/test.json",
                    ],
                },
                {
                    "id": "fixture-texture",
                    "classification": "project-authored",
                    "kind": "texture",
                    "license": PROJECT_LICENSE,
                    "provenance": "hand-authored-project-pixel-art",
                    "author": PROJECT_AUTHOR,
                    "rights_note": "fixture",
                    "files": ["understory/textures/block/test.png"],
                    "sha256": {"understory/textures/block/test.png": texture_hash},
                },
            ],
        }
        if validate_manifest_data(valid, repo):
            failures.append("valid manifest fixtureがrejectされました")
        coverage_violations, total, generated, static = validate_coverage(valid, repo)
        if coverage_violations or (total, generated, static) != (3, 0, 3):
            failures.append(f"valid coverage fixtureが不正です: {coverage_violations} {(total, generated, static)}")
        reference_violations = validate_reference_integrity(valid, repo)
        if reference_violations:
            failures.append(f"valid reference fixtureがrejectされました: {reference_violations}")

        license_path = asset_root / "understory/font/test-license.txt"
        license_path.parent.mkdir(parents=True, exist_ok=True)
        license_path.write_bytes(b"license fixture")
        license_valid = json.loads(json.dumps(valid))
        license_valid["entries"].append({
            "id": "fixture-license",
            "classification": "third-party-bundled",
            "kind": "license-text",
            "license": "OFL-1.1",
            "provenance": "upstream-license-text",
            "author": "Upstream Authors",
            "rights_note": "fixture",
            "files": ["understory/font/test-license.txt"],
            "license_file": "understory/font/test-license.txt",
            "notice_file": "THIRD_PARTY_NOTICES.md",
            "sha256": {"understory/font/test-license.txt": hashlib.sha256(b"license fixture").hexdigest()},
        })
        (repo / "THIRD_PARTY_NOTICES.md").write_text("fixture\n")
        if validate_manifest_data(license_valid, repo):
            failures.append("validなlicense-text fixtureがrejectされました")
        license_wrong_file = json.loads(json.dumps(license_valid))
        license_wrong_file["entries"][-1]["files"] = ["understory/font/test-license.ttf"]
        license_wrong_file["entries"][-1]["license_file"] = "understory/font/test-license.ttf"
        license_wrong_file["entries"][-1]["sha256"] = {"understory/font/test-license.ttf": "0" * 64}
        if not any("license-textにtxt以外" in row for row in validate_manifest_data(license_wrong_file, repo)):
            failures.append("license-textへのttf混在を検出できません")

        uncovered = json.loads(json.dumps(valid))
        uncovered["entries"] = uncovered["entries"][:1]
        coverage_violations, _, _, _ = validate_coverage(uncovered, repo)
        if not any("coverageがありません" in row for row in coverage_violations):
            failures.append("未coverage assetを検出できません")

        overlap = json.loads(json.dumps(valid))
        write_json(repo / GENERATED_MANIFEST_REL, {
            "schema_version": 1,
            "asset_root": "mod/src/main/resources/assets/understory",
            "entries": [{"outputs": ["textures/block/test.png"]}],
        })
        coverage_violations, _, _, _ = validate_coverage(overlap, repo)
        if not any("重複" in row for row in coverage_violations):
            failures.append("generated/static重複を検出できません")
        write_json(repo / GENERATED_MANIFEST_REL, {"schema_version": 1, "asset_root": "mod/src/main/resources/assets/understory", "entries": []})

        bad_hash = json.loads(json.dumps(valid))
        bad_hash["entries"][1]["sha256"]["understory/textures/block/test.png"] = "0" * 64
        if not any("sha256が一致しません" in row for row in validate_manifest_data(bad_hash, repo)):
            failures.append("sha256不一致を検出できません")

        duplicate = json.loads(json.dumps(valid))
        duplicate["entries"].append(dict(duplicate["entries"][1], id="fixture-texture-copy"))
        if not any("重複登録" in row for row in validate_manifest_data(duplicate, repo)):
            failures.append("static entry間の重複を検出できません")

        original_blockstate = blockstate.read_text()
        blockstate.write_text(json.dumps({"variants": {"": {"model": "understory:block/missing"}}}))
        if not any("model参照がありません" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("欠損model参照を検出できません")
        blockstate.write_text(original_blockstate)

        original_model = model.read_text()
        model.write_text(json.dumps({"parent": "minecraft:block/cube_all", "textures": {"all": "understory:block/missing"}}))
        if not any("texture参照がありません" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("欠損texture参照を検出できません")
        model.write_text(json.dumps({"parent": "minecraft:block/not_in_allowlist", "textures": {"all": "understory:block/test"}}))
        if not any("allowlistへ未登録" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("未登録vanilla参照を検出できません")
        model.write_text(json.dumps({
            "parent": "minecraft:block/cube_all",
            "textures": {"all": "understory:block/test"},
            "overrides": [{"predicate": {}, "model": "understory:block/missing_override"}],
        }))
        if not any("model参照がありません" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("overrideの欠損model参照を検出できません")
        model.write_text(json.dumps({
            "parent": "minecraft:block/cube_all",
            "textures": {"all": "understory:block/test"},
            "overrides": [{"predicate": {}, "model": "minecraft:block/not_in_allowlist"}],
        }))
        if not any("allowlistへ未登録" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("overrideの未登録vanilla model参照を検出できません")
        model.write_text(json.dumps({
            "parent": "minecraft:block/cube_all",
            "textures": {"all": "understory:block/test"},
            "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {"north": {"texture": "#missing_side"}}}],
        }))
        if not any("未定義のtexture変数" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("faceの未定義texture変数を検出できません")
        model.write_text(json.dumps({
            "parent": "minecraft:block/cube_all",
            "textures": {"all": "#missing_alias"},
        }))
        if not any("texture変数を解決できません" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("未解決texture aliasを検出できません")
        model.write_text(original_model)

        original_allowlist = (repo / VANILLA_ALLOWLIST_REL).read_text()
        write_json(repo / VANILLA_ALLOWLIST_REL, {
            "schema_version": 1,
            "minecraft_version": "1.21.1",
            "neo_version": "21.1.268",
            "source": "mod/build/moddev/artifacts/neoforge-21.1.268-client-extra-aka-minecraft-resources.jar",
            "verification_note": "fixture",
            "entries": [
                {"kind": "model", "id": "minecraft:block/aaextra"},
                {"kind": "model", "id": "minecraft:block/cube_all"},
            ],
        })
        if not any("未使用entry" in row for row in validate_reference_integrity(valid, repo)):
            failures.append("未使用vanilla allowlist entryを検出できません")
        (repo / VANILLA_ALLOWLIST_REL).write_text(original_allowlist)

        font_definition = asset_root / "understory/font/test.json"
        font_definition.parent.mkdir(parents=True, exist_ok=True)
        font_definition.write_text(json.dumps({"providers": [
            {"type": "reference", "id": "understory:missing"},
            {"type": "ttf", "file": "understory:missing.ttf"},
        ]}))
        font_violations = validate_reference_integrity(valid, repo)
        if not any("font referenceがありません" in row for row in font_violations):
            failures.append("欠損font referenceを検出できません")
        if not any("font fileがありません" in row for row in font_violations):
            failures.append("欠損font fileを検出できません")
        font_definition.write_text(json.dumps({"providers": [
            {"type": "reference"},
            {"type": "ttf"},
        ]}))
        font_violations = validate_reference_integrity(valid, repo)
        if not any("reference font providerにはidが必要" in row for row in font_violations):
            failures.append("id欠損font referenceを検出できません")
        if not any("ttf font providerにはfileが必要" in row for row in font_violations):
            failures.append("file欠損ttf fontを検出できません")
        font_definition.unlink()

        original_model = model.read_text()
        model.write_text("{bad json")
        if not any("parseできません" in row for row in validate_json_assets(valid, repo)):
            failures.append("不正JSONを検出できません")
        model.write_text(original_model)

        third_party = json.loads(json.dumps(valid))
        third_party["entries"].append({
            "id": "fixture-font",
            "classification": "third-party-bundled",
            "kind": "font-bundle",
            "license": "OFL-1.1",
            "provenance": "fixture",
            "author": "fixture-author",
            "rights_note": "fixture",
            "files": ["understory/textures/block/test.png"],
        })
        if not any("license_fileとnotice_fileが必要" in row for row in validate_manifest_data(third_party, repo)):
            failures.append("third-party license接続不足を検出できません")

        null_license_links = json.loads(json.dumps(third_party))
        null_license_links["entries"][-1]["license_file"] = None
        null_license_links["entries"][-1]["notice_file"] = None
        if not any("license_fileとnotice_fileが必要" in row for row in validate_manifest_data(null_license_links, repo)):
            failures.append("nullのthird-party license接続を検出できません")

    if failures:
        for failure in failures:
            print(f"selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("static asset integrity selftest PASS")
    return 0


def main() -> int:
    if len(sys.argv) != 2 or sys.argv[1] not in {"check", "selftest"}:
        print("usage: check_static_asset_integrity.py check|selftest", file=sys.stderr)
        return 2
    if sys.argv[1] == "selftest":
        return selftest()
    return run_check()


if __name__ == "__main__":
    raise SystemExit(main())
