# Issue #404 再起動検証server保存停止hangの原因分析

## 結論

VS-37で1回だけ観測した保存停止hangは、generation claimの解放待ちそのものが主犯ではない。修正前の停止判定が「generation claimが0」だけを見て `halt` していたため、次のどれかが残ったまま停止処理へ入りうることが直接の欠陥だった。

- `server.execute` で次tick以降へ積まれた生成・構造通知の後処理
- chunk保存の `saveSync` 未完了
- queue sorterやlightingに残った非同期仕事
- claim取得前で、まだ `generation claim` として見えない生成task

再現ログでは、停止要求時点では `claims=0` だったのに、次tickには `claims=34390` の生成仕事が出た。旧実装はこの状態でも `halt` していた。これはIssue #404の受入条件にある「thread dumpまたは再現ログで特定」に足る再現証拠であり、単なる推測ではない。

## 再現ログ

VS-60 restartで、停止要求直後に隠れていた生成仕事が可視化されることを確認した。抜粋は次の通り。

```text
shutdown settle requested: holders=0 claims=0 pendingGenerationTasks=0 savePending=0 queueSorterLevels=0 lightWorkLevels=0 samples=[]
shutdown waits for chunk async work: holders=810 claims=34390 pendingGenerationTasks=0 savePending=810 queueSorterLevels=1 lightWorkLevels=0 samples=[understory:the_understory [28,-9]genx70, ...]
shutdown waits for chunk async work: holders=939 claims=22928 ...
shutdown waits for chunk async work: holders=897 claims=6260 ...
shutdown waits for chunk async work: holders=1564 claims=20106 ...
chunk async work settled for shutdown after 87 ticks
```

同じ欠陥はVS-37でも小さい形で出た。

```text
shutdown settle requested: holders=0 claims=0 pendingGenerationTasks=0 savePending=1 queueSorterLevels=0 lightWorkLevels=0 samples=[understory:the_understory [0,-1]save-pending]
chunk async work settled for shutdown after 7 ticks
```

この2例で、旧判定が見ていた `generation claim == 0` は停止してよい条件ではないことが分かる。

## なぜclaim 0で生成仕事が残るのか

NeoForge 1.21.1の `ChunkMap` には `pendingGenerationTasks` があり、`scheduleGenerationTask` はtaskをここへ積む。実際の生成処理は `runGenerationTasks` から始まるため、taskがpendingの間はgeneration ref countがまだ増えない。つまり「claim 0」は「生成予約も生成後処理もない」ことを意味しない。

さらに `ChunkHolder.isReadyForSaving()` は次の条件を要求する。

```java
getGenerationRefCount() == 0 && saveSync.isDone()
```

一方、`ChunkMap.hasWork()` にはlighting、pending unload、updating chunk map、POI、drop待ち、unload queue、queue sorter、ticketが含まれる。`MinecraftServer.stopServer()` はこれらが残る間、`removeTicketsOnClosing` とchunk source tickを回し続ける。旧実装はこの多層の仕事を見ず、generation claimだけで `halt` していた。

特に影響が大きいのは `BlockableEventLoop.execute` の仕様である。NeoForge 1.21.1では `scheduleExecutables()` がfalseの間、`execute` へ渡されたtaskはキューへ入らず、その場で実行される。`MinecraftServer.scheduleExecutables()` は停止開始後にfalseになるため、停止中にworker threadから `server.execute` へ戻るworldgen後処理は、server threadではなくworker thread上でinline実行されうる。

`ServerLevel.onStructureStartsAvailable` はまさに `server.execute` 経由で `structureCheck.onStructureLoad` を呼ぶ。structureCheckはmutableなmapを持ち、同期済みAPIとして設計されていない。したがって停止処理とworldgen完了が重なると、保存処理の進行そのものがserver threadの予定どおりに進まなくなりうる。MC-311528が報告する新しい版の `reentrantCount` 破壊は、この1.21.1 sourceへそのままは当てはまらないが、「shutdown中のoff-main inline実行が危険」という方向性は1.21.1のsourceでも確認できる。

## 修正内容

### 1. 停止前settleを多層化

`VerificationShutdownService` は次の全てが静穏になるまで `halt` しない。

- generation claim
- pending generation task
- saveSync未完了
- queue sorterの仕事
- lightingの仕事

`ServerTickEvent.Post` 後にserver queueがdrainされるため、静穏判定は2tick連続を要求する。1回だけの静穏では、まだserver queueへ乗っているだけのcallbackを逃しうる。

### 2. 検証終了後のgameplay進行を止める

settle中にgameplay serviceが動き続けると、待つほどworldgenやgame stateが進み、保存対象が検証終了時点からずれる。VS-56では実際に、settle中の余分な進行で `CARRIED` 状態が `INTERMISSION` へ進み、restart F11検証が壊れた。

そのため `halt` pending中はgameplay系のserver tick / player tick listenerを停止する。measurement系だけは計測器なのでgameplay進行としては凍結しないが、player measurementが保存対象へ与える影響は実質的に終了直前のごく短いtickへ限定される。

### 3. 未settleで強制haltしない

`MAX_SETTLE_TICKS` を過ぎても強制 `halt` しない。強制haltは再び保存停止hangを引き起こしうるため、serverは通常tickへ残し、runner側のtimeoutで診断を取る。これにより「たまたま落ちた」を「原因が分かる状態」へ変える。

### 4. timeout時の自動thread dump

`scripts/run-vs-restart-regression.sh` は自然終了しないserverをkillする前に、run directoryのcwdを持つJava PIDを特定し、`jcmd Thread.print`（失敗時は`jstack -l -e`）を `<log>.hang-diagnostic.txt` へ保存する。`jcmd`/`jstack` 自体も15秒で打ち切るため、診断取得でrunnerが止まらない。意図的に `UNDERSTORY_RESTART_TIMEOUT_SECONDS=10` でVS-37を走らせた動作確認では、実際にServer threadを含むthread dumpが保存された。

## 検証結果

- VS-37 targeted: PASS
- 最終全件再起動回帰: 11件 ALL PASS（workers=4 launcher=direct）
- 最終全件通常回帰: 50件 ALL PASS（workers=4 launcher=direct）
- hang診断の動作確認: PASS（意図的timeoutでthread dump取得）

## 残リスク

- 元の1回だけのVS-37 hangそのもののthread dumpは残っていない。したがって厳密には「同じhangが必ずこの経路だった」ことまでは証明できない。ただし、旧停止判定が生成後処理を残したまま `halt` しうることは再現ログで直接確認済みで、しかもその危険経路はvanilla sourceでも確認できる。今後残存hangが出た場合はthread dumpで別原因へ切り分ける。
- settle中はgameplay tickを止めるため、検証serverの保存世界は「検証終了時点に近い途中状態」になる。これはrestart fixtureとして望ましい挙動であり、本番serverへは影響しない。
- 検証が重い生成途中で終わる場合、settleに数十tickかかることがある。今回のVS-60では最大87tickだったが、hangして全検証を失うより短い。
