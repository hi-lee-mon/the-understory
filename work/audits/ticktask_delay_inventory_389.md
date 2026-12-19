# TickTask delay 棚卸し（Issue #389）

## 結論

`server.tell(new TickTask(server.getTickCount() + N, runnable))` は、N tick後の予約実行として使えない。
`MinecraftServer.shouldRun` は対象tickを3tick以上過ぎている場合だけでなく、`haveTime()` が true の間も true を返す。
そのため余裕のあるserverでは未来tickへ書いたつもりのtaskが同じtickへ前倒し実行される。

修正前の実例は Issue #389 本文のVS-55記録どおり、`server.getTickCount()+40` でも `ticks=1->2` で実行された。
本PRでは検証内の `TickTask` 直接利用をなくし、待機が必要な箇所は `VerificationTickScheduler` または既存の `ServerTickEvent` カウンタへ寄せた。

## 棚卸し

| 対象 | 修正前の使い方 | 分類 | 対応 |
|---|---|---|---|
| VS-07 | 起動 `+1`、chunk逐次生成 `+1`、転移burst後finish `+2` | generation負荷分散とsettleを意図した実待機 | `VerificationTickScheduler` へ置換 |
| VS-08/09/10/13/52 | 起動 `+1`、chunk逐次生成 `+1` | server tickをまたぐ逐次生成を意図 | 同上 |
| VS-17 | 起動 `+5`、投棄後 `+5`、集約sync後 `+12`、再投棄後 `+2` | 実体同期・world状態settleを意図した実待機 | 同上。初回5tick待機が実際に経つ断言を追加 |
| VS-18 | 起動 `+5`、初期投棄後 `+4`、配達sync後 `+10`、再投棄後 `+2` | 配達再構成・world状態settleを意図した実待機 | 同上 |
| VS-14/53/54/55/56/57/58/59 | 起動 `+1` のみ | 起動直後の1tick受け渡し。段階待ち本体は各suite側のtick counterまたは同期処理 | `TickTask` を残さないため `VerificationTickScheduler` へ置換 |
| VS-33 | tick30まで明示カウンタ後の `+1` | 起動受け渡しのみ。本体の待機は既にtick counter | 同上 |
| VS-55 | restart chunk preload後の40tick待ち | すでに `ServerTickEvent` カウンタ修正済み | 起動受け渡しだけscheduler化し、説明コメントを現行仕様へ更新 |
| DiscardHeapService | 投棄sync後 `+1` | 検証ではなく本番。新規実体がentity sectionへ見えるまで待つ意図だが即時実行になりうる | `onServerTick` 内の `PENDING_OWNER_SYNCS` カウンタへ置換。pending実体生成の次tickに冪等syncする |

## 今後の書き方

- 検証で1tick以上待つときは `VerificationTickScheduler.schedule(server, delayTicks, runnable)` を使う。
- 条件待ちやrestart preload待ちのように単純な時限でないものは、各suiteの `ServerTickEvent` カウンタで状態遷移する。
- `TickTask` へ未来tickを渡す書き方は、検証・本番を問わず新規利用しない。
- `server.execute` もserver thread上では即時実行されうるため、「確実に次tick」へは使わない。
