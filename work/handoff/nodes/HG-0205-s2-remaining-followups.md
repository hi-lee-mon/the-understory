---
{
  "id": "HG-0205",
  "title": "S2残件の設計/実装列",
  "type": "workstream",
  "status": "pending",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-13",
  "summary": "S2-08/09/13とN-DEV-301/N-ECO-301は監査フォロー後に順序再評価する。S2-07とは分けて追跡する",
  "priority": 155,
  "issues": [
    138,
    139,
    157,
    160,
    171
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "depends_on",
      "target": "HG-0101"
    },
    {
      "rel": "references",
      "target": "HG-0201"
    }
  ]
}
---

# S2残件の設計/実装列

## 要点

S2-07以外の残件として、#138（携行品UI）、#139（携行証明/復路フィルタ）、#157（拾得鍛錬台の正典製作手続）、#160（宝箱戦利品）、#171（拠点内装の個別発見と共同UI）がある。

監査の推奨順ではschema・実体・計測・章量産基盤を先に直す。これらを再開するときは、正典変更が必要な設計Issueと実装不足で進められるIssueを分ける。
