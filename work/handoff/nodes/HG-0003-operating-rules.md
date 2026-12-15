---
{
  "id": "HG-0003",
  "title": "開発運用ルール入口",
  "type": "workflow",
  "status": "active",
  "canonicality": "operational",
  "truth": "docs",
  "updated": "2026-12-15",
  "summary": "AGENTS.mdのスクラム運用、レビューchecklist、改善メモ、リスク受入を使う。設計判断は推奨案つきで行う",
  "standing": true,
  "priority": 3,
  "refs": [
    "AGENTS.md",
    "work/scrum/review_checklist.md",
    "work/scrum/improvement_memos.md",
    "docs/42_risk_register.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0001"
    }
  ]
}
---
# 開発運用ルール入口

## 現在有効な前提
- 要件はdocsが正典で、運用は設計→実装チケット→レビュー→実装→実装レビューのスクラム流れに従う。
- ユーザー承認が必要なのは正典変更や方向性変更で、運用改善や実装不足はスクラム内で進める。

## 残リスク
- レビュー子セッションがquotaで起動できない場合、自己レビュー比重が増えて独立レビューが弱まる。
- レビューchecklistを通さないと既知の再発型を見落とす。

## 次の行動
- 各Issueでchecklistを通し、新しい指摘の型が出たらchecklistへ追加する。

## 要点

- 要件は `docs/` が正典。基本的にユーザー確認なしで進めてよいが、正典変更が必要なものは承認要否を明示する。
- 設計→実装チケット→チケットレビュー→実装→実装レビューの流れで進める。
- レビュー最後に `work/scrum/review_checklist.md` を通す。
- Issue完了時は `docs/42` §3.2 のリスク台帳受入を行う。
- 2026-12-12のユーザー確定方針として、全作業で100点ではなく120点・200点の仕事を目指す。

## 詳細の正本

運用ルールの正本は `AGENTS.md`。再発防止の正本は `work/scrum/review_checklist.md`。
