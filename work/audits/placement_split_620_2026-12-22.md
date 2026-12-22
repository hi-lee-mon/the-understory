# Issue #620 監査——ContentPlacementServiceの責務分割

## 対象

`mod/src/main/java/com/understory/salvage/ContentPlacementService.java`（分割前1015行・48メソッド）を、#611/#614/#617と同型に責務クラスへ分割。公開APIとgameplay挙動は不変。

## 分割結果

| クラス | 行数 | 責務 |
|---|---|---|
| ContentPlacementService | 437 | facade＋materialize制御（queue/priority/gate/chunk load連携） |
| EnvironmentTextPlacement | 268 | 環境文字（看板・床刻印）の実体化と文言 |
| SalvageObjectPlacement | 159 | 拾得物の実体化・座席・露出判定・retire |
| NpcPlacement | 150 | NPCの実体化と役割名 |
| StructurePlacement | 139 | 構造物とloot chestの実体化・環境文字の修復 |
| SealedLetterPlacement | 101 | 封じられた手紙の実体化 |

## 分割設計の決め手

- 依存は一方向：salvage/envtextが底、letters/npc/structureがその上——双方向参照なし
- materialize制御（queue/gate/優先度）は呼び出し元としてmainへ残し、個別実体化だけを分離（チケットレビュー1回目）
- 公開APIはfacadeで保存——retireSalvageObjectCopies・environmentTextComponentの外部参照と、package内利用のretireSalvageObjectCopiesInArea（SalvagePickupService）を実シグネチャどおりに保存
- PendingKey recordとPENDING/GATE_WAITINGはmaterialize制御の状態としてmainへ残置

## 検証

- compileJava：clean（初回2エラーはretireSalvageObjectCopiesInAreaのpackage内利用——facadeへ追加して収束）
- 全件通常回帰・再起動回帰：結果はPR本文へ記載

## 挙動不変の根拠

- メソッド本体は一切書き換えず、移動と修飾子調整と参照修飾のみ
- facadeは実シグネチャを確認して写した

## 工程の教訓

- 抽出スクリプトが途中でクラッシュすると「抽出クラスだけ書かれてmainが未変換」の半端な状態になる——今回はfacadeシグネチャ取得のNone処理で停止し、main未変換のまま進めば二重定義だらけになっていた。スクリプトはmain書き込みを最後の原子的な段階へ置き、クラッシュ時は抽出クラスを消してやり直すかmain変換だけを単独で再実行する
- package内利用（同じpackageの別serviceからの参照）はpublicでなくてもfacadeが要る——external checkはpackage外だけでなくpackage内の参照も洗う
