---
{
  "id": "HG-0105",
  "title": "配置台帳の索引化",
  "type": "implementation",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "配置レコードを走査中心からID/座標/種別索引へ寄せ、章量産で増える配置検索を安定させる",
  "priority": 50,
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
      "target": "HG-0104"
    },
    {
      "rel": "next",
      "target": "HG-0106"
    }
  ]
}
---

# 配置台帳の索引化

## 要点

監査問題05。スプリント仮名の配置系が拡大し、走査や章ごとの特殊分岐が増えている。配置ID・種別・対象次元・チャンクで引ける索引を作る。

## 推奨する最初のPR分割

1. 現行配置レコードの棚卸し
2. 索引付き台帳の保存形式
3. 既存配置の移行
4. 配置数を増やした負荷検証
