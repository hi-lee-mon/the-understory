# Issue #497 review_context process-handoff対象漏れの監査メモ

## 目的と判断

`work/todo/`・`work/audits/`・`work/design/`・`docs/42_risk_register.md` がprocess-handoff checklistへ届かず、工程変更でもcore項目だけしか出ない構造を直す。process contextとしてproduct triggerから外す場所は、同時にprocess-handoff triggerへ入る境界へ揃える。

## 実装レビュー1回目

初版selftestの負例が弱かった。`work/todo/xhigh_queue.md` にはmeasurement/canon/chestなどのproduct語がpathへ無く、product triggerを誤選択しないことの証明になっていなかった。measurement・canon・chestを含むtodo pathを個別に使い、D227/C7/C6が出ない負例へ修正した。

## 実装レビュー2回目

今回見つかった型は、単に今回だけのpath追加ではなく「process contextへ登録したpathをprocess triggerへ揃え忘れる」再発型である。レビューガードの運用どおり、D256をchecklist本文と更新記録へ両方追加し、process-handoff triggerにも登録した。sync lintで片側登録がないことを確認した。

## 実装レビュー3回目

`PROCESS_CONTEXT_EXACT` はselector内部でlower済みpathへ適用されるため、`docs/42_risk_register.md` のexact一致でよい。docs全体をprocessへ入れると正典docsまでprocess負荷が増えるため、risk registerのexact pathだけに限定する。`work/design/`・`work/audits/` は従来からproduct trigger抑制対象だったので、今回の変更はprocess項目を追加するだけであり、product選択を新たに狭めるものではない。クリティカル指摘なし。

## review checklist通過

`python3 scripts/review_context.py --paths-file -` に `work/todo/xhigh_queue.md` と `docs/42_risk_register.md` を渡し、core＋process-handoffへD123/D134/D136/D256/E31が出ることを確認した。product用のmeasurement/canon/privacy項目が出ないことはselftestの負例で固定した。

## 検証

- `python3 scripts/review_context.py --selftest` PASS
- `python3 scripts/check_review_checklist_sync.py` PASS
- `python3 scripts/check_review_checklist_sync.py selftest` PASS
- fast gate PASS（`/tmp/gate_fast_process_context.log`）
- standard gate PASS（`/tmp/gate_standard_process_context.log`）

## 残リスク

- path heuristicは完全な意味分類ではない。今後新しい工程dirが増えた場合も、process contextとtriggerの両方へ入れる必要がある。
- `work/todo/` の設計内容はproduct挙動を変えない限りprocess review扱いとなる。実装を伴う変更は別pathのproduct triggerが働く。
