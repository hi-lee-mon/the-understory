---
{
  "id": "HG-0380",
  "title": "release evidence workflow run記録",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "release evidenceへGitHub Actions run情報を記録する",
  "priority": 2,
  "issues": [527],
  "prs": [528],
  "refs": [
    ".github/workflows/release-evidence.yml",
    "scripts/release_evidence_common.py",
    "scripts/create_release_evidence.py",
    "scripts/check_release_evidence.py",
    "scripts/check_release_evidence_workflow.py",
    "scripts/create_publication_dry_run.py",
    "scripts/check_publication_dry_run.py",
    "docs/43_release_plan.md",
    "docs/76_security_supply_chain.md",
    "work/audits/release_evidence_workflow_run_527_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0379"
    }
  ]
}
---

# release evidence workflow run記録

## 現在有効な前提

- tag CIはserver/repository/run id/attempt/SHA/refをcreate scriptへ明示envで渡す。
- `WORKFLOW_RUN.txt` がrun URL・run id・attempt・commit SHA・refの機械確認用正本になる。
- local/dev evidenceは `local-no-actions-run` と明示し、signed evidenceでrun情報が無ければfailである。

## 残リスク

- run URLのonline実在確認は公開実施時の確認欄に残る。
- GitHub Actions context自体の正しさはworkflow実行基盤へ依存する。
- manual validation workflowの実走はIssue #523でblockedのままである。

## 次の行動

- 完了済み。参照のみ。実公開runのonline確認はHG-0112の公開実施時確認へ引き継ぐ。

## 要点

artifactがどのtag CI runで作られたかを示せないと、署名済みevidenceとCI実行の対応付けが公開実施時の手作業になる。run URLはworkflow側で文字列を渡すのではなく、id/attemptから正規生成し、machine-readable file・verification・mdの一致をcheckerで確認する。

## 完了条件

- signed evidenceにrun URL・run id・attempt・commit SHA・refを記録する
- local/dev evidenceでrun情報なしを明示する
- artifact checkerとworkflow lintが欠落や矛盾を検出できる
- 公開実施票dry-runがrun情報を消費する
- docs/43/docs/76を更新する
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #527 closeが完了する

## 完了証跡

- actions風envで生成したevidenceが `WORKFLOW_RUN.txt`・`verification.txt`・`release-evidence.md`へ同じrun URLを持つことを確認
- local生成で `local-no-actions-run` を確認
- `python3 scripts/create_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS
- `python3 scripts/create_publication_dry_run.py selftest` PASS
- `python3 scripts/check_publication_dry_run.py check/selftest` PASS
- fast gate PASS（`/tmp/gate527_fast_initial.log`）
- standard gate PASS（`/tmp/gate527_standard_final.log`、OSV direct 0件）
- レビュー修正後fast gate PASS（`/tmp/gate527_fast_reviewfix.log` / `/tmp/gate527_fast_reviewfix2.log`）
- D265をreview checklistへ追加
- risk受入票RV-2026-12-20-36をdocs/42へ記録
- PR #528をmain `05d7d96f1a2d093bc71bc76f7fde11c8a064c755`へmerge
