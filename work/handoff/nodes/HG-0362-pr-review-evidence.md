---
{
  "id": "HG-0362",
  "title": "PRレビュー証跡のCI確認",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "standard変更PRで独立/実装レビュー記録またはユーザー承認豁免をCIが確認し、空のmarkerでは通さないようにした",
  "priority": 2,
  "issues": [489],
  "prs": [490],
  "refs": [
    "scripts/check_pr_review_evidence.py",
    "scripts/pr_merge_readiness.py",
    ".github/workflows/pr-review-evidence.yml",
    ".github/pull_request_template.md",
    "work/scrum/README.md",
    "work/scrum/impl_guide.md",
    "work/audits/pr_review_evidence_489_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0361"
    },
    {
      "rel": "references",
      "target": "HG-0207"
    }
  ]
}
---

# PRレビュー証跡のCI確認

## 現在有効な前提

- standard変更PRでは、PR本文に `独立レビュー記録` または `実装レビュー記録` の実質、または `レビュー豁免` と `ユーザー承認` の両方が必要である。
- 実質とは、60文字以上で、checklist/review_context/検証/回帰/gate/残リスク/指摘のうち2種類以上を含む記録である。HTMLコメントは証拠に数えない。
- fast-only変更ではレビュー証跡を必須にしない。PR本文editedで重いbuild workflowを再実行しないため、判定は軽い `pr-review-evidence` workflowへ分ける。
- Devin Reviewのskip緑はレビュー証跡にしない。merge readinessも同じ実質判定を使う。

## 残リスク

- workflowや判定script自体を弱めるPRはCIだけでは完全に止められない。強制線にはmain branch protection（HG-0207の所有者操作）が必要である。
- 機械確認は記録の存在と粒度だけで、レビュー内容の正しさまでは証明しない。
- PR本文ではなくコメントへ詳細を書くとworkflowはFAILする。意図的な運用である。

## 次の行動

- 完了済み。参照のみ。standard変更PRではtemplateのレビュー欄へ、実際に確認したchecklist・review_context・検証・残リスクを書く。CI FAIL時は空markerを消すのでなく実質を補う。

## 要点

R-54で、Devin Reviewがquota枯渇のskip緑でもGitHub上はSUCCESSに見えることが分かった。人がdescriptionまで読まないと見落とすため、PR本文へ残したレビュー証跡をCIが確認する。判定は重いbuild workflowから分け、PR本文を直しただけのeditedでは軽く再確認できるようにした。

証跡はmarkerの有無だけでは足りない。空欄・templateコメント・「確認した」だけではレビューしたことにならないので、分量と証拠語の両方を確認する。merge readinessも同じ判定をimportし、ローカル確認とCIで結果がずれないようにした。

## 完了条件

- standard変更で証跡なし・空marker・HTMLコメントだけがFAILになる
- fast-only変更は証跡なしでPASSになる
- 実質的な独立/実装レビュー記録、またはユーザー承認豁免がPASSになる
- PR本文editedでworkflowが再実行されるtriggerがある
- PR templateとscrum docsへ運用が書かれている
- fast/standard gateがPASSする
- PR #490で初回CI確認が通る

## 完了証跡

- `python3 scripts/check_pr_review_evidence.py selftest` PASS。
- `python3 scripts/check_pr_review_evidence.py workflow-check` PASS。
- `python3 scripts/pr_merge_readiness.py --selftest` PASS。
- fast gate PASS（closeout後 `/tmp/gate_fast_pr_review_evidence_closeout.log`）。
- standard gate PASS（`/tmp/gate_standard_pr_review_evidence.log`）。
- PR #490 CIで `review-evidence` PASS、`build` PASS。merge readiness PASS。
- PR #490を作成した。
- 詳細レビューは `work/audits/pr_review_evidence_489_2026-12-20.md`。
