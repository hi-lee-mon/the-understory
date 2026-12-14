---
{
  "id": "HG-0106",
  "title": "永続データ寿命と圧縮",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "次の推奨着手。捨て履歴・配達記録・配置世代などの無制限増加へ、正本を落とさない圧縮/索引/縮退を入れる",
  "priority": 60,
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0105"
    },
    {
      "rel": "next",
      "target": "HG-0107"
    }
  ]
}
---

# 永続データ寿命と圧縮

## 要点

監査問題03。`discardHistory` などが単純追加され、配置や配達記録も増える。終章再会・救出・由来の正本を消さないことが前提。

## 推奨方針

- 正本記録と統計用履歴を分ける
- 統計は集約値へ圧縮する
- 一度きりの由来・再会対象は削除しない
- 容量縮退は正典の景観表現へ影響する場合だけユーザー承認へ上げる
