# x-high TODO監査 — Issue #459 / Issue #289 予告頁マルチ選択の引き継ぎ

- 日付: 2026-12-20
- 対象: `work/todo/xhigh_forecast_multiplayer_selection_289.md`
- 目的: Issue #289をx-highへ渡す自己完結TODOが、正典矛盾・現行実装・停止ゲート・未決論点を十分に持つか確認する
- 性質: 設計引き継ぎのpackaging監査。個別派生/全員一律の確定ではない

## 実装レビュー記録

### 第1回

- 指摘: 初版はmeasurement/privacyの参照として存在しない `work/schema/measurement_event_catalog.json` と `scripts/check_payload_privacy_registry.py` を書いていた。実際の正本は `work/measurement/event_contract.json` / `work/measurement/event_classification.json` で、lintは `scripts/check_payload_privacy.py` である。
- 対応: 参照と検証commandを修正し、payload privacy lintがPASSすることを確認した。
- commit: `6397b20` `予告頁マルチTODOのmeasurement参照を修正`

### 第2回

- 指摘: 初版はrootのforecast cacheだけを見て、章別の `ChapterState.forecastTarget` と `preview_deliveries`、binder/witness双方へ交付処理が走る点を十分に分けていなかった。全員一律を選んだ場合の保存・migration判断に必要である。
- 指摘: 「全員に同じ対象」と「全員に同じ方角ベクトル」を混同しうる。実装では対象が同じでも、方角cueはtarget reef中心と各player位置から計算されるため向きはずれうる。
- 対応: 現行実装のcache/記録/delivery役割差、binder/witness、対象と方角の区別、N-ECO-808の個別経済前提をTODOへ追加した。
- commit: `0c3df4a` `予告頁マルチTODOへ受信者と方角の論点を追加`

### 第3回

- 指摘: 存在しないmeasurement/privacy pathを写した型は、#457でも正典docs pathとcanon lint引数で再発していた。単発修正では足りず、自己完結TODOのpath/commandを検証する型としてchecklistへ登録すべきだった。
- 対応: D250をreview checklistへ追加した。TODO内repo参照欠落0件、x-high TODO selftest、content definitions check/selftest、canon traceability lint、payload privacy lintを確認した。
- commit: `ffc363f` `自己完結TODOの検証漏れをchecklistへ追加`

第3回後もクリティカルな残指摘はないため、3回目打ち切り規則どおりPR作成へ進める。

## review checklist 通過記録

特に確認した項目:

- C1: docs/48/01 Y-12、docs/40 §4.7、docs/38/04 N-ECO-901/N-ECO-808、docs/45の没腐コンパス参照を実ファイルで確認
- C3: 対象選択・方角ベクトル・交付頁・cache・章別registry記録の混同を防ぐ論点を追加
- C13: 個別層/共有層の分類を混同しないよう、binder/witnessとN-ECO-808を確認
- D243: x-high TODO本体と委譲索引を同じbranchへ入れた
- D246: Issue起票時の推奨を現行実装の確定と混同せず、mainの実装と検証を再棚卸しした
- D249: 現行が個別派生でも「もう決まっている」と扱わない
- D250: 自己完結TODOのpath/command検証を新規登録した

## 機械検査

```text
python3 scripts/check_xhigh_design_todos.py check
x-high design todo check passed: 10 todo(s)

python3 scripts/check_xhigh_design_todos.py selftest
x-high design todo selftest passed

python3 scripts/check_content_definitions.py check
content definitions check passed: 6 chapters, 5 preview definitions

python3 scripts/check_content_definitions.py selftest
content definitions selftest passed: 51 bad examples failed as expected

python3 scripts/check_canon_traceability.py
canon traceability lint passed: canon=104 lore=43/42 placements=56/56

python3 scripts/check_payload_privacy.py check
payload privacy lint PASS: playToClient 14件すべて宣言済み・personal broadcastなし

python3 scripts/check_review_checklist_sync.py
review checklist sync OK

TODO内repo参照欠落: 0件
```

## 残課題

- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE` のままである。Issue #289の正典整合はまだ確定していない
- 全員一律を選ぶ場合は、未取得断片/素材を誰の入力で計算するか、binder/witnessのどちらを基準にするか、cacheと章別registry記録をどう移行するかが未決である
- 個別派生を正式採用する場合でも、docs/48/01の表現修正と、VS-46の期待を正典確認済みとして固定する手続きが必要である
- #347の発行章/対象章問題とは依存を書きつつ、結論を混ぜない
- 本監査はpackaging品質だけを確認し、正典結論を先取りしない

- PR: #460
