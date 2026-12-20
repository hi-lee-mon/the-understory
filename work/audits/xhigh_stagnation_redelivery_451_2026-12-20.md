# x-high TODO監査 — Issue #451 / Issue #350 淀み再配達設計引き継ぎ

- 日付: 2026-12-20
- 対象: `work/todo/xhigh_stagnation_redelivery_350.md`
- 目的: Issue #350をx-highへ渡す自己完結TODOが、正典引用・現行実装・停止ゲート・未決論点を十分に持つか確認する
- 性質: 設計引き継ぎのpackaging監査。実装設計そのものの確定ではない

## 実装レビュー記録

### 第1回

- 指摘: 当初TODOは `docs/38_numeric_tables/04_mobs_economy.md` のU4-2参照を「§5」としていたが、実際のU4-2表は§6にある。
- 指摘: 2〜3%のランダム着弾失敗を自由な実装選択のように書いていたが、N-ECO-502は「採用済み」と書く一方で「不要なら0%」の条件文を持ち、docs/23 §6は「演出として許容」と読める。正典表現の差を曖昧なままx-highへ渡すと、0%実装が無根拠な正典変更になりうる。
- 対応: §参照を§6へ修正し、2〜3%を「矛盾として扱い、0%へ落とすなら正典変更または明示的な解釈記録が必要」と明記した。
- commit: `0472f44` `淀み再配達TODOの正典引用と失敗率解釈を修正`

### 第2回

- 指摘: Issue #350本文の「不可分類品として浜/自分の捨て場へ流れる」をそのまま前提にすると、現在mainの二層構造を見落とす。記録上の `L1TrashBinService.chapterAffinity` と実着弾を決める `OriginDeliveryService.destinationFor` は別系統で、後者はrules一致なし・月affinityなしなら `path_corner` へ送る。
- 指摘: 窪地7品のうち使い古した農具は `WORN_FARM_TOOL` として通常の浜素材/鍛錬素材と同じitem idを共有する。item id列挙だけで淀み判定をすると普通の `worn_farm_tool` まで構造的不成立へ誤分類しうる。
- 対応: 7品ごとの現在の実着弾先再棚卸しを必須化し、instance由来・placement provenance・専用componentの識別を急所として明記した。
- commit: `6384b72` `窪地7品の現行着弾差と共有item識別を明記`

### 第3回

- 指摘: `invitationBait` を「招待状呼び水というitem種別」のように読める表現だったが、現行実装では投入トリガーのflagであり、誰がtrueを渡すかを確認しないと正典の「招待状の呼び水由来物」とずれる。
- 指摘: 配達recordやplacement idのsave/schemaを詰めるTODOなのに、`work/schema/save_schema_inventory.json` と `ContentPlacementIds`、共有item確認用の `UnderstoryItems` が読む順番から漏れていた。
- 対応: `invitationBait` をitem種別でなくflagと明記し、save schema inventory・`ContentPlacementIds`・`UnderstoryItems` を参照へ追加した。呼び水flagの意味一致を未決論点へ追加した。
- commit: `2cbc76e` `配達save schemaと呼び水flagの確認点を追加`

第3回後もクリティカルな残指摘はないため、3回目打ち切り規則どおりPR作成へ進める。

## review checklist 通過記録

特に確認した項目:

- C1: docs/23 §6/§9、docs/38/04 §3.3/§6 U4-2、docs/32 §6、docs/52 TX-00-FLV01を実ファイルで確認
- C3: 淀み（着弾失敗）と滞留（章内到達失敗）の混同を禁止事項と未決論点へ明記
- C13/C14: layer/owner/multiplayerと表示用metadataが分類意味を変える問題を未決論題へ収録
- C15: 再配達lifecycleのcomponent持ち越しを現行実装前提として参照対象へ収録
- C37: 個別記憶と汎用上限の衝突を容量/aggregate fallback論点へ収録
- D4/D37: save schemaと旧record terminal性、schema inventory参照を収録
- D147: 章未解放fallback化を避けるため、C2-03 rulesと旧 `destinationFor` の統合を中心論点化
- D175: 配達record件数と物品個数の違いを参照実装として明示
- D182: 章素材の由来喪失と同型の「拾った後の再投棄分類」を対象へ明記
- D243: x-high TODO本体と索引の両方を同じPRへ入れた
- D246: 今回検出した「Issue起票時の症状を現行挙動と混同する」型をchecklistへ追加

## 機械検査

```text
python3 scripts/check_xhigh_design_todos.py check
x-high design todo check passed: 8 todo(s)

python3 scripts/check_xhigh_design_todos.py selftest
x-high design todo selftest passed

python3 scripts/check_review_checklist_sync.py check
review checklist sync OK

TODO内repo参照欠落: 0件
```

## 残課題

- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE` のままである。Issue #350の設計本体はまだ完了していない
- 2〜3%ランダム着弾失敗の正典解釈は未決であり、x-highが設計で確定する
- 7品それぞれの現在の実着弾先表はTODO内に未完成であり、x-highが現行mainから再棚卸しする
- `worn_farm_tool` の共有item id問題は設計の急所であり、item id列挙だけの実装を許してはいけない
