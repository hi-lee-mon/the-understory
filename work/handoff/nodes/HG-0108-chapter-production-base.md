---
{
  "id": "HG-0108",
  "title": "章量産基盤",
  "type": "implementation",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "共通章状態・章schema v2・JSON/generator/lintを作り、第2章をデータ追加中心で作れるようにする",
  "priority": 80,
  "issues": [
    140
  ],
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
      "target": "HG-0107"
    },
    {
      "rel": "blocks",
      "target": "HG-0200"
    },
    {
      "rel": "next",
      "target": "HG-0109"
    }
  ]
}
---

# 章量産基盤

## 要点

監査問題01。現行は `PLAYER_CHAPTER01` など章1前提で、第2章はデータ追加だけでは作れない。章の場所列・進行・結末・救出条件・検証をschema化する。

## 推奨する最初のPR分割

1. 第1章実装の硬直箇所の棚卸し
2. 章schema v2とlint
3. 共通章状態の永続化
4. 第1章の移行
5. 第2章試験データでの端到端検証
