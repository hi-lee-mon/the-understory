# PRレビュー証跡CI確認監査 — Issue #489 / 2026-12-20

対象: R-54発火の追加緩和。Devin Reviewがquota枯渇でskip緑になっても、standard変更PRに実質的なレビュー記録があるかをCIで確認する。

## 設計判断

- 重い `build-security` workflowへ足さず、軽い `pr-review-evidence` workflowを分けた。PR本文を直しただけのeditedイベントで、buildや回帰を無駄に再実行しないためである。
- 判定はPR本文を正本にする。GitHub Reviewやコメントは後続の人が見落としやすく、merge readinessと同じく本文へ残す運用を単純化するためである。
- markerの有無だけでなく、60文字以上かつ `checklist` / `review_context` / `検証` / `回帰` / `gate` / `残リスク` / `指摘` のうち2種類以上を要求する。空のmarkerや「確認した」だけの一行を証跡にしないためである。
- HTMLコメントは証拠から外す。templateの説明文を消し忘れても合格にならないようにするためである。
- `レビュー豁免` と `ユーザー承認` が両方ある場合は通す。ユーザーが明示的に独立レビューを免除した場合まで機械的に止めないためである。
- fast-only変更では証跡を必須にしない。docs/work/handoffだけのcloseout修正で工程を過重にしないためである。
- workflow自体の退化をfast gateで確認する。edited trigger欠落、pull_request_target化、write権限追加、checkout pin外れ、本文のshell直埋めを防ぐためである。

## 実装レビュー記録

- 1回目：marker以降を全部証拠にしていたため、後続の `## 検証` / `## 残リスク` 見出しだけで空のレビュー記録が通りうる欠陥を見つけた。次のMarkdown見出しまでを記録本文として切る判定へ修正した。
- 2回目：`独立レビュー記録` が空でも後の `実装レビュー記録` が実質を持つ場合に誤ってFAILする順序依存を見つけた。両方のmarkerを見て、どれか1つ実質があればPASSへ修正した。
- 3回目：merge readiness側がmarker有無だけを見てCIと判定がずれる点を見つけた。同じ `check_pr_review_evidence.py` の判定を使い、空証跡はmerge readinessでもFAILへ揃えた。
- checklist照合：D134（skip緑混同）・D135（closeout量産）・D230（同一判定集合の二次複写）・E7（CI権限最小化）・E26（否定系fixture）・E31（悪例selftest）を確認した。D230対応としてmerge readinessはロジックを複写せず共通判定をimportする。

## 検証

- `python3 scripts/check_pr_review_evidence.py selftest` PASS
  - fast-onlyは証跡なしでPASS
  - standardは証跡なしでFAIL
  - markerだけ・HTMLコメントだけ・証拠語1種類だけでFAIL
  - 実質的な独立/実装レビュー記録でPASS
  - ユーザー承認豁免でPASS
  - 後続見出しの検証語で空証跡を誤認しないことを確認
  - workflow正常fixture・edited欠落・pull_request_target化を確認
- `python3 scripts/check_pr_review_evidence.py workflow-check` PASS
- `python3 scripts/pr_merge_readiness.py --selftest` PASS。空のmarkerだけではreadyにならないことを追加確認
- 手動fixture: `独立レビュー記録:` はexit 1、checklist/review_context/検証/回帰/gate/残リスクを含む実質文はexit 0
- `python3 scripts/classify_change_risk.py --git-base origin/main` は本変更を `standard` と分類
- fast gate: PASS（`/tmp/gate_fast_pr_review_evidence.log`、closeout後は `/tmp/gate_fast_pr_review_evidence_closeout.log`）
- standard gate: PASS（`/tmp/gate_standard_pr_review_evidence.log`）
- PR #490 CI: `review-evidence` PASS、`build` PASS。`Devin Review`はquota skipのため証跡へ使わない
- `python3 scripts/pr_merge_readiness.py 490`: PASS
- runtime game logic・保存schema・measurement contract・content registryを変更しないため、全件通常回帰・再起動回帰は不要と判断した

## 残リスク

- workflowや判定scriptそのものをPRで弱めれば、CIだけでは悪意ある迂回を完全には防げない。現状は事故防止の仕組みであり、強制線はmain branch protection（HG-0207の所有者操作）が必要である。
- 判定は証拠語と分量の機械確認であって、レビュー内容の正しさそのものを証明しない。不誠実な定型文コピーは人または将来の独立レビューで止める必要がある。
- PR本文ではなくコメントへ詳細を書く運用をするとworkflowはFAILする。意図的な運用であり、merge readiness側だけはコメントも見る。

## PR

- PR #490: https://github.com/hi-lee-mon/the-understory/pull/490

## 結論

Issue #489の受入条件を満たす。R-54の状態はmitigatingのままとし、追加緩和がmainへ入ったことを行へ記録する。初回の実運用PASS/FAILが複数PRで観測できるまでは確率を下げない。
