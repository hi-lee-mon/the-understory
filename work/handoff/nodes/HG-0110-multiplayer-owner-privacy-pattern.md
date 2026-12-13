---
{
  "id": "HG-0110",
  "title": "マルチ所有者限定の型化",
  "type": "implementation",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "所有者限定データ・容器・UIを追加するたびに穴が出ないよう、同期/操作/描画の雛形とlintを作る",
  "priority": 100,
  "refs": [
    "docs/30_adr/0008_multiplayer.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0109"
    },
    {
      "rel": "next",
      "target": "HG-0111"
    }
  ]
}
---

# マルチ所有者限定の型化

## 要点

監査問題14。現行の本人同期は守られているが、新しい容器・UI・操作が増えるたびに漏洩経路が出うる。

## 推奨方針

- owner-only container/menu/payload/renderの雛形を作る
- 他人データ非漏洩テストをVS回帰へ組み込む
- 新規UIのレビュー観点へ必須化する
