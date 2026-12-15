---
{
  "id": "HG-0305",
  "title": "handoff node先頭クイックリード",
  "type": "workflow",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "全node先頭に現在有効な前提・残リスク・次の行動を固定し、必要分だけ読めるようにする",
  "priority": 11,
  "issues": [
    278
  ],
  "prs": [],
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
- handoff graph v1はnode分割済みだが、本文先頭の項目名と順序が揃っていない。
- 必要な分だけ読むには、全nodeで前提・残リスク・次行動を固定する必要がある。

## 残リスク
- 全node移行で定型文だけを入れると、形は揃っても実際の前提が嘘になる。
- validationを厳しくしすぎるとarchiveや完了nodeの更新コストが上がる。

## 次の行動
- schema v2・validator・brief command・selftestを実装し、全nodeへ現行状態に合う3項目を入れてfast gateへ組み込む。

## 要点

schema v1ではノード分割と生成ビューはできたが、本文の項目名・順序は自由だった。schema v2では、タイトル直後に `現在有効な前提` / `残リスク` / `次の行動` を固定し、詳細を読む前に再開判断へ必要な情報だけを見られるようにする。

## 実装範囲

- `scripts/handoff_graph.py` のvalidateで3項目の存在・順序・空項目・箇条書き以外をfailにする。
- `brief` commandでfrontmatter要約と3項目だけを表示する。
- selftestをfast gateへ組み込み、悪例が落ちることを固定する。
- 全nodeへ現行状態に合う3項目を入れる。
