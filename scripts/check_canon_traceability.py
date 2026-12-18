#!/usr/bin/env python3
"""正典トレーサビリティlint（HG-0109a・監査問題08）。

正典（docs/52の実文台帳）のTX-IDと、実装JSON（lore_pages）のcanon_idを突合し、
- canon-missing-impl: 正典にあるのに実装がない
- impl-missing-canon: 実装にあるのにcanon_idがない
- impl-canon-unknown: canon_idが正典に存在しない
- text-mismatch: 正典本文と実装テキストが一致しない
を検出する。第1章スコープ（TX-00/TX-01）をlint対象とする。
v1の実装対象は lore_pages（書物系）と placements のうちTX-ID接頭辞を持つもの（GRF環境文字・
CIP拾得物・F/REC配置——配置はファイル名がcanon IDを背負う）。

v2（Issue #317/#343）では語り系行（語り/ノミ/セリフ/図鑑）を行単位でカバーする。
canon本文から発話行を抽出し、本番Java（verifyパッケージを除く）とresources JSONの
正規化済み本文から部分一致を探す。検証コードの期待値だけに存在する行は実装とみなさない——
本番コードに無い行は「テストがあっても未実装」として報告する。予告語りのvariants表
（→NN行のノミ語り・声の断片）も同じ方式で検査する。
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CANON_DOC = ROOT / "docs" / "52_lore_fragments.md"
LORE_DIRS = [
    ROOT / "mod/src/main/resources/data/understory/understory_content/lore_pages",
]
PLACEMENT_DIR = ROOT / "mod/src/main/resources/data/understory/understory_content/placements"
# 検証用override rootは正典対象外
LINT_SCOPES = ("TX-00-", "TX-01-", "TX-02-", "TX-VIL-SER")
# v1で書物lint（lore_pages）の対象とする正典種別。
BOOK_TYPES = {"書物", "紙片", "レコード", "フレーバー"}
# placements（配置JSON）で実装される正典種別の接頭辞。落書き=環境文字、拾得物=salvage object。
PLACEMENT_TYPE_PREFIXES = ("落書き", "拾得物")
# lore_pagesでもplacementsでもカバーしない種別（語り・台詞=コード実装、図鑑=編纂機構）。
# lint v2では行単位の実装突合を行う——対応表の状態は行カバー結果から計算する。
# フレーバーは2系統の実装形を持つ——lore page型（TX-01-FLV系）は書物突合が自動で効き、
# アイテム説明文型（TX-00-FLV01——OriginData.flavor）は配置JSONのflavor本文がhaystackへ乗る。
# いずれも行単位走査でカバーできるため走査対象へ含める。
KNOWN_UNCOVERED_PREFIXES = ("語り", "ノミ", "セリフ", "図鑑", "フレーバー", "住人セリフ")
# 語り系行のうち実装がないことが確定している行。行頭一致で登録し、lintは報告するがfailにしない。
# 機構自体が未設計・未実装の行はlint PRで黙って作らない——個別Issueで設計する honesty 機構。
KNOWN_UNCOVERED_LINES = {
}
# TX-ID単位で丸ごと未実装が確定している行。スポーン自体の不存在・別機構・将来章所属など、
# 行ごとの理由ではなく構造的な未実装はこちらへ登録する（行単位台帳を30件並べるより正直な台帳）。
KNOWN_UNCOVERED_IDS = {
    "TX-VIL-SER04": "灯台守は救出対象が将来章の存在——第1章スコープ外（救出後に接続）",
    "TX-VIL-SER05": "祭囃子は第3章の救出対象——将来章スコープ",
    "TX-VIL-SER06": "鍛冶師は第4章の救出対象——将来章スコープ",
    "TX-VIL-SER07": "歌姫は救出対象が将来章の存在——将来章スコープ",
    "TX-VIL-SER11": "原案の守の村出現スポーン（「拾う」結末後）が未実装（Issue #354で追跡）",
    "TX-02-F11": "boss貨物室のP3揭示はC2-05の開封/boss実装で供給する",
    "TX-02-SER01": "灯台守救出直後の会話はC2-05/C2-06の救出実装で供給する",
    "TX-02-SER02": "救出後の村手紙屋はC2-06以降の村生活実装で供給する",
    "TX-02-NOMI01": "救出後の語りはC2-06以降の救出実装で供給する",
    "TX-02-NOMI02": "章クリア時の予告頁はC2-06の結末実装で供給する",
    "TX-02-NOMI03": "戻り郵便区画での語りはC2-06以降の語り実装で供給する",
    "TX-02-FLV02": "素材アイテムの代表flavor表示はC2-09の仕上げで供給する",
    "TX-02-END00": "結末綴じ画面の項名はC2-06の結末実装で供給する",
}
# lore_pagesに載らない正典IDの実装場所を手動で登録する正本（自転車棚ではなく実装済みの事実の台帳）。
# key: TX-ID, value: 実装場所の説明。ここにあるIDはcanon-missing-implの対象から外れる。
MANUAL_IMPL_REGISTRY = {
    "TX-01-F07": "結末綴じの器——blank_final_page機構（chapter01_schemaのfinal_page/結末ライフサイクル）で実装",
    "TX-02-LET01": "守の家の滞留便——tx02_let01_king_letter環境文字で実装",
}

# 正典の叙述を根拠に持つが正典台帳の独立行ではない実装（impl-extra）。canon_idは付けず、
# impl-missing-canonの対象から外す。各項目に根拠を書く——根拠なしのextraは認めない。
IMPL_EXTRA_REGISTRY = {
    # 翁が何百枚も書く木の葉の手紙（TX-01-F03の叙述「何百枚も、同じ文です」の環境実装）。
    # 拾得物としての独立TX行は正典にない——量産される環境の写しは台帳行でなく叙述の具現と判断。
    "chapter01_letter_scrap.json": "TX-01-F03叙述の環境具現（何百枚もの木の葉の手紙）——独立台帳行なし",
}

# 正典にあるのに実装がないことが判明している行。lintは報告するがfailにしない——
# 未実装コンテンツの追加はlint PRのスコープ外のため、個別Issueで追跡する honesty 機構。
KNOWN_CANON_GAPS = {
    "TX-02-F11": "boss貨物室のP3揭示はC2-05の開封/boss実装で供給する",
}

# 本文が正典と一致しないが既知として追跡するもの。lintは報告するがfailにしない。
# 解消は個別Issueで行う——lint PRで黙ってゲーム内文章を書き換えないための honesty 機構。
KNOWN_DIVERGENCES = {}

PAGE_MARKER = re.compile(r"【頁\d+】")
TX_ROW = re.compile(r"^\|\s*(TX-[0-9A-Z]+-[A-Z0-9a-z]+)\s*\|")


def normalize_text(text):
    text = PAGE_MARKER.sub("", text)
    return re.sub(r"\s+", "", text)


def extract_canon():
    """docs/52の実文台帳からTX行を抽出する。returns {txid: {title, type, text}}"""
    entries = {}
    for line in CANON_DOC.read_text(encoding="utf-8").splitlines():
        m = TX_ROW.match(line)
        if not m:
            continue
        txid = m.group(1)
        if not txid.startswith(LINT_SCOPES):
            continue
        cells = [c.strip() for c in line.split("|")[1:-1]]
        # 表ごとに列構造が違うため、本文列は【頁N】マーカーを持つ列で特定する。
        text = ""
        for cell in cells[1:]:
            if "【頁" in cell:
                text = cell
                break
        # 頁マーカーがない行（序章落書き・TX-00-NOMI01等）——docs/52の実文台帳は TX-ID/題名/種別/書き手/本文/読了時間/注記
        # の列順で、本文はindex 4に入る。種別が既知の配置・書物・語り系のときだけfallbackする（他表の誤拾いを防ぐ）。
        if not text and len(cells) > 4 and cells[2].startswith(PLACEMENT_TYPE_PREFIXES + tuple(BOOK_TYPES) + KNOWN_UNCOVERED_PREFIXES):
            text = cells[4]
        entries[txid] = {"title": cells[1] if len(cells) > 1 else "", "type": cells[2] if len(cells) > 2 else "", "text": text}
    return entries


PLACEMENT_TX = re.compile(r"^tx(\d+)_([a-z]+?)(\d+[a-z]?)(?:_.*)?\.json$")


def canon_id_from_placement_name(name):
    """tx00_grf02_do_not_lose_bin.json -> TX-00-GRF02 / tx01_grf01a.json -> TX-01-GRF01a"""
    m = PLACEMENT_TX.match(name)
    if not m:
        return None
    chapter, kind, number = m.groups()
    return f"TX-{chapter}-{kind.upper()}{number}"


def extract_placements():
    """placements配下のTX接頭辞JSONを走査する。returns {filename: {canon_id, type, text, lore_page_id, path}}"""
    entries = {}
    for path in sorted(PLACEMENT_DIR.rglob("*.json")):
        canon_id = canon_id_from_placement_name(path.name)
        if canon_id is None:
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        entries[path.name] = {
            "canon_id": canon_id,
            "type": data.get("type", ""),
            "text": data.get("text", ""),
            "lore_page_id": data.get("lore_page_id"),
            "path": str(path.relative_to(ROOT)),
        }
    return entries


def extract_implementation():
    """lore_pages/*.jsonを走査する。returns {filename: {canon_id, title, text, pages}}"""
    entries = {}
    for directory in LORE_DIRS:
        for path in sorted(directory.glob("*.json")):
            data = json.loads(path.read_text(encoding="utf-8"))
            page_data = data.get("page_data", {})
            pages = page_data.get("pages") or ([page_data["body"]] if page_data.get("body") else [])
            entries[path.name] = {
                "canon_id": data.get("canon_id"),
                "title": page_data.get("title", ""),
                "text": "".join(pages),
                "pages": pages,
                "path": str(path.relative_to(ROOT)),
            }
    return entries


HIDDEN_LORE_MARKER = re.compile(r"【隠しロア——[^】]+】")


def split_hidden_lore(text):
    """canon本文から隠しロア節を分離する。returns (書物本文側, 隠しロア本文)。

    隠しロアは環境文字（刻印等）として実装される別枠で、書物の頁には入らない（TX-01-F10の型）。
    書物比較からは除き、実装内の存在は別途haystackで検査する。マーカー以降はセル末尾までを
    隠しロア本文とみなす——スコープ内で複数節を持つ行はない。
    """
    match = HIDDEN_LORE_MARKER.search(text)
    if not match:
        return text, ""
    return text[:match.start()], text[match.end():].strip()


QUOTE_SEGMENT = re.compile(r"「([^」]+)」")
STAGE_DIRECTION = re.compile(r"（[^）]*）")
PREVIEW_VARIANT_ROW = re.compile(r"^\|\s*→(\d+)（")


def extract_narrative_lines(text):
    """canon本文セルから発話行を抽出する（語り/ノミ/セリフ/図鑑用）。

    - 全角括弧の舞台指示を除く（（近づく者を見て）等は実装対象の文ではない）
    - 【頁N】マーカーで頁へ分割する
    - 「...」引用があれば引用片を、なければ残り本文自体を行とする
    """
    stripped = STAGE_DIRECTION.sub("", text)
    lines = []
    for chunk in PAGE_MARKER.split(stripped):
        chunk = chunk.strip()
        if not chunk:
            continue
        quotes = QUOTE_SEGMENT.findall(chunk)
        if quotes:
            lines.extend(quotes)
        else:
            lines.append(chunk)
    return lines


def extract_preview_variants():
    """docs/52のvariants表（| →NN（条件） | ノミの語り | 声の断片 | ...）を抽出する。
    returns {章番号str: {narrator, voice}}——声の断片が非テキスト演出（→05）の行はvoice空になる。"""
    variants = {}
    for line in CANON_DOC.read_text(encoding="utf-8").splitlines():
        m = PREVIEW_VARIANT_ROW.match(line)
        if not m:
            continue
        cells = [c.strip() for c in line.split("|")[1:-1]]
        narrator = cells[1] if len(cells) > 1 else ""
        voice_cell = cells[2] if len(cells) > 2 else ""
        voice_match = QUOTE_SEGMENT.search(voice_cell)
        variants[m.group(1)] = {
            "narrator": narrator,
            "voice": voice_match.group(1) if voice_match else "",
        }
    return variants


def scan_production_haystack():
    """本番実装の正規化済み本文（java production + resources json）を返す。

    verifyパッケージは除く——検証の期待値にだけ存在する行を実装済みと誤認しないため。
    空白・引用符・加算記号を除くので、Javaの文字列連接をまたいでも部分一致する。
    長い日本語行の偶発的一致は実質起きない——lint用途の意図的に寛容な正規化。
    """
    parts = []
    for path in sorted((ROOT / "mod/src/main/java").rglob("*.java")):
        if "/verify/" in str(path):
            continue
        parts.append(path.read_text(encoding="utf-8"))
    for path in sorted((ROOT / "mod/src/main/resources").rglob("*.json")):
        parts.append(path.read_text(encoding="utf-8"))
    blob = re.sub(r"\s+", "", "\n".join(parts))
    return blob.replace('"', "").replace("+", "")


def normalize_line(line):
    return re.sub(r"\s+", "", line)


def check_narrative_coverage(canon, haystack, failures, gaps):
    """語り系行の実装カバーを検査する。returns {txid: {total, missing, known_missing}}"""
    coverage = {}
    total_extracted = 0
    for txid, row in canon.items():
        if not row["type"].startswith(KNOWN_UNCOVERED_PREFIXES):
            continue
        lines = extract_narrative_lines(row["text"])
        total_extracted += len(lines)
        missing = []
        known_missing = []
        for line in lines:
            needle = normalize_line(line)
            if not needle:
                continue
            if needle in haystack:
                continue
            registered = KNOWN_UNCOVERED_IDS.get(txid) or next(
                (reason for prefix, reason in KNOWN_UNCOVERED_LINES.items() if needle.startswith(normalize_line(prefix))),
                None,
            )
            if registered:
                known_missing.append(f"{needle[:24]}…——{registered}" if len(needle) > 24 else f"{needle}——{registered}")
            else:
                missing.append(needle[:40])
        coverage[txid] = {"total": len(lines), "missing": missing, "known_missing": known_missing}
        for line in missing:
            failures.append(f"narrative-missing-impl: {txid}（{row['title']}）の行が実装に存在しない: {line}")
        for line in known_missing:
            gaps.append(f"narrative-known-gap: {txid}（{row['title']}）: {line}")

    # 予告variants——ノミの語り（方角）と声の断片をpreview_pages実装から探す。
    variants = extract_preview_variants()
    total_extracted += len(variants)
    for target, row in sorted(variants.items()):
        narrator = normalize_line(row["narrator"])
        if narrator and narrator not in haystack:
            failures.append(f"narrative-missing-impl: 予告variants →{target} のノミ語りが実装に存在しない: {narrator[:40]}")
        voice = normalize_line(row["voice"])
        if voice and voice not in haystack:
            failures.append(f"narrative-missing-impl: 予告variants →{target} の声の断片が実装に存在しない: {voice[:40]}")

    # 抽出が壊れると全件素通しでpassしてしまう——件数の下限で空振りを防ぐ。
    # TX-00-NOMI01だけで13以上、全体で20を大きく超えるはず。閾値を下げるときは理由を書く。
    if total_extracted < 20:
        failures.append(f"narrative-extraction-suspicious: 語り行の抽出が{total_extracted}件しかない——抽出器の故障疑い")
    return coverage


def main():
    canon = extract_canon()
    impl = extract_implementation()
    placements = extract_placements()
    failures = []

    canon_by_id = {}
    divergences = []
    hidden_lore_checks = []
    haystack = scan_production_haystack()
    for name, row in impl.items():
        cid = row["canon_id"]
        if cid is None:
            if name in IMPL_EXTRA_REGISTRY:
                continue
            failures.append(f"impl-missing-canon: {name} にcanon_idがない")
            continue
        if cid not in canon:
            failures.append(f"impl-canon-unknown: {name} のcanon_id `{cid}` は正典docs/52に存在しない")
            continue
        if cid in canon_by_id:
            failures.append(f"impl-canon-duplicate: {cid} が {canon_by_id[cid]} と {name} で重複")
        canon_by_id[cid] = name
        # 本文突合——正典は【頁N】マーカーつき、実装は頁配列。空白を正規化して比較する。
        # 隠しロア節は書物の頁に入らない別枠（環境文字）なので、比較からは外して存在だけを別途検査する。
        book_part, hidden_lore = split_hidden_lore(canon[cid]["text"])
        if hidden_lore:
            hidden_lore_checks.append((cid, name, hidden_lore))
        canon_text = normalize_text(book_part)
        impl_text = normalize_text(row["text"])
        if canon_text and impl_text and canon_text != impl_text:
            message = (
                f"text-mismatch: {name}（{cid}）の本文が正典と一致しない\n"
                f"  canon: {canon_text[:80]}\n  impl : {impl_text[:80]}"
            )
            if name in KNOWN_DIVERGENCES:
                divergences.append(message + f"\n  known: {KNOWN_DIVERGENCES[name]}")
            else:
                failures.append(message)

    # 隠しロア——環境文字として実装されるはずの刻印等が本番ソースへ存在するか。
    for cid, name, hidden_lore in hidden_lore_checks:
        if normalize_line(hidden_lore) not in haystack:
            failures.append(f"hidden-lore-missing-impl: {cid}（{name}）の隠しロアが実装に存在しない: {hidden_lore[:40]}")

    # placements（TX接頭辞）——ファイル名がcanon IDを背負う。environment_textは本文突合、
    # lore_page_idを持つ配置は参照先lore pageのcanon_idとの一致を検査する。
    placement_by_canon = {}
    lore_by_page_id = {}
    for name, row in impl.items():
        lore_by_page_id[f"understory:{name.removesuffix('.json')}"] = row
    for name, row in placements.items():
        cid = row["canon_id"]
        if cid not in canon:
            failures.append(f"placement-canon-unknown: {name} の派生canon ID `{cid}` は正典docs/52に存在しない")
            continue
        if cid in placement_by_canon:
            failures.append(f"placement-canon-duplicate: {cid} が {placement_by_canon[cid]} と {name} で重複")
        placement_by_canon[cid] = name
        if row["type"] == "environment_text" and row["text"]:
            canon_text = normalize_text(canon[cid]["text"])
            impl_text = normalize_text(row["text"])
            if canon_text and canon_text != impl_text:
                failures.append(
                    f"text-mismatch: {name}（{cid}）の環境文字が正典と一致しない\n"
                    f"  canon: {canon_text[:80]}\n  impl : {impl_text[:80]}"
                )
        if row["lore_page_id"]:
            lore = lore_by_page_id.get(row["lore_page_id"])
            if lore is None:
                failures.append(f"placement-lore-missing: {name} のlore_page_id `{row['lore_page_id']}` はlore_pagesに存在しない")
            elif lore["canon_id"] and lore["canon_id"] != cid:
                failures.append(
                    f"placement-lore-inconsistent: {name}（{cid}）が指すlore pageのcanon_idは {lore['canon_id']}"
                )

    gaps = []
    narrative_coverage = check_narrative_coverage(canon, haystack, failures, gaps)
    for txid, row in canon.items():
        if txid in MANUAL_IMPL_REGISTRY:
            continue
        missing = None
        if row["type"].startswith(tuple(BOOK_TYPES)):
            # フレーバーはアイテム説明文型の実装形を持ちうる（lore page不要——行単位走査が代替検査になる）。
            if txid not in canon_by_id and not row["type"].startswith("フレーバー"):
                missing = f"canon-missing-impl: {txid}（{row['title']}）の実装がない"
        elif row["type"].startswith(PLACEMENT_TYPE_PREFIXES):
            if txid not in placement_by_canon:
                missing = f"canon-missing-placement: {txid}（{row['title']}）の配置がない"
        if missing:
            if txid in KNOWN_CANON_GAPS:
                gaps.append(missing + f"\n  known: {KNOWN_CANON_GAPS[txid]}")
            else:
                failures.append(missing)

    uncovered = [
        txid for txid, row in canon.items()
        if row["type"].startswith(KNOWN_UNCOVERED_PREFIXES)
        and (narrative_coverage.get(txid, {}).get("missing") or narrative_coverage.get(txid, {}).get("known_missing"))
    ]

    if "--report" in sys.argv:
        print(f"canon entries (scope): {len(canon)}")
        print(f"impl files: {len(impl)} / mapped: {len(canon_by_id)}")
        print(f"placement files (TX): {len(placements)} / mapped: {len(placement_by_canon)}")
        print(f"narrative rows with gaps: {len(uncovered)}: {uncovered}")
        write_traceability_table(canon, canon_by_id, placement_by_canon, impl, placements, narrative_coverage)

    for gap in gaps:
        print(f"  known gap: {gap}")
    for divergence in divergences:
        print(f"  known divergence: {divergence}")
    if failures:
        print(f"canon traceability lint FAILED: {len(failures)}件", file=sys.stderr)
        for failure in failures:
            print(f"  {failure}", file=sys.stderr)
        return 1
    print(
        f"canon traceability lint passed: canon={len(canon)} lore={len(impl)}/{len(canon_by_id)} "
        f"placements={len(placements)}/{len(placement_by_canon)}"
    )
    return 0


TABLE_PATH = ROOT / "work" / "canon" / "traceability_table.md"


def write_traceability_table(canon, canon_by_id, placement_by_canon, impl, placements, narrative_coverage):
    """canon→実装→配置の対応表を生成する。第1章分の現状台帳（HG-0109a受入条件）。"""
    lines = [
        "# 正典トレーサビリティ対応表（第1章スコープ: TX-00/TX-01）",
        "",
        "生成: `python3 scripts/check_canon_traceability.py --report`（HG-0109a）。手編集しない。",
        "",
        "| TX-ID | 題名 | 種別 | lore page | 配置 | 状態 |",
        "| --- | --- | --- | --- | --- | --- |",
    ]
    for txid in sorted(canon):
        row = canon[txid]
        lore = canon_by_id.get(txid, "-")
        placement = placement_by_canon.get(txid, "-")
        if txid in MANUAL_IMPL_REGISTRY:
            status = "手動台帳: " + MANUAL_IMPL_REGISTRY[txid]
        elif txid in KNOWN_CANON_GAPS:
            status = "既知のずれ: " + KNOWN_CANON_GAPS[txid]
        elif txid in narrative_coverage:
            cover = narrative_coverage[txid]
            if cover["missing"]:
                status = f"**語り未実装あり**（{len(cover['missing'])}/{cover['total']}行）"
            elif cover["known_missing"]:
                status = f"語りlint通過・既知の隙間{len(cover['known_missing'])}行（{cover['total'] - len(cover['known_missing'])}行は実装確認）"
            elif cover["total"] == 0:
                status = "機構記述行（抽出可能な行なし——variants表は別途検査）"
            else:
                status = f"語りlint通過（{cover['total']}行すべて実装確認）"
        elif lore != "-" or placement != "-":
            status = "対応あり"
        else:
            status = "**未対応**"
        lines.append(f"| {txid} | {row['title']} | {row['type']} | {lore} | {placement} | {status} |")
    extra = [name for name in impl if impl[name]["canon_id"] is None]
    if extra:
        lines += ["", "## 正典台帳行を持たない実装（impl-extra）", ""]
        for name in sorted(extra):
            reason = IMPL_EXTRA_REGISTRY.get(name, "（未登録——lint fail対象）")
            lines.append(f"- {name}: {reason}")
    TABLE_PATH.parent.mkdir(parents=True, exist_ok=True)
    TABLE_PATH.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"traceability table written: {TABLE_PATH.relative_to(ROOT)}")


if __name__ == "__main__":
    sys.exit(main())
