---
{
  "id": "HG-0101",
  "title": "運用止血",
  "type": "workstream",
  "status": "completed",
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
    178,
    181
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

## 現在有効な前提
- checklist修復・Issue棚卸し・handoff graph最小schema導入は完了済みである。

## 残リスク
- 完了時点の運用前提を現在の最新ルールと混同しないこと。

## 次の行動
- 完了済み。新規作業はなく、履歴として必要なときだけ本文を読む。

## 要点

監査の推奨対応順1。レビューchecklist修復、Issue棚卸し、引き継ぎグラフの最小schema/初期移行が完了した。

## 完了条件

- checklistの本文復元がmainへ入る
- 完了済みIssueと常時Issueが分かれる
- STATE肥大化を止めるgraph schema、検証script、初期ノード、生成ビューが入る
