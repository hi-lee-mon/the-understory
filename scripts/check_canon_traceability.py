#!/usr/bin/env python3
"""正典トレーサビリティlint（HG-0109a・監査問題08）。

正典（docs/52の実文台帳）のTX-IDと、実装JSON（lore_pages）のcanon_idを突合し、
- canon-missing-impl: 正典にあるのに実装がない
- impl-missing-canon: 実装にあるのにcanon_idがない
- impl-canon-unknown: canon_idが正典に存在しない
- text-mismatch: 正典本文と実装テキストが一致しない
を検出する。第1章スコープ（TX-00/TX-01）をlint対象とし、GRF（落書き=看板）・NOMI/SER（語り=コード）は
v1では対象外——既知の隙間として表へ記録する（書物系だけ先に閉じる）。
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
# 検証用override rootは正典対象外
LINT_SCOPES = ("TX-00-", "TX-01-")
# v1で書物lintの対象とする正典種別。GRF（環境文字）・NOMI/SER（語り）・WR（幻想文字）は実装形が看板/コードで別系統。
BOOK_TYPES = {"書物", "紙片", "レコード", "フレーバー"}
# lore_pagesに載らない正典IDの実装場所を手動で登録する正本（自転車棚ではなく実装済みの事実の台帳）。
# key: TX-ID, value: 実装場所の説明。ここにあるIDはcanon-missing-implの対象から外れる。
MANUAL_IMPL_REGISTRY = {
    "TX-01-F07": "結末綴じの器——blank_final_page機構（chapter01_schemaのfinal_page/結末ライフサイクル）で実装",
}

# 正典の叙述を根拠に持つが正典台帳の独立行ではない実装（impl-extra）。canon_idは付けず、
# impl-missing-canonの対象から外す。各項目に根拠を書く——根拠なしのextraは認めない。
IMPL_EXTRA_REGISTRY = {
    # 翁が何百枚も書く木の葉の手紙（TX-01-F03の叙述「何百枚も、同じ文です」の環境実装）。
    # 拾得物としての独立TX行は正典にない——量産される環境の写しは台帳行でなく叙述の具現と判断。
    "chapter01_letter_scrap.json": "TX-01-F03叙述の環境具現（何百枚もの木の葉の手紙）——独立台帳行なし",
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
        entries[txid] = {"title": cells[1] if len(cells) > 1 else "", "type": cells[2] if len(cells) > 2 else "", "text": text}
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

    for txid, row in canon.items():
        if txid in MANUAL_IMPL_REGISTRY:
            continue
        if row["type"] not in BOOK_TYPES:
            continue
        if txid not in canon_by_id:
            failures.append(f"canon-missing-impl: {txid}（{row['title']}）の実装がない")

    if "--report" in sys.argv:
        print(f"canon entries (scope): {len(canon)}")
        print(f"impl files: {len(impl)}")
        print(f"mapped: {len(canon_by_id)}")
        unmapped_canon = [t for t in canon if t not in canon_by_id and t not in MANUAL_IMPL_REGISTRY]
        print(f"unmapped canon (all types): {len(unmapped_canon)}: {unmapped_canon[:12]}")

    for divergence in divergences:
        print(f"  known divergence: {divergence}")
    if failures:
        print(f"canon traceability lint FAILED: {len(failures)}件", file=sys.stderr)
        for failure in failures:
            print(f"  {failure}", file=sys.stderr)
        return 1
    print(f"canon traceability lint passed: canon={len(canon)} impl={len(impl)} mapped={len(canon_by_id)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
