---
{
  "id": "HG-0202",
  "title": "ユーザー承認待ちの設計",
  "type": "decision",
  "status": "blocked",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-13",
  "summary": "Issue #39の没mob/没構造設計は要承認27件が残る。承認なしに正典確定や実装へ進めない",
  "priority": 160,
  "issues": [
    39
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0109"
    }
  ]
}
---

# ユーザー承認待ちの設計

## 要点

Issue #39 は設計本体が作られたが、要承認27件の判断が残っている。ユーザー承認がないため、監査フォローとは分けて blocked として保持する。

## 再開条件

ユーザーが要承認へ回答するか、不要と判断してIssueを整理するか。進める場合は推奨案つきで差分を提示する。
