# Issue #611 監査——UnreadShipEncounterServiceの責務分割

## 対象

`mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java`（分割前1470行・90メソッド）を、ForeignChunkService（#508/#535/#538）と同型に責務クラスへ分割。公開APIとgameplay挙動は不変。

## 分割結果

| クラス | 行数 | 責務 |
|---|---|---|
| UnreadShipEncounterService | 640 | facade＋主tick/state遷移/報酬/進行データ整合/共有util |
| UnreadShipAssaultService | 381 | 波状攻撃（wave算出・投射体・群れ・砲撃telegraph・停止/掃除） |
| UnreadShipCargoService | 348 | 貨物室（開場演出・F11再配置・封鎖・核心interact・開放空間演出） |
| UnreadShipSupplyService | 187 | 供給（投射体→供給変換・着陸位置・boss供給台帳・拾得抑制） |
| UnreadShipEncounterPresentation | 185 | 装甲視覚（防具バー/表面ブロック/boss bar更新） |

## 構造の決め手

- facade方式：外部呼び出し31+箇所（data/insideBossArena/CHAPTER_ID/interactSenderlessLetter/tickEncounter/convertProjectileToSupply等）はserviceへ向けたまま。serviceは薄い委譲を持つ
- 抽出クラスはpackage-private `final class`——encounter packageの外へ公開面を増やさない
- 共有util（layout/anchorPos/region/audience/enterP2等）はservice側へ残しpackage-visible化——抽出クラス間で双方向参照を作らず、依存方向を「抽出→service」の一方向へ保つ
- ARMOR_BARS（serverごとのboss bar）はpresentationへ移動し、shutdown時のclear経路もpresentation側へ

## 検証

- compileJava：clean（分割前の既存warningのみ）
- VS-56（座礁船boss包括検証）：pass=74 fail=0——wave制御・供給・装甲・貨物室・報酬の全fixtureが分割前と同一に通過
- 全件通常回帰・再起動回帰：結果はPR本文へ記載（baseline: 通常pass=2392・再起動first=385/restart=347）

## 挙動不変の根拠

- メソッド本体は一切書き換えず、移動と修飾子調整（private→package-visible）と参照修飾（ClassName.）のみ
- facadeの公開メソッドは元のシグネチャと委譲のみ——呼び出し側は1箇所も変更していない
- static fieldの移動はARMOR_BARSのみで、所有者クラス内に閉じたprivate状態

## リファクタリング工程の教訓

- 大規模な機械的移動では「宣言と参照の両方を一括修飾する置換」が宣言文そのものを壊す——`static void launchWave(`が`static void UnreadShipAssaultService.launchWave(`となる型。事後に宣言側を戻す修正が必要で、最初から参照側だけを限定して置換すべきだった（負の先読みで`static`直後を除外、あるいは移動後に宣言部を先に確定させる）
- compile-driven反復で収束したが、初回の28+エラーは「移動した定数/メソッドを呼ぶ側の修飾漏れ」と「抽出クラス間の相互参照の可視性」の2系統だけ——巨大クラス分割ではこの2系統を先に洗っておくと一発で通る見込み
