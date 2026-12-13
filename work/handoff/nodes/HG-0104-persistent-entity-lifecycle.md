---
{
  "id": "HG-0104",
  "title": "永続実体とhidden chunkの共通基盤",
  "type": "implementation",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "住人・拾得物・看板などの冪等化を個別修正ではなく、配置台帳+visible/hidden両対応の共通基盤へ寄せる",
  "priority": 40,
  "refs": [
    "work/scrum/review_checklist.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0103"
    },
    {
      "rel": "next",
      "target": "HG-0105"
    }
  ]
}
---

# 永続実体とhidden chunkの共通基盤

## 要点

監査問題04。hidden chunkの実体がvisible entity storageへ入らず、住人・拾得表示・看板で重複やmissing誤判定が再発した。個別修正ではなく共通の実体再構成サービスが必要。

## 推奨する最初のPR分割

1. 配置レコードと実体識別子の共通表現
2. visible/hidden両方を意識した実体監査API
3. 住人・拾得物・環境看板への適用
4. 再起動・overworld往復・検証ticket有無の回帰
