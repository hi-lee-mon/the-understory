---
{
  "id": "HG-0302",
  "title": "引き継ぎグラフ導入",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "STATE肥大化を止めるため、ノード正本・生成STATE/INDEX・validate/generate/check scriptを導入する",
  "priority": 11,
  "issues": [
    180
  ],
  "refs": [
    "work/handoff/SCHEMA.md",
    "scripts/handoff_graph.py",
    "docs/30_adr/0011_handoff_graph.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0101"
    },
    {
      "rel": "verifies",
      "target": "HG-0101"
    }
  ],
  "prs": [
    181
  ]
}
---
# 引き継ぎグラフ導入

## 要点

ユーザー提案に基づく運用止血の残件として、ノードを正本にし、STATE.mdを生成ビューへ変える基盤を導入した。過去STATEはHG-9001へ保存し、CIで生成物ずれと構造崩れを検出する。

## 導入後の更新手順

1. `work/handoff/nodes/` のノードを追加/更新
2. `python3 scripts/handoff_graph.py generate`
3. `python3 scripts/handoff_graph.py check`
4. 変更をPRへ入れる
