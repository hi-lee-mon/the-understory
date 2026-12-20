# Issue #535 ForeignChunkService第二段分離（転移/残置責務）の監査メモ

## 目的と判断

`ForeignChunkService` から、転移時の不安定持ち物filter・携行品containerのnested走査・rollback・現実側個別層への残置記録・残置品entity整合を `ForeignTransferService` へ分離した。公開入口は `ForeignChunkService` へ残すfacade方式で、gameplay意味・正典・save schema・content registry・measurement contractは変えない。本Issueは第一段（地形/worldgen捕捉分離、#508）に続く第二段であり、羅針盤・発見者overlay・cue・接触tickは第三段候補として残す。

## 実装レビュー1回目

初回の単純移動では、`ForeignTransferService.enterForeign` が発見者判定のため `ForeignChunkService.isDiscoverer` を直接呼び、新serviceから元facadeへの逆向き参照が生まれていた。facade方式では分割先はfacadeへ戻らない方が構造的に正しい。

修正として、発見者判定を `BooleanSupplier` としてfacadeから注入する形へした。ただし最初は `boolean discoverer` 値渡しにしかけ、method冒頭の条件評価でdiscoverer判定が元実装より早く評価される問題が残った。`isDiscoverer` は保存台帳を見る処理であり、条件のどこで評価されるかで副作用こそないものの、元実装と評価順序が変わる。`() -> isDiscoverer(player, site)` の遅延評価で元の評価地点を保った。この型は後続の第三段分離でも再発しやすいため、review checklistへD268を追加した。

## 実装レビュー2回目

移動後の公開API互換を確認した。`ForeignChunkService` のpublic static method分割前後でmissing/added/signature差はなかった（`/tmp/public_api_535_before.log` / `/tmp/public_api_535_after.log`）。facadeには `enterForeign`・`isUnstableCandidate`（2overload）・`ensureLeftoverEntities` などの公開methodが同じsignatureで残り、内部で `ForeignTransferService` へ委譲する。呼び出し側（`TransferService`・`ForeignContactService`等）は変更なし。

measurement呼出順序を確認した。`beginTransferBurst` → 不安定filter → `noteTransferBurstDestination` → payload sync → `changeDimension` →（失敗時 `cancelTransferBurst` + rollback）→ 成功時 `recordTransferEnter` → `storeLeftovers` → Nomi状態更新 → 音、という順序は移動だけで変更していない。25%減衰、携行品containerのnested filter、残置placement idの規則、entity整合の走査半径42.0Dも据え置き。

`leftoverPosition` の高さ探索は `ForeignSiteTerrainService.findTopSolid` への委譲となった。これは第一段で地形helperへ分離済みの呼出であり、第二段でもそのまま使う。実質的な高さ算法は変わっていない。

## 実装レビュー3回目

`python3 scripts/review_context.py --git-base origin/main` でcore・process-handoffの対象項目を確認した。特にD32（worldgenスレッドの直接状態更新――本Issueでは該当なし）、D244（派生index mutation漏れ）、D248（空間index query厳密条件混入）を確認した。残置entity整合の42.0D走査は既存の近傍query `foreignSitesNear` をそのまま使い、厳密filter条件は変えていない。

`scripts/check_foreign_hotpath_scan.py` は移動前の構造を前提に `ensureLeftoverEntities` がfacade内で近傍queryを使うことを検査していた。第二段で実装が `ForeignTransferService` へ移ったため、lintがfacadeのdelegation本体だけを見て「近傍queryを使っていない」と誤検出する構造問題があった。lintを実装owner追随型へ修正し、`TRANSFER_HOT_METHODS` で `ForeignTransferService.ensureLeftoverEntities` を直接検査し、facade側の全件scan許可リストとtransfer側の全件scan禁止を両側でfixture確認するようにした。この型はD269として追加した。

`snapshotContainer`/`restoreContainer` は `TransferService`（通常転移）にも同じ実装が既にあり、新`ForeignTransferService`に同内容が移ったことで重複が残った。しかし共通化すると通常転移経路まで触る必要があり、本Issueのscope（公開APIとgameplay意味を変えない転移/残置責務の分離）を超える。非クリティカルの後続改善として改善メモへ残す判断とした。

## review checklist通過

core・process-handoffの対象項目を通した。実装レビューで見つけた「分割先serviceのfacade逆依存とguard前倒し」（D268）と「責務移動後の構造lint所有者ずれ」（D269）を本文と更新記録へ追加した。D134どおりDevin Reviewのskip緑は証拠にせず、public API比較・全件回帰を証拠にする。新規の正典判断・配置意味・measurement contract変更はない。クリティカル指摘なし。

## 検証

- `scripts/gradle-run.sh compileJava` PASS。JUnit 48件PASS（`/tmp/test535.log`）
- public API互換: 分割前後でpublic static method欠落・追加・signature差なし（`/tmp/public_api_535_before.log` / `/tmp/public_api_535_after.log`）
- VS-28 `pass=69 fail=0`、VS-29 `pass=67 fail=0`、VS-31 `pass=48 fail=0`、VS-35 `pass=95 fail=0`、VS-38 `pass=39 fail=0`。5件ALL PASS（`/tmp/vs535_targeted_final.log`）
- VS-40 measurement gameplay `pass=26 fail=0`、privacy lint PASS、measurement contract validation passed rows=69（`/tmp/vs535_40.log`）
- VS-41 discovery measurement `pass=15 fail=0`、privacy lint PASS、measurement contract validation passed rows=58（`/tmp/vs535_41.log`）
- 全件通常回帰: 50件ALL PASS、aggregate `pass=2348 fail=0`（`/tmp/vs535_full_normal.log`）
- 全件再起動回帰: 11件ALL PASS、first/write `pass=382 fail=0`・restart/verify `pass=388 fail=0`（`/tmp/vs535_restart.log`）
- handoff graph generate/check/selftest PASS（114node、warning 0件）（`/tmp/hg535_generate.log` / `/tmp/hg535_check.log` / `/tmp/hg535_selftest.log`）
- fast gate PASS（`/tmp/gate535_fast.log`）
- standard gate PASS: asset再生成一致・Gradle build・jar再現性・公開package artifact/evidence・measurement release gate・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件（`/tmp/gate535_standard.log`）

## 全件回帰の判断

runtime game logicへ触る内部分割なので、全件通常回帰と全件再起動回帰を実施する。codec/schema必須項目や保存schema形状は変更しないが、転移filter・rollback・残置・measurement記録を含むため、選択回帰だけにはしない。

## 残リスク

- 本Issueは第二段であり、`ForeignChunkService` には発見者overlay・羅針盤・cue・接触tickが残る。巨大さの完全解消ではなく、第三段候補である。
- `snapshotContainer`/`restoreContainer` は通常転移 `TransferService` との重複が残る。共通化は後続改善。
- `ForeignTransferService` も432行あり、Chapter 2以降で転移種別が増えるならfilter・rollback・残置をさらに分ける余地がある。

## PR

- [PR #536](https://github.com/hi-lee-mon/the-understory/pull/536)
