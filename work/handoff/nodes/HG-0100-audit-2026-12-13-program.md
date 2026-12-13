---
{
  "id": "HG-0100",
  "title": "2026-12-13監査フォロー全体",
  "type": "audit",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する",
  "priority": 10,
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "next",
      "target": "HG-0101"
    }
  ]
}
---

# 2026-12-13監査フォロー全体

## 要点

監査レポート `work/audits/2026-12-13_problem_inventory.md` で17件を整理済み。上位5件は次のとおり。

1. 第2章がデータ追加だけでは作れない
2. schema_versionと移行手続きが統一されていない
3. 永続データと配置台帳が無制限に増える
4. 実体ライフサイクルとhidden chunk対策が点封じ
5. 行動・性能・イベントの計測ロガーがない

## 対応原則

- 全部を1つの巨大PRにしない。
- 問題ごと・影響範囲ごとにIssue/PRを分ける。
- 正典変更が必要なものだけユーザー承認要否を明示する。
- 実装不足で済むものは確認を待たず進める。
