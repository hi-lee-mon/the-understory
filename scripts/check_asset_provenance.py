#!/usr/bin/env python3
"""生成assetのprovenance manifestと再生成一致を検査する。"""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

from asset_ogg import normalize_ogg_bytes, ogg_crc32, validate_ogg_bytes

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "work/assets/generated_asset_manifest.json"
ASSET_ROOT_REL = "mod/src/main/resources/assets/understory"
LICENSE = "project-original-generated"
PROVENANCE = "procedural-generation-no-external-assets"
AUTHOR = "the-understory-project"
INPUT_PREFIX = "work/assets/generator_inputs/"
ENTRY_KEYS = {"id", "generator", "inputs", "kind", "license", "provenance", "author", "rights_note", "outputs"}
TOP_LEVEL_KEYS = {"schema_version", "asset_root", "entries"}
KINDS = {"audio", "entity", "item", "ui", "compass", "block", "font"}
PROJECT_GENERATED_CONTRACT = (LICENSE, PROVENANCE, AUTHOR)
FONT_CONTRACT = ("OFL-1.1", "upstream-rounded-mplus-derived-project-font", "Rounded M+ Project Authors")
KIND_CONTRACTS = {
    "audio": PROJECT_GENERATED_CONTRACT,
    "entity": PROJECT_GENERATED_CONTRACT,
    "item": PROJECT_GENERATED_CONTRACT,
    "ui": PROJECT_GENERATED_CONTRACT,
    "compass": PROJECT_GENERATED_CONTRACT,
    "block": PROJECT_GENERATED_CONTRACT,
    "font": FONT_CONTRACT,
}
GENERATOR_TIMEOUT_SECONDS = 300
RESOURCE_PATH_RE = re.compile(r"^[a-z0-9_./-]+$")
GENERATOR_RE = re.compile(r"^scripts/generate_[a-z0-9_]+\.py$")
FONT_HARFBUZZ_IMPORT = "from fontTools.ttLib.tables.otBase import USE_HARFBUZZ_REPACKER"
FONT_HARFBUZZ_GUARD = "font.cfg[USE_HARFBUZZ_REPACKER] = False"
FAKE_UHARFBUZZ = """
import os


class RepackerError(Exception):
    pass


def _mark_called():
    sentinel = os.environ.get("UNDERSTORY_FAKE_UHARFBUZZ_SENTINEL")
    if sentinel:
        with open(sentinel, "w", encoding="utf-8") as file:
            file.write("called\\n")


def repack(*args, **kwargs):
    _mark_called()
    return b"fake-harfbuzz-repacker-output"


def serialize_with_tag(*args, **kwargs):
    _mark_called()
    return b"fake-harfbuzz-repacker-output"
"""


def validate_font_harfbuzz_guard(entry: dict, repo_root: Path) -> list[str]:
    if entry.get("kind") != "font":
        return []
    generator = entry.get("generator")
    if not isinstance(generator, str):
        return []
    path = repo_root / generator
    if not path.is_file():
        return []
    source = path.read_text(encoding="utf-8")
    if "fontTools" not in source:
        return []
    missing = []
    if FONT_HARFBUZZ_IMPORT not in source:
        missing.append("canonical import")
    if FONT_HARFBUZZ_GUARD not in source:
        missing.append("font.cfgによる無効化")
    if missing:
        return [f"{entry.get('id')}: font generatorにHarfBuzz repacker無効化の{'/'.join(missing)}がありません"]
    return []


def fake_harfbuzz_env(fake_dir: Path, sentinel: Path) -> dict[str, str]:
    fake_dir.mkdir(parents=True, exist_ok=True)
    (fake_dir / "uharfbuzz.py").write_text(FAKE_UHARFBUZZ, encoding="utf-8")
    env = os.environ.copy()
    existing = env.get("PYTHONPATH")
    env["PYTHONPATH"] = str(fake_dir) + ((os.pathsep + existing) if existing else "")
    env["UNDERSTORY_FAKE_UHARFBUZZ_SENTINEL"] = str(sentinel)
    return env


def valid_output_for_kind(kind: str, output: str) -> bool:
    if kind == "audio":
        return output.startswith("sounds/") and output.endswith(".ogg")
    if kind == "entity":
        return (
            output.startswith("geo/entity/") and output.endswith(".geo.json")
        ) or (
            output.startswith("textures/entity/") and output.endswith(".png")
        )
    if kind == "item":
        return output.startswith("textures/item/") and output.endswith(".png")
    if kind == "block":
        return output.startswith("textures/block/") and output.endswith(".png")
    if kind == "ui":
        return output.startswith("textures/gui/") and output.endswith(".png")
    if kind == "compass":
        return (
            re.fullmatch(r"textures/item/affinity_compass_\d{2}\.png", output) is not None
        ) or (
            re.fullmatch(r"models/item/(edge_compass|affinity_compass(?:_\d{2})?)\.json", output) is not None
        )
    if kind == "font":
        return output.startswith("font/") and output.endswith(".ttf")
    return False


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
    entries = data.get("entries")
    if not isinstance(entries, list) or not entries:
        violations.append("entriesは1件以上のlistである必要があります")
        return violations

    seen_ids: set[str] = set()
    seen_outputs: dict[str, str] = {}
    registered_inputs: set[str] = set()
    for index, entry in enumerate(entries):
        label = f"entries[{index}]"
        if not isinstance(entry, dict):
            violations.append(f"{label}はobjectである必要があります")
            continue
        missing = ENTRY_KEYS - set(entry)
        extra = set(entry) - ENTRY_KEYS
        if missing:
            violations.append(f"{label}に必須keyがありません: {sorted(missing)}")
        if extra:
            violations.append(f"{label}に未知keyがあります: {sorted(extra)}")
        entry_id = entry.get("id")
        if not isinstance(entry_id, str) or not entry_id:
            violations.append(f"{label}.idは空でない文字列である必要があります")
        elif entry_id in seen_ids:
            violations.append(f"{entry_id}: idが重複しています")
        else:
            seen_ids.add(entry_id)
        generator = entry.get("generator")
        if not isinstance(generator, str) or not GENERATOR_RE.fullmatch(generator):
            violations.append(f"{label}.generatorはscripts/generate_*.py形式である必要があります")
        elif not (repo_root / generator).is_file():
            violations.append(f"{label}.generatorが存在しません: {generator}")
        inputs = entry.get("inputs")
        if not isinstance(inputs, list):
            violations.append(f"{label}.inputsはlistである必要があります")
        else:
            if inputs != sorted(inputs):
                violations.append(f"{label}.inputsはsort済みである必要があります")
            seen_inputs: set[str] = set()
            for input_path in inputs:
                if not isinstance(input_path, str) or not input_path:
                    violations.append(f"{label}.inputsに空でない文字列以外があります")
                    continue
                parts = input_path.split("/")
                if input_path.startswith("/") or "\\" in input_path or any(part in {"", ".", ".."} for part in parts):
                    violations.append(f"{label}.inputsのpathが不正です: {input_path}")
                    continue
                if not input_path.startswith(INPUT_PREFIX):
                    violations.append(f"{label}.inputsは{INPUT_PREFIX}配下である必要があります: {input_path}")
                elif not RESOURCE_PATH_RE.fullmatch(input_path):
                    violations.append(f"{label}.inputsのpath文字が不正です: {input_path}")
                if input_path in seen_inputs:
                    violations.append(f"{label}.inputs内で重複しています: {input_path}")
                seen_inputs.add(input_path)
                registered_inputs.add(input_path)
                if not (repo_root / input_path).is_file():
                    violations.append(f"{label}.inputsが存在しません: {input_path}")
        if entry.get("kind") not in KINDS:
            violations.append(f"{label}.kindが不正です: {entry.get('kind')}")
        expected_contract = KIND_CONTRACTS.get(str(entry.get("kind")))
        if expected_contract is not None:
            expected_license, expected_provenance, expected_author = expected_contract
            if entry.get("license") != expected_license:
                violations.append(f"{label}.licenseは{expected_license}である必要があります")
            if entry.get("provenance") != expected_provenance:
                violations.append(f"{label}.provenanceは{expected_provenance}である必要があります")
            if entry.get("author") != expected_author:
                violations.append(f"{label}.authorは{expected_author}である必要があります")
        violations.extend(validate_font_harfbuzz_guard(entry, repo_root))
        if not isinstance(entry.get("rights_note"), str) or not entry.get("rights_note"):
            violations.append(f"{label}.rights_noteは空でない文字列である必要があります")
        outputs = entry.get("outputs")
        if not isinstance(outputs, list) or not outputs:
            violations.append(f"{label}.outputsは1件以上のlistである必要があります")
            continue
        if outputs != sorted(outputs):
            violations.append(f"{label}.outputsはsort済みである必要があります")
        local_seen: set[str] = set()
        for output in outputs:
            if not isinstance(output, str) or not output:
                violations.append(f"{label}.outputsに空でない文字列以外があります")
                continue
            parts = output.split("/")
            if output.startswith("/") or "\\" in output or any(part in {"", ".", ".."} for part in parts):
                violations.append(f"{label}.outputsのpathが不正です: {output}")
            elif not RESOURCE_PATH_RE.fullmatch(output):
                violations.append(f"{label}.outputsがMinecraft resource pathとして不正です: {output}")
            if not valid_output_for_kind(str(entry.get("kind")), output):
                violations.append(f"{label}.outputsがkindに合いません: {output}")
            if output in local_seen:
                violations.append(f"{label}.outputs内で重複しています: {output}")
            local_seen.add(output)
            owner = seen_outputs.get(output)
            if owner is not None:
                violations.append(f"{output}: {owner}と{entry_id}で重複登録されています")
            else:
                seen_outputs[output] = str(entry_id)
    input_root = repo_root / INPUT_PREFIX
    if input_root.is_dir():
        for path in sorted(input_root.rglob("*")):
            if path.is_file():
                rel = str(path.relative_to(repo_root))
                if rel not in registered_inputs:
                    violations.append(f"generator inputがmanifest未登録です: {rel}")
    return violations


def load_manifest(manifest_path: Path = MANIFEST) -> tuple[dict, list[str]]:
    try:
        data = json.loads(manifest_path.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        return {}, [f"manifestを読めません: {exc}"]
    return data, validate_manifest_data(data)


def check_current_assets(data: dict) -> list[str]:
    violations: list[str] = []
    asset_root = ROOT / str(data.get("asset_root", ASSET_ROOT_REL))
    for entry in data.get("entries", []):
        for output in entry.get("outputs", []):
            path = asset_root / output
            if not path.is_file():
                violations.append(f"{entry['id']}: manifest登録assetがありません: {output}")
                continue
            if entry["kind"] == "audio":
                try:
                    validate_ogg_bytes(path.read_bytes(), expected_serial=1)
                except ValueError as exc:
                    violations.append(f"{output}: {exc}")
    return violations


def compare_generated_output(entry: dict, generated_root: Path, asset_root: Path) -> list[str]:
    violations: list[str] = []
    generated = sorted(str(path.relative_to(generated_root)) for path in generated_root.rglob("*") if path.is_file())
    expected = sorted(entry["outputs"])
    missing = sorted(set(expected) - set(generated))
    extra = sorted(set(generated) - set(expected))
    if missing:
        violations.append(f"{entry['id']}: generator出力がmanifestへ足りません: {missing}")
    if extra:
        violations.append(f"{entry['id']}: generator出力がmanifest未登録です: {extra}")
    for output in sorted(set(expected) & set(generated)):
        generated_path = generated_root / output
        production_path = asset_root / output
        if not production_path.is_file():
            violations.append(f"{entry['id']}: production assetがありません: {output}")
        elif generated_path.read_bytes() != production_path.read_bytes():
            violations.append(f"{entry['id']}: 再生成結果がproduction assetと一致しません: {output}")
    return violations


def verify_regeneration(data: dict) -> list[str]:
    violations: list[str] = []
    asset_root = ROOT / str(data.get("asset_root", ASSET_ROOT_REL))
    for entry in data.get("entries", []):
        with tempfile.TemporaryDirectory(prefix="asset-regen-") as temp:
            temp_root = Path(temp)
            output_root = temp_root / "out"
            output_root.mkdir()
            env = None
            fake_harfbuzz_sentinel = temp_root / "fake-uharfbuzz-called"
            if entry.get("kind") == "font":
                env = fake_harfbuzz_env(temp_root / "fake-uharfbuzz", fake_harfbuzz_sentinel)
            command = [sys.executable, str(ROOT / entry["generator"]), "--output-root", str(output_root)]
            try:
                result = subprocess.run(
                    command,
                    cwd=ROOT,
                    env=env,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                    timeout=GENERATOR_TIMEOUT_SECONDS,
                )
            except subprocess.TimeoutExpired:
                violations.append(f"{entry['id']}: generatorが{GENERATOR_TIMEOUT_SECONDS}秒で終了しませんでした")
                continue
            if result.returncode != 0:
                violations.append(f"{entry['id']}: generatorが失敗しました: {result.stderr.strip()}")
                continue
            if fake_harfbuzz_sentinel.is_file():
                violations.append(f"{entry['id']}: HarfBuzz repacker無効化後もfake uharfbuzz serializerが呼ばれました")
            violations.extend(compare_generated_output(entry, output_root, asset_root))
    return violations


def _fixture_page(serial: int, body: bytes) -> bytes:
    header = bytearray(27)
    header[0:4] = b"OggS"
    header[4] = 0
    header[14:18] = serial.to_bytes(4, "little")
    header[26] = 1
    page = bytes(header) + bytes([len(body)]) + body
    without_crc = bytearray(page)
    without_crc[22:26] = b"\0" * 4
    crc = ogg_crc32(without_crc)
    return page[:22] + crc.to_bytes(4, "little") + page[26:]


def selftest() -> int:
    failures: list[str] = []
    try:
        compile(FAKE_UHARFBUZZ, "uharfbuzz.py", "exec")
    except SyntaxError as exc:
        failures.append(f"fake uharfbuzz fixtureがPythonとして不正です: {exc}")
    with tempfile.TemporaryDirectory() as temp:
        fixture_root = Path(temp)
        (fixture_root / "scripts").mkdir()
        guarded_generator = FONT_HARFBUZZ_IMPORT + "\n# fake\n" + FONT_HARFBUZZ_GUARD + "\n"
        (fixture_root / "scripts/generate_fake.py").write_text(guarded_generator)
        valid = {
            "schema_version": 1,
            "asset_root": ASSET_ROOT_REL,
            "entries": [{
                "id": "fake",
                "generator": "scripts/generate_fake.py",
                "inputs": [],
                "kind": "audio",
                "license": LICENSE,
                "provenance": PROVENANCE,
                "author": AUTHOR,
                "rights_note": "fixture",
                "outputs": ["sounds/a.ogg"],
            }],
        }
        if validate_manifest_data(valid, fixture_root):
            failures.append("valid fixtureがrejectされました")
        unknown_top_level = json.loads(json.dumps(valid))
        unknown_top_level["unexpected"] = True
        if not any("top-levelに未知key" in row for row in validate_manifest_data(unknown_top_level, fixture_root)):
            failures.append("top-levelの未知keyを検出できません")
        duplicate = json.loads(json.dumps(valid))
        duplicate["entries"].append(dict(duplicate["entries"][0], id="fake2"))
        if not any("重複登録" in row for row in validate_manifest_data(duplicate, fixture_root)):
            failures.append("entry間の出力重複を検出できません")
        traversal = json.loads(json.dumps(valid))
        traversal["entries"][0]["outputs"] = ["../evil.ogg"]
        if not any("pathが不正" in row for row in validate_manifest_data(traversal, fixture_root)):
            failures.append("path traversalを検出できません")
        unsorted = json.loads(json.dumps(valid))
        unsorted["entries"][0]["outputs"] = ["sounds/b.ogg", "sounds/a.ogg"]
        if not any("sort済み" in row for row in validate_manifest_data(unsorted, fixture_root)):
            failures.append("未sort outputsを検出できません")
        wrong_kind_path = json.loads(json.dumps(valid))
        wrong_kind_path["entries"][0]["outputs"] = ["textures/item/a.png"]
        if not any("kindに合いません" in row for row in validate_manifest_data(wrong_kind_path, fixture_root)):
            failures.append("kindに合わない出力pathを検出できません")
        valid_block = json.loads(json.dumps(valid))
        valid_block["entries"][0]["kind"] = "block"
        valid_block["entries"][0]["outputs"] = ["textures/block/a.png"]
        if validate_manifest_data(valid_block, fixture_root):
            failures.append("validなblock fixtureがrejectされました")
        item_with_block_output = json.loads(json.dumps(valid))
        item_with_block_output["entries"][0]["kind"] = "item"
        item_with_block_output["entries"][0]["outputs"] = ["textures/block/a.png"]
        if not any("kindに合いません" in row for row in validate_manifest_data(item_with_block_output, fixture_root)):
            failures.append("item entryへのblock出力混在を検出できません")
        double_slash = json.loads(json.dumps(valid))
        double_slash["entries"][0]["outputs"] = ["sounds//a.ogg"]
        if not any("pathが不正" in row for row in validate_manifest_data(double_slash, fixture_root)):
            failures.append("非正規なpathを検出できません")
        uppercase = json.loads(json.dumps(valid))
        uppercase["entries"][0]["outputs"] = ["sounds/A.ogg"]
        if not any("resource pathとして不正" in row for row in validate_manifest_data(uppercase, fixture_root)):
            failures.append("大文字resource pathを検出できません")
        bad_generator = json.loads(json.dumps(valid))
        bad_generator["entries"][0]["generator"] = "scripts/generate_../fake.py"
        if not any("scripts/generate_*.py形式" in row for row in validate_manifest_data(bad_generator, fixture_root)):
            failures.append("不正なgenerator pathを検出できません")
        wrong_author = json.loads(json.dumps(valid))
        wrong_author["entries"][0]["author"] = "external-unknown"
        if not any("authorは" in row for row in validate_manifest_data(wrong_author, fixture_root)):
            failures.append("不正なauthorを検出できません")
        valid_font = json.loads(json.dumps(valid))
        valid_font["entries"][0].update({
            "kind": "font",
            "license": FONT_CONTRACT[0],
            "provenance": FONT_CONTRACT[1],
            "author": FONT_CONTRACT[2],
            "outputs": ["font/body.ttf"],
        })
        if validate_manifest_data(valid_font, fixture_root):
            failures.append("validなfont fixtureがrejectされました")
        (fixture_root / "scripts/generate_fake.py").write_text("# fake\nimport fontTools\n")
        if not any("HarfBuzz repacker無効化" in row for row in validate_manifest_data(valid_font, fixture_root)):
            failures.append("font generatorのHarfBuzz guard欠落を検出できません")
        (fixture_root / "scripts/generate_fake.py").write_text(guarded_generator)
        wrong_font_license = json.loads(json.dumps(valid_font))
        wrong_font_license["entries"][0]["license"] = LICENSE
        if not any("licenseはOFL-1.1" in row for row in validate_manifest_data(wrong_font_license, fixture_root)):
            failures.append("fontのproject-generated licenseを検出できません")
        font_with_resource_output = json.loads(json.dumps(valid_font))
        font_with_resource_output["entries"][0]["outputs"] = ["font/body.json"]
        if not any("kindに合いません" in row for row in validate_manifest_data(font_with_resource_output, fixture_root)):
            failures.append("font entryへの非ttf出力混在を検出できません")
        bad_input = json.loads(json.dumps(valid))
        bad_input["entries"][0]["inputs"] = ["scripts/generate_fake.py"]
        if not any("inputsはwork/assets/generator_inputs/配下" in row for row in validate_manifest_data(bad_input, fixture_root)):
            failures.append("不正なinput pathを検出できません")
        orphan_input = fixture_root / INPUT_PREFIX / "orphan.json"
        orphan_input.parent.mkdir(parents=True)
        orphan_input.write_text("{}\n")
        if not any("manifest未登録" in row for row in validate_manifest_data(valid, fixture_root)):
            failures.append("manifest未登録のgenerator inputを検出できません")
        orphan_input.unlink()

        entry = valid["entries"][0]
        generated_root = fixture_root / "generated"
        asset_root = fixture_root / "assets"
        generated_root.mkdir()
        asset_root.mkdir()
        (generated_root / "sounds").mkdir(parents=True)
        (asset_root / "sounds").mkdir(parents=True)
        (generated_root / "sounds/a.ogg").write_bytes(b"new")
        (asset_root / "sounds/a.ogg").write_bytes(b"old")
        if not any("一致しません" in row for row in compare_generated_output(entry, generated_root, asset_root)):
            failures.append("byte差分を検出できません")
        (asset_root / "sounds/a.ogg").write_bytes(b"new")
        if compare_generated_output(entry, generated_root, asset_root):
            failures.append("一致fixtureがbyte差分として誤検出されました")
        (generated_root / "sounds/extra.ogg").write_bytes(b"extra")
        extra_violations = compare_generated_output(entry, generated_root, asset_root)
        if not any("manifest未登録" in row for row in extra_violations):
            failures.append("manifest未登録の生成物を検出できません")
        (generated_root / "sounds/extra.ogg").unlink()
        (generated_root / "sounds/a.ogg").unlink()
        missing_violations = compare_generated_output(entry, generated_root, asset_root)
        if not any("generator出力がmanifestへ足りません" in row for row in missing_violations):
            failures.append("generator出力不足を検出できません")

    page = _fixture_page(99, b"abc")
    normalized = normalize_ogg_bytes(page)
    try:
        validate_ogg_bytes(normalized, expected_serial=1)
    except ValueError as exc:
        failures.append(f"normalized Oggがvalidateを通りません: {exc}")
    try:
        validate_ogg_bytes(page, expected_serial=1)
        failures.append("serial不一致を検出できません")
    except ValueError:
        pass
    if normalized == page:
        failures.append("serial正規化が効いていません")
    if len(normalized) != len(page):
        failures.append("serial正規化でOgg byte長が変わりました")
    else:
        for index, (before, after) in enumerate(zip(page, normalized)):
            in_serial = 14 <= index < 18
            in_crc = 22 <= index < 26
            if before != after and not in_serial and not in_crc:
                failures.append(f"serial/CRC以外のbyteが変わりました: {index}")
                break
    invalid = bytearray(page)
    invalid[-1] ^= 0xFF
    try:
        validate_ogg_bytes(bytes(invalid))
        failures.append("不正CRCを検出できません")
    except ValueError:
        pass

    if failures:
        for failure in failures:
            print(f"selftest FAIL: {failure}", file=sys.stderr)
        return 1
    print("asset provenance selftest PASS")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("check", "verify-regeneration", "selftest"))
    args = parser.parse_args()
    if args.mode == "selftest":
        return selftest()
    data, violations = load_manifest()
    if not violations:
        violations.extend(check_current_assets(data))
    if args.mode == "verify-regeneration" and not violations:
        violations.extend(verify_regeneration(data))
    if violations:
        for violation in violations:
            print(f"asset provenance violation: {violation}", file=sys.stderr)
        return 1
    print(f"asset provenance {args.mode} PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
