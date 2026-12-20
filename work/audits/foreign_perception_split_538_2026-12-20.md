# Issue #538 ForeignChunkService第三段分離（知覚責務）の監査メモ

## 目的と判断

`ForeignChunkService` から、発見者overlay・偽表示同期・発見記録・縁の羅針盤・cue・接触tickという知覚実装を `ForeignPerceptionService` へ分離した。公開入口は `ForeignChunkService` へ残すfacade方式で、gameplay意味・正典・save schema・content registry・measurement contractは変えない。第一段（地形/worldgen、#508）・第二段（転移/残置、#535）に続く第三段であり、これで巨大service分解の方針決定にある `ForeignChunkService` の責務分離を完結させる。facadeは654行から307行へ薄くなり、知覚serviceは421行となった。

## 実装レビュー1回目

hotpath lint（`check_foreign_hotpath_scan.py`）を新ownerへ追随させたところ、2つの構造問題が見つかった。

1. `processWorldgenStaging` のような複数行signatureを持つmethodで、全件scan owner判定が直前の別method（`generateForeignOverlay`）へ誤帰属した。従来の行ベースowner探索は1行signature前提だった。method宣言を全文regexで抽出し「scan位置より前の直近method宣言をownerとみなす」方式へ直し、複数行signatureでも正しく帰属するようにした。
2. 第一段で `occupiedSiteCenters`/`processWorldgenStaging` が `ForeignSiteTerrainService` へ移っていたが、lintはterrain fileを走査しておらず、全件scan許可リストがdead entryになっていた。今回terrain/perception双方をlint対象へ加え、terrainの正当なglobal scan2件（新規生成位置の重複回避・staged生成進行）は理由付きallowlist、perceptionの `synchronizeRealBlocks` は全overlay追従としてallowlistへ登録した。facade/transferは全件scan禁止のままである。

これはD269（責務移動後の構造lint所有者ずれ）の既出型であり、第一段で地形fileがlint対象から漏れていた穴も同時に閉じた。

## 実装レビュー2回目

移動methodの本文比較を行った（`/tmp/method_compare_538.log` + 追加比較）。`synchronizeRealBlocks`・`shouldSuppressInteraction`・`ensureEdgeCompassOffer`・`resolveCompassTarget`・`isDiscoverer`・`markDiscovered`・`sendOverlay`・`isForeignContactRange`・`updateForeignContact`・`syncCompassTarget`・`emitForeignCue`・`processPendingOverlays`・`resendFakeBlock`・`discoverSharedForeignNear`・`isSharedDiscoveryRange`・`maybeCreateCulminatedForeign`・`queueOverlayResend`・`intersectsChunk`・`hasEdgeCompass`・`horizontalDistanceSqr`・`onChunkWatch` の21件は、`data(server)`→`ForeignWorldData.get(server)`・terrain/transfer直接呼出・radius引数化だけを正規化すれば本文一致だった。`ensurePersonalForeign`・`onServerTick` のfacade側coordinationも委譲名を正規化すれば一致し、onPlayerTickの呼出順序（updateForeignContact→ensureSharedSites→ensurePersonalForeign→discover→culminated→compass offer→leftover→syncCompassTarget→emitForeignCue）は変わっていない。

依存方向を確認した。perception→transferの参照は `updateForeignContact` から `ForeignTransferService.enterForeign` への片方向だけで、transferはperceptionを参照しない（発見者判定はcaller供給のlazy supplierのまま）。facade→perception・facade→transfer・facade→terrainの方向は崩れておらず、perception→facadeの逆行参照はない。例外として `resolveCompassTarget` の戻り型だけが公開record `ForeignChunkService.CompassTarget` を参照するが、これは公開API互換のための型参照であり、facadeの振る舞いへの逆依存ではないと判断した。

measurement呼出順序を確認した。`markDiscovered` はoverlay送信の後に `recordSharedForeignDiscovered` を呼ぶ順のまま、`processWorldgenStaging` はterrain処理・完了overlay・elapsed計測の順のまま、`updateForeignContact` は接触tick加算→閾値到達で転移triggerの順のままである。

## 実装レビュー3回目

`python3 scripts/review_context.py --git-base origin/main` でcore・worldgen-terrain・verification-automationの対象項目を確認した（`/tmp/review_context_538.log`）。D32（worldgenスレッド直接更新――本Issueでは該当なし）、D244（派生index mutation漏れ）、D248（空間index query厳密条件混入）を確認した。知覚methodの近傍query条件（接触2.4D・cue 72.0D・共有発見48・羅針盤range・overlay再送のchunk矩形query）は据え置きで、厳密filter条件は変えていない。

中止条件の確認：分離で意味差・循環依存が出る部分はなかったため、facadeへ残した知覚実装はない。dead code化していたprivate `findTopSolid` facade委譲（第二段で使用者がtransferへ移った残り）は今回のrestructure対象file内のdead codeとして除去した。公開APIではないため互換影響はない。

`snapshotContainer`/`restoreContainer` の重複は本Issueのscope外で、改善メモの既存行どおり転移経路へ触るタイミングで扱う。クリティカル指摘なし。

## review checklist通過

core・worldgen-terrain・verification-automation・process-handoffの対象項目を通した。新規の指摘型はなく、既出のD262/D268/D269の適用確認で閉じた。D134どおりDevin Reviewのskip緑は証拠にせず、method本文比較・public API比較・全件回帰を証拠にする。新規の正典判断・配置意味・measurement contract変更はない。

## 検証

- `scripts/gradle-run.sh compileJava` PASS。JUnit 48件PASS（`/tmp/test538.log`）
- public API互換: 分割前後でpublic static method/field/record欠落・追加・signature差なし（`/tmp/public_api_538_before.log` / `/tmp/public_api_538_after.log`）
- 移動method本文比較: 21件一致（`/tmp/method_compare_538.log`）
- VS-28 `pass=69 fail=0`、VS-29 `pass=67 fail=0`、VS-31 `pass=48 fail=0`、VS-35 `pass=95 fail=0`、VS-38 `pass=39 fail=0`。5件ALL PASS（`/tmp/vs538_targeted.log`）
- VS-40 measurement gameplay `pass=26 fail=0`、privacy lint PASS、contract rows=69（`/tmp/vs538_40.log`）
- VS-41 discovery measurement `pass=15 fail=0`、privacy lint PASS、contract rows=58（`/tmp/vs538_41.log`）
- 全件通常回帰: 50件ALL PASS aggregate pass=2348 fail=0（`/tmp/vs538_full_normal.log`）
- 全件再起動回帰: 11件ALL PASS first/write pass=378 fail=0・restart/verify pass=340 fail=0（`/tmp/vs538_restart.log`、#535 baselineと同一集計）
- handoff graph generate/check/selftest PASS（115node、warning 0件）
- fast gate PASS（`/tmp/gate538_fast.log`）
- standard gate PASS: asset再生成一致・Gradle build・jar再現性・公開package artifact/evidence・measurement release gate・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件（`/tmp/gate538_standard.log`）

## 全件回帰の判断

runtime game logicへ触る内部分割なので、全件通常回帰と全件再起動回帰を実施する。codec/schema必須項目や保存schema形状は変更しないが、発見・接触・cue・羅針盤・measurement記録を含むため、選択回帰だけにはしない。

## 残リスク

- 知覚実装は1serviceへまとまったが、Chapter 3以降で章固有cueや知覚ルールが増えるなら、overlay同期系と発見/羅針盤/cue系をさらに分ける余地がある。
- `resolveCompassTarget` の戻り型は公開API互換のため `ForeignChunkService.CompassTarget` を参照する。型参照だけで振る舞いの逆依存はないが、facadeとperceptionの完全な非依存ではない。
- 実clientでの見え方変更は意図していない。自動回帰はserver権威の発見・overlay・cue・羅針盤同期を確認するが、最終的な視認性は公開前プレイテストで確認する。

## PR

- PR #539
