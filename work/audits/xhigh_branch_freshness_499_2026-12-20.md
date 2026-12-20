# Issue #499 x-high継続ブランチmain追従の監査メモ

## 目的と判断

x-high queueはmain側の最新化だけを求めていた。継続ブランチ指定TODOでは、作業ブランチが古いままだとx-highが古い実装参照で設計する。queue起動手順へ、設計前にそのブランチへmainを取り込むことを明記する。

## 事前の運用確認

#399継続ブランチ `devin/1797664542-music-infrastructure-399` はmainより351コミット遅れ、7コミット先行していた。本Issueとは別の運用整理としてmain `8b791a7` をmerge commit `2ee2471` で取り込み、衝突したTODOだけmain側の運用改善版を採用した。`docs/80`・ADR-0012・docs/19などの設計内容は変更していない。handoff generate/check/selftestとfast gateはPASSし、Issue #399へ運用コメントを残した。

## 実装レビュー1回目

初版selftestは `REQUIRED_BOOTSTRAP_LINES[4]` を消しており、追加した継続ブランチ手順ではなく既存の別ブランチ指示を消していた。indexを `[3]` へ修正し、狙った手順欠落を検出する悪例へ直した。

## 実装レビュー2回目

「mainを取り込む」だけでは衝突時の責任が曖昧だった。merge衝突が設計判断を必要とする場合は、最初の設計論点として記録して解消し、解消できない場合は `COMPLETE` にせず停止する文へした。機械的にmain側を優先する規則にはしない。

## 実装レビュー3回目

main側が全x-highブランチを自動mergeする方式は採用しない。設計中branchへ横入りし、設計判断を伴う衝突を非設計者が解く危険がある。queueはx-high自身がbranchへ入る前の準備として確認する形に限定する。クリティカル指摘なし。

## review checklist通過

`python3 scripts/review_context.py --paths-file -` に `work/todo/xhigh_queue.md` を渡し、process-handoffへD257が出ることを確認した。D257はchecklist本文・更新記録・triggerへ同時登録し、sync lintで確認した。

## 検証

- `python3 scripts/check_xhigh_design_todos.py check` PASS
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS
- `python3 scripts/check_xhigh_design_todos.py queue-status` PASS（INCOMPLETE 14 / COMPLETE 0 / INVALID 0）
- `python3 scripts/review_context.py --selftest` PASS
- `python3 scripts/check_review_checklist_sync.py` PASS
- `python3 scripts/check_review_checklist_sync.py selftest` PASS
- fast gate PASS（`/tmp/gate_fast_xhigh_branch_freshness.log`）
- standard gate PASS（`/tmp/gate_standard_xhigh_branch_freshness.log`）

## 残リスク

- lintは手順の存在を固定できるが、x-highが実際にbranch freshnessを確認したかは実行証拠へ依存する。
- merge衝突のうち設計判断が必要なものは自動化できない。x-highが論点として記録する運用へ依存する。
