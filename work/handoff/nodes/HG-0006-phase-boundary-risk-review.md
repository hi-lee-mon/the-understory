---
{
  "id": "HG-0006",
  "title": "Phase境界のリスク棚卸し",
  "type": "workflow",
  "status": "active",
  "canonicality": "operational",
  "truth": "docs",
  "updated": "2026-12-13",
  "summary": "Phase移行や垂直スライス段境界ではdocs/42を全行棚卸しし、ブロッキング有無と残存リスクをユーザーへ提示する",
  "priority": 6,
  "standing": true,
  "issues": [
    7
  ],
  "refs": [
    "docs/42_risk_register.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0003"
    },
    {
      "rel": "references",
      "target": "HG-0005"
    }
  ]
}
---

# Phase境界のリスク棚卸し

## 要点

旧STATE.mdの「工程9」にあったPhase境界手続きの現行ノード。Phase移行またはdocs/40のマイルストーン境界では、docs/42 §3.3に従って全行棚卸し・残存リスク一覧・前提検証・滞留整理・closed退場を行い、ユーザーへ移行判断材料を出す。

ブロッキング条件は docs/42 側が正本。手続き結果は監視票へ残し、必要な影響だけ引き継ぎノードへ写す。
