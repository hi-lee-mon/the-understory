---
{
  "id": "HG-0103",
  "title": "保存・停止・再起動回帰",
  "type": "verification",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "回帰検証が結果行を見て強制終了するだけでなく、正常停止・再起動・再検証を通るようにする",
  "priority": 30,
  "refs": [
    "scripts/run-vs-regression.sh",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0102"
    },
    {
      "rel": "verifies",
      "target": "HG-0102"
    },
    {
      "rel": "next",
      "target": "HG-0104"
    }
  ]
}
---

# 保存・停止・再起動回帰

## 要点

監査問題07。現在の回帰はverification endを見てkillするため、セーブ flushed / shutdown hook / 再起動後の読み込みを弱くしか見ない。

## 推奨する最初のPR分割

1. disposable serverの graceful stop を検証する経路
2. 再起動後に同じVERIFYを再実行するfresh/restart差分
3. hidden chunk絡みの実体確認を再起動後にも行う
