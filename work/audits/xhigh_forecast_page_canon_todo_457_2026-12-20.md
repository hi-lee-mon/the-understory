# x-high TODO監査 — Issue #457 / Issue #347 予告頁正典帰属の引き継ぎ

- 日付: 2026-12-20
- 対象: `work/todo/xhigh_forecast_page_canon_347.md`
- 目的: Issue #347をx-highへ渡す自己完結TODOが、正典引用・現行実装・停止ゲート・未決論点を十分に持つか確認する
- 性質: 設計引き継ぎのpackaging監査。正典帰属そのものの確定ではない

## 実装レビュー記録

### 第1回

- 指摘: 初版は `docs/48_fusion_elements/01_forecast_curtain_er.md` を参照していたが、そのファイルは存在しない。正しい予告頁規格は `docs/48_fusion_elements/01_episode_production.md` 側である。
- 指摘: `check_canon_traceability.py` を `check` 引数付きで案内していたが、実際の運用はfast gateと同じく引数なし実行である。引数を無視して通るため、誤った手順を残すと将来の使い方を歪める。
- 対応: 参照先とコマンドを修正した。
- commit: `1b4d3e0` `予告頁正典TODOの参照先を修正`

### 第2回

- 指摘: 初版は「機能上は挙動差がない」を前提に近い書き方だったが、target05は03・04クリア後に解禁され、02/03/04の順不同攻略ではどの章を最後にクリアしても発火しうる。docs/52は `TX-02-NOMI02` へ「→05（03・04もクリア済み）」を持つ一方、現行実装は対象章`chapter05_unsung_tower`の`TX-04-NOMI02`だけを引く。02を最後にクリアした場合だけ正典と実装がずれうる。
- 指摘: `ChapterEndingService.previewFor` の「preview definitionはtarget章側が正本」という実装コメントと、`work/schema/canonical_text_contract.json` に既存の `preview_shared_direction` / `preview_target` の二分がTODOへ入っていなかった。
- 対応: 実装コメントとcontract参照を読む順番・現状のずれへ追加し、target05の具体例を独立節へ明記した。
- commit: `98b07e0` `予告頁正典TODOへ順不同05解禁の論点を追加`

### 第3回

- 指摘: 追加した具体例が1.3より前へ置かれ、節番号順が崩れていた。
- 指摘: 「対象章keyは複数発行章からの到達を避ける」という初期仮説は、重複綴じ防止の一面しか見ていなかった。発行章依存の正典文があるなら、target keyだけでは最初に綴じた章以外の正典文を保存できない。
- 指摘: target05順不同性とcontract二種類の意味が未決論点へ列挙されていなかった。
- 対応: 節順を修正し、初期仮説を重複綴じ防止とcanon保存喪失の両面へ修正、未決論点19/20を追加した。新しい指摘型としてD249をreview checklistへ追加した。
- commit: `98b07e0`（本文修正）・`2ef7c0f`（checklist追加）

第3回後もクリティカルな残指摘はないため、3回目打ち切り規則どおりPR作成へ進める。

## review checklist 通過記録

特に確認した項目:

- C1: docs/52のTX-01/02/03/04/05-NOMI02行、preview contract、preview JSONを実ファイルで確認
- C3: 発行章・対象章・器/保存キー・canon_id正本の混同を禁止する節を追加
- D243: x-high TODO本体と委譲索引を同じbranchへ入れた
- D246: Issue起票時の「挙動差なし」という説明を現行実装の証明と混同せず、実装コメントとcontractを再確認した
- D249: 正典確認を「挙動差なし」と決め打つ型を新規登録した

## 機械検査

```text
python3 scripts/check_xhigh_design_todos.py check
x-high design todo check passed: 9 todo(s)

python3 scripts/check_xhigh_design_todos.py selftest
x-high design todo selftest passed

python3 scripts/check_content_definitions.py check
content definitions check passed: 6 chapters, 5 preview definitions

python3 scripts/check_content_definitions.py selftest
content definitions selftest passed: 51 bad examples failed as expected

python3 scripts/check_canon_traceability.py
canon traceability lint passed: canon=104 lore=43/42 placements=56/56

python3 scripts/check_review_checklist_sync.py check
review checklist sync OK

TODO内repo参照欠落: 0件
```

## 残課題

- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE` のままである。Issue #347の正典帰属はまだ確定していない
- target05の発行章依存文をどう扱うかは未決であり、x-highが正典・実装・保存・lintの四面で確定する
- `TX-02-NOMI02`の→05行が現行contractへない理由は未確定であり、正典不足・実装不足・docs解釈のどれかをTODO側で判断する
- 本監査はpackaging品質だけを確認し、正典結論を先取りしない

- PR: #458
