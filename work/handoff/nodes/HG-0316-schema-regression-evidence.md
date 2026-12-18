---
{
  "id": "HG-0316",
  "title": "schema全件回帰証跡のpush解決",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-18",
  "summary": "main pushでもcommit関連PRまたはmerge件名からPR本文を解決し、schema変更の全件回帰証跡を検査する。ContentRegistries.javaも監視対象",
  "priority": 3,
  "issues": [380],
  "prs": [381],
  "refs": [
    "scripts/check_schema_change_regression.sh",
    "scripts/resolve_schema_regression_body.sh",
    ".github/workflows/build-security.yml",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0303"
    }
  ]
}
---

# schema全件回帰証跡のpush解決

## 現在有効な前提
- push時はcommit関連PR APIを先に読み、取れなければmerge/squash件名のPR番号からPR本文を解決する。
- direct pushではHEAD commit messageをfallback証跡にする。`全件回帰実施`がなければfailする。
- `ContentRegistries.java`も全件回帰必須の監視対象である。
- GH_TOKENをcheckout済みPRコードへ渡さないため、認証付き解決はworkflow inlineへ置く。

## 残リスク
- commit関連PR APIと件名の両方からPRを特定できない特殊なpushでは、commit messageへ証跡を書く必要がある。
- PR本文はmutableなので、merge後に証跡行を削除すると後続push検査へ影響する。

## 次の行動
- #380はPR #381で完了。schema変更PRではPR本文へ`全件回帰実施`と結果を記録する。

## 要点

#377のmergeで、PR側では全件回帰済みでもmain pushでは `github.event.pull_request.body` が空になり、build-securityがfailした。修正後はpush時にcommit関連PR APIを使い、rebase/squash/merge commitのいずれでもPR本文を優先解決する。件名からのPR番号抽出はfallbackである。

`ContentRegistries.java`は構造kindなどcontent registry contractの入口なので、監視漏れを修正した。fast gateではwatched regexと本文解決のselftestを実行する。

実装レビューで、GH_TOKENを載せたstepからcheckout済みscriptを実行する初案の欠陥を検出し、認証付き処理をworkflow inlineへ隔離した。この型はE40へ追加済み。
