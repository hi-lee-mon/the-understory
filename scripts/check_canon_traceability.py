#!/usr/bin/env python3
"""正典トレーサビリティlint（HG-0109a・監査問題08）。

正典（docs/52の実文台帳）のTX-IDと、実装JSON（lore_pages）のcanon_idを突合し、
- canon-missing-impl: 正典にあるのに実装がない
- impl-missing-canon: 実装にあるのにcanon_idがない
- impl-canon-unknown: canon_idが正典に存在しない
- text-mismatch: 正典本文と実装テキストが一致しない
を検出する。第1章スコープ（TX-00/TX-01）をlint対象とする。
v1の実装対象は lore_pages（書物系）と placements のうちTX-ID接頭辞を持つもの（GRF環境文字・
CIP拾得物・F/REC配置——配置はファイル名がcanon IDを背負う）。NOMI/SER（語り=コード実装）は
v1では対象外——既知の隙間として対応表へ記録する。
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
LINT_SCOPES = ("TX-00-", "TX-01-")
# v1で書物lint（lore_pages）の対象とする正典種別。
BOOK_TYPES = {"書物", "紙片", "レコード", "フレーバー"}
# placements（配置JSON）で実装される正典種別の接頭辞。落書き=環境文字、拾得物=salvage object。
PLACEMENT_TYPE_PREFIXES = ("落書き", "拾得物")
# lore_pagesでもplacementsでもカバーしない種別（語り・台詞=コード実装、図鑑=編纂機構）。
# Java文字列/コード側の本文突合はlint v1の対象外——対応表では既知の隙間として記録し、精査・lint拡張はIssue #317で追跡する。
KNOWN_UNCOVERED_PREFIXES = ("語り", "ノミ", "セリフ", "図鑑")
# lore_pagesに載らない正典IDの実装場所を手動で登録する正本（自転車棚ではなく実装済みの事実の台帳）。
# key: TX-ID, value: 実装場所の説明。ここにあるIDはcanon-missing-implの対象から外れる。
MANUAL_IMPL_REGISTRY = {
    "TX-01-F07": "結末綴じの器——blank_final_page機構（chapter01_schemaのfinal_page/結末ライフサイクル）で実装",
    # 導入語りはNomiService.javaの文字列リテラルで実装済みを確認（「拾い人が来た」「捨てられたものが流れ着く場所」等）。
    # 本文の完全一致突合はコード側lint拡張（Issue #317）で行う。
    "TX-00-NOMI01": "導入語り——nomi/NomiService.javaの台詞リテラルで実装",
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
    # 窪地の「届かなかった物」7品のアイテム説明文。アイテム自体が未実装——Issue #316で追跡。
    "TX-00-FLV01": "窪地の届かなかった物7品のフレーバー（アイテム説明文）が未実装（Issue #316で追跡）",
}

# 本文が正典と一致しないが既知として追跡するもの。lintは報告するがfailにしない。
# 解消は個別Issueで行う——lint PRで黙ってゲーム内文章を書き換えないための honesty 機構。
KNOWN_DIVERGENCES = {
    # canonは【頁1】の冒頭に（祠に置かれた絵本の頁）の framingと頁2・隠しロア行を持つが、
    # implは1頁に圧縮されframingなし。写しのずれ——解消はフォローアップIssueで。
    "chapter01_f10.json": "framing括弧と頁分割・隠しロア行のずれ（Issue #315で追跡）",
    # canonは4頁の本文を持つがimplはbody 1行のみ。案内人の招待状の本体実装は別Issueで。
    "prologue_invitation.json": "canon 4頁に対しimplは1行のみ（Issue #315で追跡）",
}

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
        # 頁マーカーがない行（序章落書き等）——docs/52の実文台帳は TX-ID/題名/種別/書き手/本文/読了時間/注記
        # の列順で、本文はindex 4に入る。種別が既知の配置・書物系のときだけfallbackする（他表の誤拾いを防ぐ）。
        if not text and len(cells) > 4 and cells[2].startswith(PLACEMENT_TYPE_PREFIXES + tuple(BOOK_TYPES)):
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


def main():
    canon = extract_canon()
    impl = extract_implementation()
    placements = extract_placements()
    failures = []

    canon_by_id = {}
    divergences = []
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
        canon_text = normalize_text(canon[cid]["text"])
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
    for txid, row in canon.items():
        if txid in MANUAL_IMPL_REGISTRY:
            continue
        missing = None
        if row["type"].startswith(tuple(BOOK_TYPES)):
            if txid not in canon_by_id:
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
        if row["type"].startswith(KNOWN_UNCOVERED_PREFIXES) and txid not in MANUAL_IMPL_REGISTRY
    ]

    if "--report" in sys.argv:
        print(f"canon entries (scope): {len(canon)}")
        print(f"impl files: {len(impl)} / mapped: {len(canon_by_id)}")
        print(f"placement files (TX): {len(placements)} / mapped: {len(placement_by_canon)}")
        print(f"known uncovered types (語り等): {len(uncovered)}: {uncovered}")
        write_traceability_table(canon, canon_by_id, placement_by_canon, impl, placements, uncovered)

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


def write_traceability_table(canon, canon_by_id, placement_by_canon, impl, placements, uncovered):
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
        elif txid in uncovered:
            status = "既知の隙間（語り=コード実装・v1対象外）"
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
