---
{
  "id": "HG-0305",
  "title": "handoff node先頭クイックリード",
  "type": "workflow",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "schema v2とbrief/selftestを導入し、全node先頭から前提・残リスク・次行動だけを読めるようにした",
  "priority": 11,
  "issues": [
    278
  ],
  "prs": [
    279
  ],
  "refs": [
    "work/handoff/SCHEMA.md",
    "scripts/handoff_graph.py",
    "work/handoff/README.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "references",
      "target": "HG-0302"
    },
    {
      "rel": "next",
      "target": "HG-0108"
    }
  ]
}
---
# handoff node先頭クイックリード

## 現在有効な前提
- handoff graph schema v2がmainへ入り、全36 nodeの先頭3項目・`brief`・validation・selftestが有効である。
- fast gateとbuild CIがPASSし、PR #279はマージ済みである。

## 残リスク
- 固定3項目は形式を強制できるが、内容が現行状態へ合っているかは自動判定できない。node更新を怠ると形だけの項目になる。
- validationの厳格化でarchiveや完了nodeの表現を過剰に狭めていないかは運用しながら確認が必要である。

## 次の行動
- 完了済み。今後node追加/状態更新時は3項目を先に更新し、`check`/`selftest`を通す。

## 要点

schema v1ではノード分割と生成ビューはできたが、本文の項目名・順序は自由だった。schema v2では、タイトル直後に `現在有効な前提` / `残リスク` / `次の行動` を固定し、詳細を読む前に再開判断へ必要な情報だけを見られるようにする。

## 実装範囲

- `scripts/handoff_graph.py` のvalidateで3項目の存在・順序・空項目・箇条書き以外をfailにする。
- `brief` commandでfrontmatter要約と3項目だけを表示する。
- selftestをfast gateへ組み込み、悪例が落ちることを固定する。
- 全nodeへ現行状態に合う3項目を入れる。
