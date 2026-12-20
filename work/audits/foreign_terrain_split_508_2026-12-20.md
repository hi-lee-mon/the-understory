# Issue #508 ForeignChunkService第一段分離の監査メモ

## 目的と判断

`ForeignChunkService` から、共有/個別siteの位置決定、縁の地構築、異物地表捕捉、worldgen引き渡しqueue、段階生成を `ForeignSiteTerrainService` へ分離した。公開入口は `ForeignChunkService` へ残し、gameplay意味・正典・save schema・content registry・measurement contractは変えない。本Issueは7責務の完全分割ではなく、後続分割を安全にする第一段である。

## 実装レビュー1回目

初回分割では、地形helperへ汎用な `data(server)` アクセスと決定論hashまで移し、`ForeignChunkService` の転移抽選や個別site生成までterrain helperへ逆依存する形になっていた。これは後続でmeasurement系serviceやforeign残責務を分けるとき、同じ依存の歪みを広げる。

修正として、SavedDataアクセスは `ForeignWorldData.get(server)`、決定論hashは `ForeignDeterminism` へ置いた。`ForeignDeterminismTest` で既存hash値を固定し、位置決定算法を変えていないことを機械確認できるようにした。terrain helperのmethodもpackage-internalへ揃えた。この指摘型は後続の巨大service分割でも再発しやすいため、review checklistへD262を追加した。

## 実装レビュー2回目

公開API互換と意味保存を確認した。`ForeignChunkService` のpublic static methodは分割前42件・分割後42件で、欠落・追加・signature差はない（`/tmp/public_api_508.log`）。地形/worldgen系19methodとオーバーロードした `findLandPosition` について、hash/dataアクセスの置き方だけを正規化した本文比較では差がなかった（`/tmp/method_compare_508.log`）。

`processWorldgenStaging` だけは責務分離のため構造を変えた。地形捕捉とcursor進行はterrain helper、完了時の発見者overlay送信だけをcallbackでcoordinatorへ残す。`data.markWorldgenReady(site)` の直後に通知し、複数siteの処理順・1tick1列・fallback・worldgen queue消費順は変えていない。完了通知も計測時間へ含める点は元実装と同じである。

`plannedPersonalForeignPosition` の内部helperはUUIDではなくID文字列を受ける形へした。公開APIはUUIDを受ける従来形のままで、ID生成規則は `ForeignChunkService.personalForeignId` 側へ残した。位置決定の乱数入力は変わらない。

## 実装レビュー3回目

`python3 scripts/review_context.py --git-base origin/main` でcore・worldgen-terrain・process-handoffの対象項目を確認した（`/tmp/review_context_508_final.log`）。特にD32（worldgenスレッドでのサーバー状態直接更新）、D20（高さ参照前のchunk生成）、C9〜C12（地形補正）を確認した。worldgen中は従来どおりqueueへ入れ、server tick側だけがSavedDataへ反映する。地形捕捉や縁の地構築の算法自体は移動だけであり、着座補正・高さ探索・水域/樹冠の扱いを変更していない。

process-handoff側は、D123/D124/D126/D136のhandoff形をgenerate/check/selftestで確認し、D236のchecklist本文/更新記録の両側更新を確認した。D134どおりDevin Reviewのskip緑は証拠にせず、public API比較・method本文比較・全件回帰を証拠にする。D135を避けるためcloseout専用PRは作らず、このPR内で完了記録まで行う。D120/D230/D231/D256/D257/E7/E31は今回の変更対象に該当する新規判断がないことを確認した。

新しい正典判断、配置意味、表示意味、転移持ち物filter、measurement contractの変更はない。`ForeignWorldData` へ追加した `get` はアクセス便利methodだけで、保存schemaやcodec形状は変更しない。クリティカル指摘なし。

## review checklist通過

core・worldgen-terrain・process-handoffの対象項目を通した。実装レビュー1回目で見つけた「分割先helperへの汎用機能閉じ込め」は、measurement系の後続分割でも起きやすい型なのでD262として本文と更新記録へ追加した。それ以外の新規指摘型はなかった。

## 検証

- `scripts/gradle-run.sh compileJava test` PASS。JUnit 48件PASS（`/tmp/test508final.log`）
- public API互換: 分割前後ともpublic static method 42件、public field 1件、public record 1件でmissing/added/signature差なし（`/tmp/public_api_508.log`）
- 移動method本文比較: 19methodとoverload一致（`/tmp/method_compare_508.log`）
- VS-28 `pass=69 fail=0`、VS-29 `pass=67 fail=0`、VS-31 `pass=48 fail=0`、VS-35 `pass=95 fail=0`、VS-38 `pass=39 fail=0`。5件ALL PASS（`/tmp/vs508_targeted_final.log`）
- 全件通常回帰: 50件ALL PASS、aggregate `pass=2348 fail=0`（`/tmp/vs508_full_normal.log`）
- 全件再起動回帰: 11件ALL PASS、aggregate `pass=772 fail=0`（`/tmp/vs508_restart.log`）
- handoff graph generate/check/selftest PASS（104node、warning 0件）
- fast gate PASS（standard gate内で再確認、`/tmp/gate508_standard.log`）
- standard gate PASS: asset再生成一致・Gradle build・公開package artifact/evidence・measurement release gate・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件（`/tmp/gate508_standard.log`）

## 全件回帰の判断

runtime game logicへ触る内部分割なので、全件通常回帰と全件再起動回帰を実施する。codec/schema必須項目や保存schema形状は変更しないが、worldgen引き渡し・foreign gameplay・measurement記録を含むため、選択回帰だけにはしない。

## 残リスク

- 本Issueは第一段であり、`ForeignChunkService` には発見者overlay、転移filter、残置品、羅針盤が残る。巨大さの完全解消ではない。
- `ForeignSiteTerrainService` も490行あり、今後Chapter 2以降で地形種別が増えるならedge land構築とforeign scanをさらに分ける余地がある。
- 実clientでの見え方変更は意図していない。自動回帰はserver権威の生成・表示同期を確認するが、最終的な視認性は公開前プレイテストで確認する。

## PR

- [PR #510](https://github.com/hi-lee-mon/the-understory/pull/510)
