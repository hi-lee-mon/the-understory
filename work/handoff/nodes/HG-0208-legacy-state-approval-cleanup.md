---
{
  "id": "HG-0208",
  "title": "旧STATEの承認待ち残表記の棚卸し",
  "type": "decision",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "旧STATEに残る再設計方向の承認待ち表記や旧Issueクローズ判断を、現在有効な未決事項と陳腐化した記録へ分ける",
  "priority": 185,
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-9001"
    },
    {
      "rel": "references",
      "target": "HG-0300"
    }
  ]
}
---

# 旧STATEの承認待ち残表記の棚卸し

## 要点

旧STATEには「再設計の方向はユーザー承認待ち」や、既にクローズ済みになったIssueの判断残りが残っていた。2026-12-13時点ではプロジェクト全体が再設計方向に沿って進み、Issue #1/#37/#38もクローズ済みなので、単純に現行未決へ移すと陳腐化した承認待ちが増える。

監査フォローの合間に、旧STATEの未決欄を一度だけ棚卸しし、本当にユーザー判断が必要なものだけを個別ノードへ残す。優先度は低く、現在の構造修正を止めない。
