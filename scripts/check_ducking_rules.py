#!/usr/bin/env python3
"""ducking_rules.jsonの静的lint（docs/80 §13）。

SoundEvent IDの実在・cueがMUSICへ混入していないこと・対象が広すぎないことを fast gate で閉じる。
"""
from __future__ import annotations

import json
import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RULES = Path("mod/src/main/resources/assets/understory/audio/ducking_rules.json")
SOUND_EVENTS_JAVA = Path("mod/src/main/java/com/understory/sound/UnderstorySoundEvents.java")
SOUNDS_JSON = Path("mod/src/main/resources/assets/understory/sounds.json")

# 対象は「幕切れ・結末・救出・boss cue・頁綴じなどの重要音」へ限定する（docs/80 §13）。
# mob攻撃音全般・環境床・音楽へ広げないためのfamily境界。
ALLOWED_PREFIXES = ("event.",)
ALLOWED_EXACT = {"ui.page.bind"}
# 列挙運用の上限——これを超える拡大は「広すぎる」とみなす
MAX_TARGETS = 32


def validate(root: Path) -> list[str]:
    errors: list[str] = []
    try:
        data = json.loads((root / RULES).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exception:
        return [f"ducking_rules.jsonを読めません: {exception}"]
    if data.get("schema_version") != 1:
        errors.append("ducking_rules.jsonのschema_versionは1である必要があります")
    targets = data.get("targets")
    if not isinstance(targets, list) or not targets:
        errors.append("ducking_rules.jsonのtargetsが空またはarrayではありません")
        return errors
    if len(targets) > MAX_TARGETS:
        errors.append(f"ducking対象が広すぎます: {len(targets)}件（上限{MAX_TARGETS}）")
    if len(set(targets)) != len(targets):
        errors.append("ducking対象に重複があります")

    try:
        java_text = (root / SOUND_EVENTS_JAVA).read_text(encoding="utf-8")
        sounds = json.loads((root / SOUNDS_JSON).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exception:
        errors.append(f"lint入力を読めません: {exception}")
        return errors
    registered = set(re.findall(r'register\("([^"]+)"\)', java_text))

    for target in targets:
        if not isinstance(target, str):
            errors.append(f"ducking対象が文字列ではありません: {target}")
            continue
        if "*" in target:
            errors.append(f"ducking対象にwildcardは使えません: {target}")
        if not target.startswith("understory:"):
            errors.append(f"ducking対象はunderstory namespaceである必要があります: {target}")
            continue
        sound_id = target[len("understory:"):]
        if sound_id not in registered:
            errors.append(f"ducking対象のSoundEventが未登録です: {target}")
        if sound_id.startswith("music"):
            errors.append(f"音楽をducking対象へ入れてはいけません（duckは音楽へ掛けるもの）: {target}")
        if not sound_id.startswith(ALLOWED_PREFIXES) and sound_id not in ALLOWED_EXACT:
            errors.append(f"ducking対象は重要音family（event.* / ui.page.bind）へ限定します: {target}")
        entry = sounds.get(sound_id)
        if isinstance(entry, dict) and entry.get("category") == "music":
            errors.append(f"ducking対象がMUSIC categoryへ混入しています: {target}")

    # cueがMUSICへ混入していないこと——登録cueのcategoryを statically に検査する
    for sound_id, entry in sorted(sounds.items()):
        if ".cue_" in sound_id and isinstance(entry, dict) and entry.get("category") == "music":
            errors.append(f"cueがMUSIC categoryへ混入しています: {sound_id}")
    return errors


def check() -> int:
    errors = validate(ROOT)
    if errors:
        for error in errors:
            print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print("ducking rules check passed: schema/SoundEvent実在/family限定/MUSIC非混入を確認")
    return 0


def selftest() -> int:
    if validate(ROOT):
        print("selftest failed: 現行repoが正常系を通りません", file=sys.stderr)
        return 1
    base = json.loads((ROOT / RULES).read_text(encoding="utf-8"))

    def expect_failure(mutated: dict, needle: str, label: str) -> bool:
        with tempfile.TemporaryDirectory(prefix="understory-ducking-lint-") as temp:
            copied = Path(temp) / "repo"
            copied.mkdir()
            # symlinkは書き換えが実treeへ貫通する——lint入力3ファイルだけを実体コピーする
            for rel in (SOUND_EVENTS_JAVA, SOUNDS_JSON):
                target = copied / rel
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text((ROOT / rel).read_text(encoding="utf-8"), encoding="utf-8")
            rules_path = copied / RULES
            rules_path.parent.mkdir(parents=True, exist_ok=True)
            rules_path.write_text(json.dumps(mutated, ensure_ascii=False), encoding="utf-8")
            errors = validate(copied)
            if not any(needle in error for error in errors):
                print(f"selftest failed: {label}を検出できません", file=sys.stderr)
                return False
        return True

    bad_wildcard = dict(base, targets=base["targets"] + ["understory:event.moon.cue_*"])
    if not expect_failure(bad_wildcard, "wildcard", "wildcard混入"):
        return 1
    bad_music = dict(base, targets=base["targets"] + ["understory:music.boss.01"])
    if not expect_failure(bad_music, "音楽", "音楽混入"):
        return 1
    bad_unknown = dict(base, targets=base["targets"] + ["understory:event.not.exists"])
    if not expect_failure(bad_unknown, "未登録", "未登録SoundEvent"):
        return 1
    bad_family = dict(base, targets=base["targets"] + ["understory:mob.wolf.howl"])
    if not expect_failure(bad_family, "family", "family外混入"):
        return 1
    print("ducking rules selftest passed: wildcard/音楽混入/未登録/family外を検出できる")
    return 0


def main() -> int:
    if len(sys.argv) > 1 and sys.argv[1] == "selftest":
        return selftest()
    return check()


if __name__ == "__main__":
    sys.exit(main())
