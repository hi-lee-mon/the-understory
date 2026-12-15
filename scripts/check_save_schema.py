#!/usr/bin/env python3
"""保存データschema棚卸しの静的lintとMarkdown生成。"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST_PATH = ROOT / "work" / "schema" / "save_schema_inventory.json"
DOC_PATH = ROOT / "docs" / "77_save_schema_inventory.md"
JAVA_ROOT = ROOT / "mod" / "src" / "main" / "java" / "com" / "understory"
ATTACHMENTS_PATH = JAVA_ROOT / "attachment" / "UnderstoryAttachments.java"

SCHEMA_VERSION_RE = re.compile(r"CURRENT_SCHEMA_VERSION\s*=\s*(\d+)")
REGISTER_RE = re.compile(
    r'public static final Supplier<AttachmentType<(.+?)>>\s+\w+\s*=\s*ATTACHMENTS\.register\(\s*"([^"]+)".*?\.build\(\)\);',
    re.DOTALL,
)


def rel(path: Path) -> str:
    return path.relative_to(ROOT).as_posix()


def load_manifest() -> tuple[dict, list[str]]:
    errors: list[str] = []
    try:
        manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    except Exception as exc:
        return {}, [f"{rel(MANIFEST_PATH)}: JSONを読めません: {exc}"]

    if manifest.get("manifest_version") != 1:
        errors.append(f"{rel(MANIFEST_PATH)}: manifest_version は1である必要があります")
    if "operational_notes" in manifest:
        notes = manifest.get("operational_notes")
        if not isinstance(notes, list) or any(not isinstance(note, str) or not note for note in notes):
            errors.append(f"{rel(MANIFEST_PATH)}: operational_notes は空でない文字列の配列である必要があります")
    required_fields = {
        "saved_data": {"class_name", "path", "data_name", "layer", "schema_version", "migration_status", "responsibility"},
        "attachments": {"key", "type", "layer", "schema_version", "schema_storage", "sync", "copy_on_death", "migration_status", "responsibility"},
    }
    for section, key_field in (("saved_data", "class_name"), ("attachments", "key")):
        rows = manifest.get(section)
        if not isinstance(rows, list):
            errors.append(f"{rel(MANIFEST_PATH)}: {section} は配列である必要があります")
            continue
        seen: set[str] = set()
        for index, row in enumerate(rows):
            if not isinstance(row, dict):
                errors.append(f"{rel(MANIFEST_PATH)}: {section}[{index}] はobjectである必要があります")
                continue
            missing = sorted(required_fields[section] - set(row))
            if missing:
                errors.append(f"{rel(MANIFEST_PATH)}: {section}[{index}] に必須field {missing} がありません")
            key = row.get(key_field)
            if not isinstance(key, str) or not key:
                errors.append(f"{rel(MANIFEST_PATH)}: {section}[{index}].{key_field} が必要です")
                continue
            if key in seen:
                errors.append(f"{rel(MANIFEST_PATH)}: {section}.{key} が重複しています")
            seen.add(key)
    return manifest, errors


def method_body(text: str, pattern: str) -> str:
    match = re.search(pattern, text)
    if match is None:
        return ""
    opening = text.find("{", match.end() - 1)
    if opening < 0:
        return ""
    depth = 0
    for index in range(opening, len(text)):
        char = text[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                return text[opening:index + 1]
    return ""


def scan_saved_data() -> dict[str, dict]:
    rows: dict[str, dict] = {}
    for path in sorted(JAVA_ROOT.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        if "extends SavedData" not in text:
            continue
        version_match = SCHEMA_VERSION_RE.search(text)
        load_body = method_body(text, r"public\s+static\s+\w+\s+load\(\s*CompoundTag\s+tag")
        save_body = method_body(text, r"public\s+CompoundTag\s+save\(\s*CompoundTag\s+tag")
        helper_reads_root_schema = False
        for helper in re.finditer(r"static\s+int\s+(\w+)\s*\(\s*CompoundTag\s+tag", text):
            helper_body = method_body(text[helper.start():], r"static\s+int\s+" + re.escape(helper.group(1)) + r"\s*\(\s*CompoundTag\s+tag")
            if ('tag.getInt("schema_version")' in helper_body or 'tag.contains("schema_version")' in helper_body) and helper.group(1) + "(" in load_body:
                helper_reads_root_schema = True
        rows[path.stem] = {
            "path": rel(path),
            "version": int(version_match.group(1)) if version_match else None,
            "writes_schema": 'tag.putInt("schema_version"' in save_body,
            "reads_schema": 'tag.getInt("schema_version")' in load_body or 'tag.contains("schema_version")' in load_body or helper_reads_root_schema,
        }
    return rows


def scan_attachments() -> dict[str, dict]:
    text = ATTACHMENTS_PATH.read_text(encoding="utf-8")
    rows: dict[str, dict] = {}
    for match in REGISTER_RE.finditer(text):
        key = match.group(2)
        block = match.group(0)
        type_name = re.sub(r"\s+", "", match.group(1))
        rows[key] = {
            "raw": type_name in {"net.minecraft.nbt.CompoundTag", "CompoundTag"},
            "copy_on_death": ".copyOnDeath()" in block,
            "synced": ".sync(" in block,
            "uses_record_serializer": re.search(r"\.serialize\(\s*\w+\.SERIALIZER\s*\)", block) is not None,
        }
    return rows


def schema_text(value) -> str:
    return "なし" if value is None else str(value)


def generate_markdown(manifest: dict, saved_scan: dict[str, dict], attachment_scan: dict[str, dict]) -> str:
    lines = [
        "# 77. 保存データschema棚卸し",
        "",
        "<!-- GENERATED FILE: python3 scripts/check_save_schema.py generate -->",
        "",
        "正本は `work/schema/save_schema_inventory.json`。このMarkdownは生成ビューなので直接編集しない。",
        "schema_versionは保存データ容器ごとの版であり、プロジェクト全体で同じ番号へ揃えるものではない。追加フィールドは旧データで既定値へ読み替え、破壊的変更は同版の移行手続きを用意する（ADR-0007）。",
        "",
        f"最終更新: {manifest.get('updated', '')}",
        "",
        "## SavedData",
        "",
        "| class | data name | layer | schema | status | 責務 |",
        "|---|---|---|---:|---|---|",
    ]
    for row in sorted(manifest["saved_data"], key=lambda item: item["class_name"]):
        lines.append(
            "| `{}` | `{}` | {} | {} | {} | {} |".format(
                row["class_name"],
                row.get("data_name", ""),
                row.get("layer", ""),
                schema_text(row.get("schema_version")),
                row.get("migration_status", ""),
                row.get("responsibility", ""),
            )
        )
    lines.extend([
        "",
        "## Player attachments",
        "",
        "| key | type | schema | storage | sync | copyOnDeath | status | 責務 |",
        "|---|---|---:|---|---|---|---|---|",
    ])
    for row in sorted(manifest["attachments"], key=lambda item: item["key"]):
        lines.append(
            "| `{}` | {} | {} | {} | {} | {} | {} | {} |".format(
                row["key"],
                row.get("type", ""),
                schema_text(row.get("schema_version")),
                row.get("schema_storage", ""),
                row.get("sync", ""),
                str(row.get("copy_on_death", "")).lower(),
                row.get("migration_status", ""),
                row.get("responsibility", ""),
            )
        )
    lines.extend([
        "",
        "## raw attachment例外の扱い",
        "",
        "`raw_typed_record_pending` は型付きrecord化が未完了の例外である。新規raw attachmentを増やさない。やむを得ず追加する場合は、先に個別Issueで型付きrecord化計画を作り、`raw_exception_reason` に期限付きの理由を書く。",
        "",
    ])
    operational_notes = manifest.get("operational_notes")
    if isinstance(operational_notes, list) and operational_notes:
        lines.extend([
            "## 運用メモ",
            "",
        ])
        lines.extend(f"- {note}" for note in operational_notes if isinstance(note, str))
        lines.append("")
    lines.extend([
        "## 静的スキャン結果",
        "",
        f"- SavedData検出数: {len(saved_scan)}",
        f"- attachment検出数: {len(attachment_scan)}",
        "",
    ])
    return "\n".join(lines)


def validate(manifest: dict, saved_scan: dict[str, dict], attachment_scan: dict[str, dict]) -> list[str]:
    errors: list[str] = []
    saved_rows = {
        row["class_name"]: row
        for row in manifest.get("saved_data", [])
        if isinstance(row, dict) and isinstance(row.get("class_name"), str) and row.get("class_name")
    }
    attachment_rows = {
        row["key"]: row
        for row in manifest.get("attachments", [])
        if isinstance(row, dict) and isinstance(row.get("key"), str) and row.get("key")
    }

    for class_name in sorted(set(saved_scan) - set(saved_rows)):
        errors.append(f"{saved_scan[class_name]['path']}: SavedData `{class_name}` が棚卸しmanifestへ未登録です")
    for class_name in sorted(set(saved_rows) - set(saved_scan)):
        errors.append(f"{rel(MANIFEST_PATH)}: SavedData `{class_name}` の登録がありますがソースへ見つかりません")

    for class_name, scan in sorted(saved_scan.items()):
        row = saved_rows.get(class_name)
        if row is None:
            continue
        expected_path = row.get("path")
        if expected_path != scan["path"]:
            errors.append(f"{rel(MANIFEST_PATH)}: {class_name}.path は `{scan['path']}` である必要があります")
        if scan["version"] is None:
            errors.append(f"{scan['path']}: CURRENT_SCHEMA_VERSION がありません")
        elif row.get("schema_version") != scan["version"]:
            errors.append(f"{scan['path']}: CURRENT_SCHEMA_VERSION={scan['version']} とmanifestのschema_version={row.get('schema_version')} が一致しません")
        if not scan["writes_schema"]:
            errors.append(f"{scan['path']}: save時に schema_version を書いていません")
        if not scan["reads_schema"]:
            errors.append(f"{scan['path']}: load時に schema_version を読んでいません")

    for key in sorted(set(attachment_scan) - set(attachment_rows)):
        errors.append(f"{rel(ATTACHMENTS_PATH)}: attachment `{key}` が棚卸しmanifestへ未登録です")
    for key in sorted(set(attachment_rows) - set(attachment_scan)):
        errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` の登録がありますがソースへ見つかりません")

    for key, scan in sorted(attachment_scan.items()):
        row = attachment_rows.get(key)
        if row is None:
            continue
        if scan["raw"]:
            if not str(row.get("schema_storage", "")).startswith(("raw_", "unversioned_raw")):
                errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` はraw CompoundTagなのでschema_storageをraw系にしてください")
            if row.get("migration_status") != "raw_typed_record_pending":
                errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` のraw例外は migration_status=raw_typed_record_pending である必要があります")
            if not row.get("raw_exception_reason"):
                errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` のraw例外理由がありません")
        elif row.get("schema_storage") not in {"typed_codec", "typed_nbt_serializer"}:
            errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` はtypedなのでschema_storageをtyped_codecまたはtyped_nbt_serializerにしてください")
        else:
            type_name = row.get("type")
            type_files = list(JAVA_ROOT.rglob(f"{type_name}.java")) if isinstance(type_name, str) else []
            if len(type_files) != 1:
                errors.append(f"{rel(MANIFEST_PATH)}: typed attachment `{key}` の型 `{type_name}` を一意に解決できません")
            else:
                type_text = type_files[0].read_text(encoding="utf-8")
                version_match = SCHEMA_VERSION_RE.search(type_text)
                if version_match is None:
                    errors.append(f"{rel(type_files[0])}: typed attachment `{key}` にCURRENT_SCHEMA_VERSIONがありません")
                elif int(version_match.group(1)) != row.get("schema_version"):
                    errors.append(f"{rel(type_files[0])}: typed attachment `{key}` のschema_versionがmanifestと一致しません")
        if row.get("schema_storage") == "typed_nbt_serializer" and not scan["uses_record_serializer"]:
            errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` はtyped_nbt_serializerですがソースがrecord SERIALIZERを使っていません")
        if row.get("schema_storage") == "typed_codec" and scan["uses_record_serializer"]:
            errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` はtyped_codecですがソースはrecord SERIALIZERを使っています")
        if bool(row.get("copy_on_death")) != scan["copy_on_death"]:
            errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` copy_on_death がソースと一致しません")
        manifest_sync = row.get("sync")
        if scan["synced"] and manifest_sync in (None, "none"):
            errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` は同期コードがありますがsync=noneです")
        if not scan["synced"] and manifest_sync not in (None, "none"):
            errors.append(f"{rel(MANIFEST_PATH)}: attachment `{key}` は同期コードがありませんがsync={manifest_sync}です")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("check", "generate", "validate"))
    args = parser.parse_args()

    manifest, errors = load_manifest()
    saved_scan = scan_saved_data() if JAVA_ROOT.exists() else {}
    attachment_scan = scan_attachments() if ATTACHMENTS_PATH.exists() else {}
    if manifest:
        errors.extend(validate(manifest, saved_scan, attachment_scan))

    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        return 1

    if args.command == "validate":
        print(f"save schema validation passed: {len(saved_scan)} SavedData, {len(attachment_scan)} attachments")
        return 0

    markdown = generate_markdown(manifest, saved_scan, attachment_scan)
    if args.command == "generate":
        DOC_PATH.write_text(markdown, encoding="utf-8")
        print(f"generated {rel(DOC_PATH)}")
        return 0

    if not DOC_PATH.exists():
        print(f"ERROR: {rel(DOC_PATH)} がありません。`python3 scripts/check_save_schema.py generate` を実行してください")
        return 1
    if DOC_PATH.read_text(encoding="utf-8") != markdown:
        print(f"ERROR: {rel(DOC_PATH)} がmanifestとずれています。`python3 scripts/check_save_schema.py generate` を実行してください")
        return 1
    print(f"save schema check passed: {len(saved_scan)} SavedData, {len(attachment_scan)} attachments")
    return 0


if __name__ == "__main__":
    sys.exit(main())
