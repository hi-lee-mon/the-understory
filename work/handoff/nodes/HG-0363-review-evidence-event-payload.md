---
{
  "id": "HG-0363",
  "title": "PRレビュー証跡CIのevent payload化",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "pr-review-evidence workflowがPR本文をenvへ置かず、GitHub event payloadから読むようにした",
  "priority": 2,
  "issues": [491],
  "prs": [492],
  "refs": [
    "scripts/check_pr_review_evidence.py",
    ".github/workflows/pr-review-evidence.yml",
    "work/audits/pr_review_evidence_event_payload_491_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0362"
    },
    {
      "rel": "references",
      "target": "HG-0207"
    }
  ]
}
---

# PRレビュー証跡CIのevent payload化

## 現在有効な前提

- `pr-review-evidence` workflowはPR本文をenvへ置かず、`$GITHUB_EVENT_PATH` の `pull_request.body` から読む。
- body欠損は空本文として扱い、standard変更では証跡不足でFAILになる。壊れたevent payloadや読込失敗は日本語FAILになる。
- `${{ github.event.pull_request.body }}` をworkflowへ直接書くとfast gateのworkflow lintがFAILする。
- `--body-file` / `--body-env` は手動fixture用に残るが、CIの正規経路ではない。

## 残リスク

- PR本文へ誤って秘密を書く行為自体は防げない。今回の修正はCIログへ増殖させない縮退である。
- workflow/判定script自体を弱めるPRはCIだけでは完全に止められない。強制線はmain branch protection（HG-0207）である。

## 次の行動

- 完了済み。参照のみ。`pr-review-evidence` workflowへPR本文をenvや式で直接渡さず、event payload経路を維持する。

## 要点

GitHub Actions runnerはstep env値をログへ表示する。Issue #489の初回CIで、PR本文全体がログへ出ることを確認した。本文は同じリポジトリの閲覧者には見えるが、誤って秘密や個人情報を書いた場合にログへ残りやすく、長文でログも読みにくい。

event payloadはpull_request workflowに最初からある入力で、追加のtokenや外部APIを必要としない。そこで本文をenvへ置かず、JSONファイルから読む。これでrunnerがenvを表示しても本文は出ない。

## 完了条件

- workflowが `UNDERSTORY_PR_BODY` と `${{ github.event.pull_request.body }}` を使わない
- Unicode/複数行bodyをevent payloadから読める
- body欠損は空本文、壊れたevent payloadは日本語FAILになる
- workflow lintが本文直接参照とevent path欠落を検出する
- fast/standard gateがPASSする

## 完了証跡

- `python3 scripts/check_pr_review_evidence.py selftest` PASS。
- `python3 scripts/check_pr_review_evidence.py workflow-check` PASS。
- 手動event fixtureでvalid JSON exit 0、壊れたJSON exit 1。
- fast gate PASS（closeout後 `/tmp/gate_fast_review_event_payload_final.log`）。
- standard gate PASS（`/tmp/gate_standard_review_event_payload.log`）。
- PR #492 CIで `review-evidence` PASS、`build` PASS、Devin Review実施済み・指摘0件。merge readiness PASS。
- PR本文markerがworkflowログへ0件であることを確認。
- PR #492を作成した。
- 詳細レビューは `work/audits/pr_review_evidence_event_payload_491_2026-12-20.md`。
