# PRレビュー証跡CI event payload化監査 — Issue #491 / 2026-12-20

対象: Issue #489で入れた `pr-review-evidence` workflowの本文受け渡し。GitHub Actions runnerがstep env値をログへ出すため、PR本文全体がCIログへ出ないようにする。

## 設計判断

- `UNDERSTORY_PR_BODY` envをやめ、GitHub Actionsが用意する `$GITHUB_EVENT_PATH` のJSONから `pull_request.body` を読む。追加のtoken・外部API・ネットワーク依存を増やさないためである。
- body欠損は空本文として扱い、standard変更では通常どおり証跡不足でFAILにする。JSON破損や読込失敗だけを入力エラーとして日本語FAILにするためである。
- `--body-file` / `--body-env` は手動確認用に残す。workflow本体はevent pathだけを使い、static lintで直接参照を防ぐ。
- `${{ github.event.pull_request.body }}` は空白を含む書き方も含めてworkflow lintで拒否する。将来の退行を防ぐためである。

## 実装レビュー記録

- 1回目：event path化でAPI/tokenを増やさないことを確認し、`--body-env`自体は手動fixture用に残してよいと判断した。
- 2回目：直接参照のstatic lintが空白を含むGitHub式を見逃す点と、JSON破損時の英語traceback寄りメッセージを修正した。
- 3回目：body欠損は空本文、壊れたevent fileは日本語FAIL、複数行/Unicodeは正しく読めることを確認し、新たな指摘はなかった。
- checklist照合：D120（入力validate）・D230（判定複写防止）・E7（CI権限最小化）・E26（否定系fixture）・E31（悪例selftest）を確認した。新しい繰り返し型はなく、checklist追記は不要と判断した。

## 検証

- `python3 scripts/check_pr_review_evidence.py selftest` PASS
  - Unicode/複数行bodyをevent payloadから読める
  - body欠損は空本文になる
  - 壊れたevent payloadは日本語FAILになる
  - workflowの本文直接参照、edited欠落、pull_request_target化を検出する
- `python3 scripts/check_pr_review_evidence.py workflow-check` PASS
- 手動event fixture: 実質証跡を含むJSONはexit 0、壊れたJSONはexit 1で `event payloadファイルがJSONではありません: 1行1列`
- fast gate: PASS（`/tmp/gate_fast_review_event_payload.log`、closeout後は `/tmp/gate_fast_review_event_payload_final.log`）
- standard gate: PASS（`/tmp/gate_standard_review_event_payload.log`）
- PR #492 CI: `review-evidence` PASS、`build` PASS、Devin Review実施済み・指摘0件
- PR本文marker `EVIDENCE-LOG-MARKER-491-7f3a` はworkflow run 50600363525のログへ0件。env表示には `UNDERSTORY_PR_BASE` だけが残り、本文は出ない
- `python3 scripts/pr_merge_readiness.py 492`: PASS
- runtime game logic・保存schema・measurement contract・content registryを変更しないため、全件通常回帰・再起動回帰は不要と判断した

## 残リスク

- PR本文へ誤って秘密を書く行為自体は防げない。今回の修正は、それをCIログへ増殖させないための縮退である。
- workflow/判定scriptを弱めるPRはCIだけでは完全に止められない。main branch protectionは引き続きHG-0207の所有者操作である。

## PR

- PR #492: https://github.com/hi-lee-mon/the-understory/pull/492

## 結論

Issue #491の受入条件を満たす。実PRでは本文へ固有markerを入れ、workflowログへ出ないことを確認する。
