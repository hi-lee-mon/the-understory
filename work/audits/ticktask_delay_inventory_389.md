# TickTask delay 棚卸し（Issue #389）

## 結論

`server.tell(new TickTask(server.getTickCount() + N, runnable))` は、N tick後の予約実行として使えない。
`MinecraftServer.shouldRun` は対象tickを3tick以上過ぎている場合だけでなく、`haveTime()` が true の間も true を返す。
そのため余裕のあるserverでは未来tickへ書いたつもりのtaskが同じtickへ前倒し実行される。

修正前の実例は Issue #389 本文のVS-55記録どおり、`server.getTickCount()+40` でも `ticks=1->2` で実行された。
本PRでは検証・本番コードから未来tickの `TickTask` 直接利用をなくし、用途を2つへ分けた。

- 実際にtickをまたぐ待機: `VerificationTickScheduler` または既存の `ServerTickEvent` カウンタ
- イベントや `CompletableFuture` callbackからの再入回避: `VerificationServerContinuation`（現在tickのqueueへ積むだけで、遅延ではない）

棚卸し対象は main `cd65ca9` 時点で18ファイル（検証17 suite + 本番1 service）だった。

## 棚卸し

| 対象 | 修正前の使い方 | 分類 | 対応 |
|---|---|---|---|
| VS-07 | 起動 `+1`、chunk逐次生成 `+1`、生成完了後verify `+1`、転移burst前 `+1`、転移burst後finish `+2`、MSPT記録 `+1` | 起動・生成逐次・verify・burst前は同一tick continuation。MSPT記録はtickごとの実測、finish `+2` は転移後settle | continuationは `VerificationServerContinuation`、実待機は `VerificationTickScheduler` |
| VS-08/09/10/13/52 | 起動 `+1`、chunk逐次生成 `+1`、生成完了後verify `+1` | いずれもserver tickをまたぐ意味のないcontinuation | `VerificationServerContinuation` へ置換 |
| VS-17 | 起動 `+5`、投棄後 `+5`、集約sync後 `+12`、再投棄後 `+2` | 実体同期・world状態settleを意図した実待機 | `VerificationTickScheduler` へ置換。初回5tick待機が実際に経つ断言を追加 |
| VS-18 | 起動 `+5`、初期投棄後 `+4`、配達sync後 `+10`、再投棄後 `+2`、pusher生成後 `+1` | 配達再構成・entity section反映・world状態settleを意図した実待機 | `VerificationTickScheduler` へ置換 |
| VS-14/53/54/58/59 | 起動 `+1` のみ | ServerStartedEventからの受け渡しで、1tick待つ意味はない | `VerificationServerContinuation` へ置換 |
| VS-55/56/57 | 起動 `+1`、restart chunk preload後の40tick待ち | 起動 `+1` はcontinuation。40tickは再起動後のentity section反映を待つ実待機 | 起動は `VerificationServerContinuation`、40tickは `VerificationTickScheduler` で正確に待つ。suite固有のpending counterはschedulerへ集約 |
| VS-33 | tick30まで明示カウンタ後の `+1` | 30tick待ち本体は既にtick counterで、最後の `+1` はcontinuation | `VerificationServerContinuation` へ置換 |
| DiscardHeapService | 投棄sync後 `+1` | 検証ではなく本番。新規実体がentity sectionへ見えるまで待つ意図だが即時実行になりうる | `onServerTick` 内の `PENDING_OWNER_SYNCS` カウンタへ置換。pending実体生成の次tickに冪等syncする |

## 追随修正

### VS-18 fresh entity可視性

真のtick待ちへ直したことで、VS-18では従来の即時実行へ依存していた検証手順が1件露呈した。
配達実体を `syncNow` で作った同じtickに64個投入してdegradeすると、visible entity scanがまだそのfresh entityを返さず、`status=degraded active=0 placementRows=0 entity=false` だけがFAILした。
本番ではプレイヤー操作が同tickへ連続することはなく、hidden terminal実体はjoin/reconcileで表示前に抑止されるため、ここでは検証手順側を修正した。
配達アンカー周辺をforced chunkかつ `ENTITY_TICKING` へ明示し、pusher実体の生成後に1tickまたいでからdegradeする。
これは E38（fresh entityの即時lookupを前提にしない）と同じ型であり、新規 checklist 項目は増やさず既存項目の適用として扱う。

### VS-37 restart entity section readiness

修正前の全件再起動回帰では、VS-37 verifyが `pass=49 fail=1` で `再起動後も配置実体が重複なく1件へ読み戻される count=2` だけ落ちた。
VS-37は `TickTask` 直接利用こそ無かったが、配置chunkをforceして `getChunk` するだけで、保存entityが `PersistentEntitySectionManager` へ載るまで待っていなかった。
これはD192の再発なので、配置chunkを明示的に `ENTITY_TICKING` へし、`areEntitiesLoaded` またはtimeoutまで検証開始を遅らせるようにした。
復元漏れを防ぐためforced chunkの復元も `finally` へ寄せた。修正後のVS-37 restart regressionは `write pass=4 fail=0`、`verify pass=50 fail=0` だった。

### VS-07 generation continuationの誤分類

初回はchunk生成の `+1` も実待機とみなして `VerificationTickScheduler` へ寄せたが、全件通常回帰でVS-07が `pass=29 fail=1` となった。
計測値は `chunks=148 p95=68.77ms worst=86.99ms generationMSPT=16.93ms` で、直列単独再実行でも `p95=66.49ms` と再現した。
JFRを読むと、x6〜x10のchunkで `minecraft:noise` が23〜58msへ膨らみ、7chunkで `minecraft:full` が2回記録されていた。
一方、main `cd65ca9` の対照実行は `p95=10.93ms worst=26.23ms` で重複fullは0件だった。

原因は、1tickの間隔によって「予備生成で依存chunkまで進んだがまだ対象chunkとして要求されていないchunk」が无人検証ワールドでunloadされ、後で再生成されることだった。
この `+1` はgeneration待ちではなく、ServerStartedEventや `CompletableFuture` callbackから次処理へ進める同一tick continuationだった。
region ticketで広く保持する案も試したが、今度は保持対象の並列生成が増えてp95が1500ms級へ歪んだため不採用とした。
そこで `VerificationServerContinuation` を追加し、現在tickのqueueへ戻す元の実効動作を明示化した。
修正後の対象回帰はVS-07 `pass=30 fail=0`、`chunks=148 p95=15.62ms worst=27.84ms generationMSPT=10.56ms`、VS-08/09/10/13/52を含む6件 `ALL PASS` となった。

## 検証証跡

- VS-17: `pass=22 fail=0`。`[VS-17] 捨て場検証の初期待機が即時実行されず5tick以上またぐ elapsed=5: PASS` が、修正前の即時実行ではなく実際に5tickまたいだ直接証跡。
- VS-18: 修正後 `pass=32 fail=0`。
- VS-55 restart regression: first `pass=42 fail=0`、restart `pass=7 fail=0`。
- VS-07/08/09/10/13/52 targeted regression: 6件 `ALL PASS`。VS-07は `pass=30 fail=0`、`p95=15.62ms generationMSPT=10.56ms`。
- 全件通常回帰: 50件 `ALL PASS`。VS-07は `pass=30 fail=0`、`p95=10.35ms generationMSPT=10.43ms`、VS-17の `elapsed=5` PASSを再確認。
- VS-37 restart regression（entity section readiness修正後）: write `pass=4 fail=0`、verify `pass=50 fail=0`。
- 全件再起動回帰: 11件 `ALL PASS`。VS-37は write `pass=4 fail=0`、verify `pass=50 fail=0`。

## 今後の書き方

- 検証で1tick以上待つときは `VerificationTickScheduler.schedule(server, delayTicks, runnable)` を使う。
- イベントや `CompletableFuture` callbackから次処理へ進めるだけなら `VerificationServerContinuation.run(server, runnable)` を使う。これは現在tickの `TickTask` を使うが、遅延目的ではない。未来tickの `TickTask` とは明確に区別する。
- 固定tickのrestart preload待ちも `VerificationTickScheduler` を使う。条件待ちのように単純な時限でないものだけ、各suiteの `ServerTickEvent` カウンタで状態遷移する。
- `TickTask` へ未来tickを渡す書き方は、検証・本番を問わず新規利用しない。
- `server.execute` もserver thread上では即時実行されうるため、「確実に次tick」へは使わない。現存6件は `CompletableFuture` 完了をserver threadへ戻す用途に限定する。
