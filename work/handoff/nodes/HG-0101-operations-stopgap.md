---
{
  "id": "HG-0101",
  "title": "運用止血",
  "type": "workstream",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "checklist修復・Issue棚卸し・引き継ぎグラフ最小schemaを先に終わらせ、後続作業の土台を整える",
  "priority": 11,
  "issues": [
    177,
    180
  ],
  "prs": [
    178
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
      "rel": "next",
      "target": "HG-0302"
    },
    {
      "rel": "next",
      "target": "HG-0102"
    }
  ]
}
---

# 運用止血

## 要点

監査の推奨対応順1。レビューchecklist修復とIssue棚卸しは完了し、残りは引き継ぎグラフの最小schema/初期移行。

## 完了条件

- checklistの本文復元がmainへ入る
- 完了済みIssueと常時Issueが分かれる
- STATE肥大化を止めるgraph schema、検証script、初期ノード、生成ビューが入る
