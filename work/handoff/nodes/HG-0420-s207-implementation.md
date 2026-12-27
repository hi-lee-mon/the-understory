---
{
  "id": "HG-0420",
  "title": "S2-07実装——拾得図鑑/手記の器実装",
  "type": "workstream",
  "status": "pending",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-27",
  "summary": "S2-07設計（docs/75 §3.44）の実装。#173構造/交付/ロック→#174動的節/fallback→#175手記装丁の順",
  "priority": 60,
  "issues": [
    173,
    174,
    175
  ],
  "refs": [
    "docs/75_vertical_slice_implementation_design.md"
  ],
  "links": [
    {
      "rel": "depends_on",
      "target": "HG-0201"
    },
    {
      "rel": "references",
      "target": "HG-0003"
    }
  ]
}
---

# S2-07実装——拾得図鑑/手記の器実装

## 現在有効な前提
- 設計正本はdocs/75 §3.44で、x-high設計ゲートは `COMPLETE`。実装へ着手できる。
- 依存順は #173（構造・交付・ロック基盤）→ #174（動的節・直接着陸・fallback端到端）→ #175（手記装丁）。
- 図鑑アイテムは単一の自前アイテムで、Patchouli導入/未導入の両環境を同じ実体で通す。

## 残リスク
- Patchouliの既読はclientローカルでworld非分離の既知制約がある。実プレイで混乱が出た場合はmixin強化の保留 escalation を検討する。
- locked行の文言はPatchouli翻訳依存で、器内文言への装丁寄せは#175以降の拡張候補である。
- processor/生成scriptで画面に出る文字量の頁内fitは、実clientの画面確認でしか詰められない。

## 次の行動
- Issue #173へ着手する。受入条件の実client画面確認を省略しない。
- Patchouli導入/未導入の両系で検証し、VS-57/58を含む回帰を通す。

## 要点

S2-07の実装追跡ノード。設計は完了済み（HG-0201）。実装中に設計本体へ踏み込む修正が必要になった場合はmainセッションで直さずx-highへ返す。発見した実装bugや検証flakeだけは別Issueへ分けてよい。
