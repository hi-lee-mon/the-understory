#!/usr/bin/env python3
"""音asset・SoundEvent・字幕・権利台帳の整合を静的検査する。

Chapter 2公開に必要な音の参照整合をここで閉じる。
生成物の再現性とprovenance manifestは scripts/check_asset_provenance.py が見る。
"""
from __future__ import annotations

import json
import re
import shutil
import struct
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOUND_EVENTS_JAVA = Path("mod/src/main/java/com/understory/sound/UnderstorySoundEvents.java")
SOUNDS_JSON = Path("mod/src/main/resources/assets/understory/sounds.json")
JA_LANG = Path("mod/src/main/resources/assets/understory/lang/ja_jp.json")
EN_LANG = Path("mod/src/main/resources/assets/understory/lang/en_us.json")
SOUND_DIR = Path("mod/src/main/resources/assets/understory/sounds")
CATALOG = Path("mod/src/main/resources/data/understory/measurement_sound_catalog.json")
LICENSES = Path("LICENSES-AUDIO.md")
AUDIO_DOC = Path("docs/19_audio_direction.md")
GENERATOR = Path("scripts/generate_audio_assets.py")

# MUS-04：cue（拍子）は章を跨ぐ登録のため別リストで正典一致を検査する（docs/19 §3.2.1/§3.3-01/02）
CUE_CANONICAL = [
    "event.moon.cue_open",
    "event.moon.cue_pose",
    "event.wave.cue_open",
    "event.wave.cue_bridge",
    "event.wave.cue_pose",
]

CHAPTER2_CANONICAL = [
    "ambient.wave_harbor.bed",
    "world.whistle.far",
    "world.paper.drift",
    "event.letter.peel",
    "mob.letters.swarm",
    "mob.ship.sail",
    "mob.letter.storm",
    "mob.mailbag.throw",
    "event.letter.final",
]

CATEGORY_TO_SOUNDS_JSON = {
    "MASTER": "master",
    "MUSIC": "music",
    "RECORDS": "record",
    "WEATHER": "weather",
    "BLOCKS": "block",
    "HOSTILE": "hostile",
    "NEUTRAL": "neutral",
    "PLAYERS": "player",
    "AMBIENT": "ambient",
    "VOICE": "voice",
}

ASSET_BY_SOUND_ID = {
    "ambient.wave_harbor.bed": "ambient/wave_harbor_bed.ogg",
    "world.whistle.far": "world/whistle_far.ogg",
    "world.paper.drift": "world/paper_drift.ogg",
    "event.letter.peel": "event/letter_peel.ogg",
    "mob.letters.swarm": "mob/letters_swarm.ogg",
    "mob.ship.sail": "mob/ship_sail.ogg",
    "mob.letter.storm": "mob/letter_storm.ogg",
    "mob.mailbag.throw": "mob/mailbag_throw.ogg",
    "event.letter.final": "event/letter_final.ogg",
    "music.theme.02": "music/theme_02.ogg",
    "event.moon.cue_open": "event/moon_cue_open.ogg",
    "event.moon.cue_pose": "event/moon_cue_pose.ogg",
    "event.wave.cue_open": "event/wave_cue_open.ogg",
    "event.wave.cue_bridge": "event/wave_cue_bridge.ogg",
    "event.wave.cue_pose": "event/wave_cue_pose.ogg",
}


def read_json(path: Path, errors: list[str]):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exception:
        errors.append(f"JSONを読めません: {path}: {exception}")
        return {}


def sound_file_from_name(name: str) -> str | None:
    if not name.startswith("understory:"):
        return None
    return name[len("understory:"):] + ".ogg"


def vorbis_header(path: Path) -> tuple[int, int] | None:
    try:
        data = path.read_bytes()
    except OSError:
        return None
    index = data.find(b"\x01vorbis")
    if index < 0 or index + 16 > len(data):
        return None
    channels = data[index + 11]
    sample_rate = int.from_bytes(data[index + 12:index + 16], "little")
    return channels, sample_rate


def canonical_rows(doc_text: str) -> dict[str, dict[str, str]]:
    rows = {}
    for line in doc_text.splitlines():
        if "`understory." not in line or not line.startswith("|"):
            continue
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        if len(cells) < 11:
            continue
        sound_id = cells[0].strip("`")
        if not sound_id.startswith("understory."):
            continue
        subtitle = re.sub(r"\s*\*\*（新規）\*\*", "", cells[1]).replace("**", "").strip()
        rows[sound_id[len("understory."):]] = {
            "subtitle": subtitle,
            "category": cells[2].strip(),
            "stream": cells[3].strip().lower(),
            "positioning": cells[4].strip().lower(),
        }
    return rows


def generator_wrappers(generator_text: str) -> dict[str, str]:
    return {
        match.group(1): match.group(2)
        for match in re.finditer(r'\("([^"]+\.ogg)",\s*(mono_asset|stereo_asset),', generator_text)
    }


def registered_sound_events(java_text: str) -> set[str]:
    return set(re.findall(r'register\("([^"]+)"\)', java_text))


def ogg_duration_seconds(path: Path) -> float | None:
    """ogg最終pageのgranule positionから実尺（秒）を返す。読めないときNone。"""
    try:
        data = path.read_bytes()
    except OSError:
        return None
    # 末尾からOggSキャプチャを探す——ページは数KBなので末尾64KBで十分
    tail = data[-65536:] if len(data) > 65536 else data
    idx = tail.rfind(b"OggS")
    if idx < 0 or idx + 14 > len(tail):
        # 末尾が欠けたOGG——granule positionを読むだけのbytesが残っていない
        return None
    try:
        granule = struct.unpack_from("<q", tail, idx + 6)[0]
    except struct.error:
        return None
    vorbis_idx = data.find(b"\x01vorbis")
    if vorbis_idx < 0 or vorbis_idx + 16 > len(data):
        return None
    try:
        rate = struct.unpack_from("<I", data, vorbis_idx + 12)[0]
    except struct.error:
        return None
    if rate <= 0 or granule < 0:
        return None
    return granule / rate


def validate(root: Path) -> list[str]:
    errors: list[str] = []
    sounds = read_json(root / SOUNDS_JSON, errors)
    ja = read_json(root / JA_LANG, errors)
    en = read_json(root / EN_LANG, errors)
    catalog = read_json(root / CATALOG, errors)
    try:
        java_text = (root / SOUND_EVENTS_JAVA).read_text(encoding="utf-8")
        licenses_text = (root / LICENSES).read_text(encoding="utf-8")
        doc_text = (root / AUDIO_DOC).read_text(encoding="utf-8")
        generator_text = (root / GENERATOR).read_text(encoding="utf-8")
    except OSError as exception:
        errors.append(f"音asset検査の入力を読めません: {exception}")
        return errors

    registered = registered_sound_events(java_text)
    sound_ids = set(sounds)
    if registered != sound_ids:
        for missing in sorted(registered - sound_ids):
            errors.append(f"SoundEventがsounds.jsonへありません: {missing}")
        for extra in sorted(sound_ids - registered):
            errors.append(f"sounds.jsonだけにあるSoundEventがあります: {extra}")

    catalog_entries = catalog.get("entries", {}) if isinstance(catalog, dict) else {}
    for sound_id in sorted(sound_ids):
        if f"understory:{sound_id}" not in catalog_entries:
            errors.append(f"measurement sound catalogへ未登録です: {sound_id}")

    sound_files: dict[str, str] = {}
    for sound_id, entry in sorted(sounds.items()):
        sounds_list = entry.get("sounds") if isinstance(entry, dict) else None
        if not isinstance(sounds_list, list) or not sounds_list:
            errors.append(f"sounds.json entryにsound fileがありません: {sound_id}")
            continue
        for item in sounds_list:
            name = item.get("name") if isinstance(item, dict) else item if isinstance(item, str) else None
            rel = sound_file_from_name(name or "")
            if rel is None:
                errors.append(f"understory namespaceではない音参照です: {sound_id} -> {name}")
                continue
            sound_files[sound_id] = rel
            if not (root / SOUND_DIR / rel).is_file():
                errors.append(f"音ファイルがありません: {sound_id} -> {rel}")

        if not sound_id.startswith("music"):
            subtitle = entry.get("subtitle") if isinstance(entry, dict) else None
            if not subtitle:
                errors.append(f"音以外のSoundEventに字幕keyがありません: {sound_id}")
            elif subtitle not in ja:
                errors.append(f"ja_jpに字幕がありません: {sound_id} -> {subtitle}")

    ledger_paths = set(re.findall(r"`([^`]+\.ogg)`", licenses_text))
    for path in sorted((root / SOUND_DIR).rglob("*.ogg")):
        rel = path.relative_to(root / SOUND_DIR).as_posix()
        if rel not in ledger_paths:
            errors.append(f"LICENSES-AUDIO.mdへfull pathがありません: {rel}")
    for rel in sorted(ledger_paths):
        if not (root / SOUND_DIR / rel).is_file():
            errors.append(f"LICENSES-AUDIO.mdの音ファイルが存在しません: {rel}")

    canonical = canonical_rows(doc_text)
    wrappers = generator_wrappers(generator_text)
    for sound_id in CHAPTER2_CANONICAL + CUE_CANONICAL:
        row = canonical.get(sound_id)
        if row is None:
            errors.append(f"docs/19正典表へChapter2音がありません: {sound_id}")
            continue
        entry = sounds.get(sound_id)
        if not isinstance(entry, dict):
            errors.append(f"Chapter2音がsounds.jsonへありません: {sound_id}")
            continue
        subtitle_key = entry.get("subtitle")
        if not subtitle_key or ja.get(subtitle_key) != row["subtitle"]:
            errors.append(
                f"字幕名が正典と一致しません: {sound_id} expected={row['subtitle']} actual={ja.get(subtitle_key)}"
            )
        if subtitle_key and subtitle_key not in en:
            errors.append(f"en_usにChapter2音の字幕がありません: {sound_id} -> {subtitle_key}")
        expected_category = CATEGORY_TO_SOUNDS_JSON.get(row["category"])
        if expected_category is None:
            errors.append(f"docs/19 categoryをserialized名へ変換できません: {sound_id} {row['category']}")
        elif entry.get("category") != expected_category:
            errors.append(
                f"categoryが正典と一致しません: {sound_id} expected={expected_category} actual={entry.get('category')}"
            )
        sounds_list = entry.get("sounds", [])
        stream = bool(sounds_list and isinstance(sounds_list[0], dict) and sounds_list[0].get("stream"))
        expected_stream = row["stream"] == "true"
        if stream != expected_stream:
            errors.append(f"stream指定が正典と一致しません: {sound_id} expected={expected_stream} actual={stream}")

        rel = ASSET_BY_SOUND_ID[sound_id]
        expected_channels = 1 if row["positioning"] == "mono" else 2 if row["positioning"] == "stereo" else 0
        wrapper = wrappers.get(rel)
        expected_wrapper = "mono_asset" if expected_channels == 1 else "stereo_asset"
        if wrapper != expected_wrapper:
            errors.append(f"generator wrapperが正典定位と一致しません: {rel} expected={expected_wrapper} actual={wrapper}")
        header = vorbis_header(root / SOUND_DIR / rel)
        if header is None:
            errors.append(f"oggのVorbis headerを読めません: {rel}")
        elif header != (expected_channels, 44100):
            errors.append(f"ogg channel/sampleRateが正典と一致しません: {rel} expected={(expected_channels, 44100)} actual={header}")

    theme = sounds.get("music.theme.02")
    if not isinstance(theme, dict):
        errors.append("music.theme.02がsounds.jsonへありません")
    else:
        theme_sounds = theme.get("sounds", [])
        theme_stream = bool(theme_sounds and isinstance(theme_sounds[0], dict) and theme_sounds[0].get("stream"))
        if theme.get("category") != "music" or not theme_stream or "subtitle" in theme:
            errors.append("music.theme.02はcategory music・stream true・字幕なしである必要があります")
    if wrappers.get("music/theme_02.ogg") != "stereo_asset":
        errors.append("music.theme.02のgenerator wrapperがstereo_assetではありません")
    theme_header = vorbis_header(root / SOUND_DIR / "music/theme_02.ogg")
    if theme_header != (2, 44100):
        errors.append(f"music.theme.02のchannel/sampleRateが不正です: {theme_header}")

    # MUS-01：music track catalog（docs/80 §7.1）のスキーマlint。loaderと同じ規則をstaticに検査する。
    track_dir = root / "mod/src/main/resources/data/understory/music_tracks"
    if not track_dir.is_dir():
        errors.append("music track catalogのディレクトリがありません: data/understory/music_tracks")
    else:
        required = {"amb00", "theme01", "theme02", "village", "boss01", "boss02",
                    "reading_ehon", "reading_shokan", "reading_gikyoku", "reading_nisshi", "reading_aria", "reading_sekkei"}
        found = set()
        for track_file in sorted(track_dir.glob("*.json")):
            found.add(track_file.stem)
            try:
                track = json.loads(track_file.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError) as exception:
                errors.append(f"music track jsonを読めません: {track_file.name}: {exception}")
                continue
            if track.get("schema_version") != 1:
                errors.append(f"music trackのschema_versionが1ではありません: {track_file.name}")
            family = track.get("family")
            if family not in {"EXPLORATION", "BOSS", "READING"}:
                errors.append(f"music trackのfamilyが不正です: {track_file.name} -> {family}")
            volume = track.get("volume")
            if not isinstance(volume, (int, float)) or not 0.0 < float(volume) <= 1.0:
                errors.append(f"music trackのvolumeが(0,1]の外です: {track_file.name} -> {volume}")
            segments = track.get("segments")
            if not isinstance(segments, dict) or not segments:
                errors.append(f"music trackにsegmentsがありません: {track_file.name}")
                continue
            lowered = {str(key).lower(): value for key, value in segments.items()}
            if family == "BOSS":
                loop = lowered.get("loop")
                if not isinstance(loop, dict) or not loop.get("looping"):
                    errors.append(f"BOSS trackはlooping LOOPを必須とします: {track_file.name}")
            if family == "EXPLORATION" and "body" not in lowered:
                errors.append(f"EXPLORATION trackはBODYを必須とします: {track_file.name}")
            if family == "READING" and "loop" not in lowered:
                errors.append(f"READING trackはLOOPを必須とします: {track_file.name}")
            for key, segment in segments.items():
                if str(key).lower() not in {"intro", "loop", "body", "outro"}:
                    errors.append(f"未知のsegment keyです: {track_file.name} -> {key}")
                    continue
                if not isinstance(segment, dict):
                    errors.append(f"segmentがobjectではありません: {track_file.name} -> {key}")
                    continue
                sound = segment.get("sound", "")
                if not isinstance(sound, str) or not sound.startswith("understory:music."):
                    errors.append(f"segment soundはunderstory:music.*である必要があります: {track_file.name} -> {sound}")
                elif sound[len("understory:"):] not in sound_ids:
                    errors.append(f"segment soundがsounds.jsonへありません: {track_file.name} -> {sound}")
                duration = segment.get("duration_ticks")
                if not isinstance(duration, int) or duration <= 0:
                    errors.append(f"segment duration_ticksが正の整数ではありません: {track_file.name} -> {key}")
                elif isinstance(sound, str) and sound.startswith("understory:music."):
                    # OGG実尺とのずれを検査する（docs/80 §7.2）——duration_ticksは実尺×20の±2tick以内。
                    # sound event idとfile pathはsounds.json経由で解決する（music.amb.00 → music/amb_00.ogg）
                    sound_id = sound[len("understory:"):]
                    entry = sounds.get(sound_id) if isinstance(sounds, dict) else None
                    sounds_list = entry.get("sounds") if isinstance(entry, dict) else None
                    name = None
                    if isinstance(sounds_list, list) and sounds_list:
                        item = sounds_list[0]
                        name = item.get("name") if isinstance(item, dict) else item if isinstance(item, str) else None
                    # 楽曲はcategory music・stream true・字幕なし・stereoであること（docs/80 §7.2）。
                    # 候補が複数あるentryは先頭だけでなく全候補を検査する——再生対象になりうるため
                    if isinstance(entry, dict):
                        if entry.get("category") != "music":
                            errors.append(f"catalog参照の楽曲がcategory musicではありません: {sound}")
                        if "subtitle" in entry:
                            errors.append(f"catalog参照の楽曲に字幕を付けてはいけません: {sound}")
                    candidate_names = []
                    if isinstance(sounds_list, list):
                        for item in sounds_list:
                            candidate_names.append(
                                item.get("name") if isinstance(item, dict) else item if isinstance(item, str) else None
                            )
                            item_stream = item.get("stream") if isinstance(item, dict) else None
                            if item_stream is not True:
                                # boolean true厳密——文字列"false"や欠落を通さない
                                errors.append(f"catalog参照の楽曲候補がstream true(boolean)ではありません: {sound}")
                    if not candidate_names:
                        candidate_names.append(name)
                    resolved_any = False
                    for candidate in candidate_names:
                        rel = sound_file_from_name(candidate or "")
                        if rel is None or not (root / SOUND_DIR / rel).is_file():
                            continue
                        resolved_any = True
                        header = vorbis_header(root / SOUND_DIR / rel)
                        if header is not None and header[0] != 2:
                            errors.append(f"catalog参照の楽曲はstereoである必要があります: {sound} channels={header[0]}")
                        seconds = ogg_duration_seconds(root / SOUND_DIR / rel)
                        if seconds is None:
                            errors.append(f"ogg実尺を読めません: {sound}")
                        else:
                            expected = round(seconds * 20)
                            if abs(duration - expected) > 2:
                                errors.append(
                                    f"duration_ticksがogg実尺とずれています: {track_file.name} -> {key} "
                                    f"catalog={duration} actual={expected}"
                                )
                    if not resolved_any:
                        errors.append(f"実尺検査のため音fileを解決できません: {sound}")
        for missing in sorted(required - found):
            errors.append(f"music track catalogに必須trackがありません: {missing}")

    return errors


def check() -> int:
    errors = validate(ROOT)
    if errors:
        for error in errors:
            print(f"FAIL {error}", file=sys.stderr)
        print(f"audio asset check failed errors={len(errors)}", file=sys.stderr)
        return 1
    print("audio asset check passed: registry/sounds/files/subtitles/license/canonical specs are consistent")
    return 0


def selftest() -> int:
    if validate(ROOT):
        print("selftest failed: 現行repoが正常系を通りません", file=sys.stderr)
        return 1
    with tempfile.TemporaryDirectory(prefix="understory-audio-lint-") as temp:
        copied = Path(temp) / "repo"
        copied.mkdir()
        for directory in ("mod", "docs", "scripts"):
            (copied / directory).symlink_to(ROOT / directory, target_is_directory=True)
        broken_license = (ROOT / LICENSES).read_text(encoding="utf-8").replace("`world/paper_drift.ogg`", "`missing/paper_drift.ogg`", 1)
        (copied / LICENSES).write_text(broken_license, encoding="utf-8")
        errors = validate(copied)
        if not any("paper_drift" in error for error in errors):
            print("selftest failed: LICENSES差し替え欠落を検出できません", file=sys.stderr)
            return 1
    print("audio asset selftest passed")
    return 0


def main() -> int:
    if len(sys.argv) > 1 and sys.argv[1] == "selftest":
        return selftest()
    if len(sys.argv) > 1 and sys.argv[1] in {"check", "--check"}:
        return check()
    return check()


if __name__ == "__main__":
    sys.exit(main())
