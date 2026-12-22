# Issue #626 監査——MoonWolfServiceの責務分割

## 対象

`mod/src/main/java/com/understory/encounter/MoonWolfService.java`（分割前817行・50メソッド）を同型facade方式で分割。公開APIとgameplay挙動は不変。

## 分割結果

| クラス | 行数 | 責務 |
|---|---|---|
| MoonWolfService | 289 | facade＋tickオーケストレーション＋アリーナ幾何/util |
| MoonWolfCombatService | 416 | 戦闘制御——生命周期・ダメージ・疲労・光の回帰 |
| MoonWolfRewardService | 185 | 進行アイテム保護と報酬付与 |
| MoonWolfElderService | 168 | 月見翁の管理——位置・帰宅・確保 |

## 分割設計の決め手

- 依存方向は一方向：elder←combat（combatが翁の位置/帰宅を参照）、rewardは独立——双方向参照なし
- 戦闘と狼生命周期は結合が強いため1クラス（チケットレビュー1回目）
- 幾何/util（arenaCenter/patrolPoints/arenaBox等）はcombat/elder/reward全てから参照されるためmainへ残しpackage-visible化
- 公開API15件はfacadeで保存——今回からfacadeは実シグネチャを機械抽出して生成（手書きの確認漏れを排除）

## 検証

- compileJava：clean（初回48エラーは全てfacade未整備——機械生成で1ラウンド解消）
- VS-25（月欠狼検証）：結果はPR本文へ記載
- 全件通常回帰・再起動回帰：結果はPR本文へ記載

## 挙動不変の根拠

- メソッド本体は一切書き換えず、移動と修飾子調整と参照修飾のみ

## 工程の教訓

- facadeは抽出クラスの`public static`宣言を機械的に読んで生成すると確実——手書きだとシグネチャ確認漏れが毎回初回エラーの主因になっていた
