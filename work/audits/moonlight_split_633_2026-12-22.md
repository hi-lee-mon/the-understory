# Issue #633 監査——MoonlightEnvironmentServiceの責務分割

## 対象

`mod/src/main/java/com/understory/moonlight/MoonlightEnvironmentService.java`（分割前680行・44メソッド）を同型facade方式で分割。公開APIとgameplay挙動は不変。

## 分割結果

| クラス | 行数 | 責務 |
|---|---|---|
| MoonlightEnvironmentService | 273 | facade＋moonForestBox等の共有幾何＋tickオーケストレーション |
| MoonlightBeast | 326 | 獣の生命周期（実体化・巡回・受動挑発） |
| MoonlightRoots | 193 | 月光の根の開閉と実体化 |
| MoonlightStreaks | 131 | 光の条の実体化と強度 |
| MoonlightCycle | 103 | cycleデータと同期 |

## 分割設計の決め手

- 依存は層状一方向：cycle基底←roots←streaks、beastはmainの共有幾何（isInMoonForest/moonForestBox）へのみ依存——双方向参照なし
- 共有幾何（isInMoonForest/isInPickingHillCombatScope/moonForestBox/shouldActivateCombatCycle）は複数責務から参照されるためmainへ残置
- 公開API29件は実シグネチャの機械抽出でfacade生成
- member typeなし・const2件で前回までの教訓がそのまま適用でき、compileJavaは1ラウンドでclean

## 検証

- compileJava：clean（1ラウンド——手順が安定した）
- VS-24（moonlight環境検証）：結果はPR本文へ記載
- 全件通常回帰・再起動回帰：結果はPR本文へ記載

## 挙動不変の根拠

- メソッド本体は一切書き換えず、移動と修飾子調整と参照修飾のみ

## 工程の教訓

- overload-aware span list＋member type洗い出しの手順が固まり、680行規模は1ラウンド収束へ到達
