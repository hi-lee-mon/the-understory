# Issue #621 監査——OriginDeliveryServiceの責務分割

## 対象

`mod/src/main/java/com/understory/discard/OriginDeliveryService.java`（分割前907行・42メソッド）を同型facade方式で分割。公開APIとgameplay挙動は不変。

## 分割結果

| クラス | 行数 | 責務 |
|---|---|---|
| OriginDeliveryService | 534 | facade＋memory制御（enqueue/degradation/protection）＋オーケストレーション（queue/chunk/tick） |
| OriginDeliveryTargeting | 252 | 配達先の計算——destination/affinity/anchorの純粋な決定層 |
| OriginDeliveryReconcile | 249 | 配達entityの実体化reconcile・終端配置・degradation同期 |

## 分割設計の決め手

- targetingは依存を持たない純粋計算層——最も綺麗に切れる
- 実体化reconcileと終端配置は相互参照（isTerminal/syncOwnerHeap経由）があるため1クラスへ統合——分離すると双方向依存になった（チケットレビュー1回目）
- memory制御はmainへ残置——memory→reconcileの呼び出し方向はmain→抽出で依存方向は保たれる（チケットレビュー2回目）
- 公開APIはfacadeで保存——destinationFor/isMoonForestAffinity/onEntityJoinLevel/reconcileOriginDeliveryEntity/isTerminalPlacement/reconcileTerminalPlacementRows/onPicked
- TargetColumn recordはmainへ残しpackage-visible化——targetingの戻り値をmainが受け取る共有型

## 検証

- compileJava：clean（初回エラーはfacade未整備とTargetColumn可視性——2ラウンドで収束）
- VS-18（配達検証）：pass=32 fail=0
- 全件通常回帰・再起動回帰：結果はPR本文へ記載

## 挙動不変の根拠

- メソッド本体は一切書き換えず、移動と修飾子調整と参照修飾のみ
