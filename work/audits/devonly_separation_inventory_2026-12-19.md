# dev-only verification/measurement 分離の棚卸し（2026-12-19）

## 3問

### なぜ必要か

公開jarへ検証ハーネスと検証専用データが残っている。公開サーバーで有効化できなくても、配布物にデバッグ経路・検証コード・test用コンテンツが残るほど、誤設定時の攻撃面と配布サイズが増える。HG-0112の残件であり、E6の製品環境無効化に直結する。

### ゲームへどんな面白さを与えるか

直接の演出ではないが、公開版を安心して配れる土台になる。検証機能を開発環境へ残しつつ公開物を小さく保てると、実験を恐れず増やせる。結果として章量産の速度と品質を守る。

### どこで使われるか

- `mod/build.gradle` の公開jar packaging
- `scripts/check_release_package.py` のbuild済みjar lint
- `scripts/check-production-startup.sh` と検証server回帰
- 後続の公開build/release workflow
- measurement分離の次Issue

## 現状の数値

対象jar: `understory-1.21.1-0.2.0.jar`（Issue #411後）

- `com.understory.verify`: source 73ファイル。jar内132 class entries、非圧縮約2.71MB、圧縮約1.14MB
- `com.understory.measurement`: source 10ファイル。jar内28 class entries、非圧縮約0.22MB、圧縮約0.10MB
- `com.understory.client.MeasurementClientState`: jar内2 class entries
- `placements_test`: jar内10 files
- `chapters_test`: jar内1 file
- `lore_pages_test`: jar内5 files

## 依存境界

### verify

- production側から `com.understory.verify` への直接参照は `TheUnderstory.java` だけ
- 参照は大きく3種類
  1. VS/h系列のevent listener登録
  2. `VerificationTickScheduler` と `VerificationShutdownService` のevent listener登録
  3. `addGameplayServerTickListener` / `addGameplayPlayerTickListener` からの停止settle中freeze判定
- `VerificationTickScheduler` を使うのはverify package内だけ
- `VerificationShutdownService` を使うのは `TheUnderstory` とverify package内だけ
- よってverify分離は、event登録の遅延解決とfreeze判定の橋渡しを直せば小さくできる

### measurement

- production non-verify 32ファイルが `com.understory.measurement` を参照する
- 参照はgameplay hookへ広く分散している。代表例は `TransferService`、`ForeignChunkService`、章adapter、letter、encounter、sound、network
- `TheUnderstory` もlistener登録と`MeasurementContent` reloadへ16箇所参照する
- measurementは無効時no-opになる設計だが、物理除去には本番hookの抽象化か移設が必要。1PRでverifyと同じ扱いにするのは過大

## 重要な実行経路の事実

- 現在の `scripts/check-production-startup.sh` は `runServer` を使う
- `runServer` / direct launchは `mod/build/classes/java/main` と `mod/build/resources/main` をmod folderへ渡す
- つまり公開jarからclass/resourceを除外しても、開発・検証serverには残る。検証回帰を壊さずにjarだけ小さくできる
- 反面、現在のproduction startup smokeは公開jarそのものを起動していない。jar分離後は、jarをmod folderへ使う起動確認を追加しないと、class missingを本番同様には証明できない

## 推奨する最小slice

**第1sliceはmeasurementを外さず、verify packageと検証専用content resourceだけを公開jarから外す。**

対象:

- `com/understory/verify/**` class entries
- `data/understory/understory_content/placements_test/**`
- `data/understory/understory_content/chapters_test/**`
- `data/understory/understory_content/lore_pages_test/**`

非対象:

- `com.understory.measurement` と `MeasurementClientState` の物理除去
- gameplay hookの抽象化
- measurement出力のprivacy設計変更
- 公開release workflow・署名

理由:

- verifyはproduction側の参照入口が `TheUnderstory` 1ファイルへ閉じている
- 132 class entriesとtest resourceを外せる効果が大きい
- measurementは32ファイルへhookが分散し、抽象化設計を雑にすると本番gameplayを壊す
- test resourceまで同じPRで外さないと、verify classを外しても検証専用配置・test章が公開jarへ残る

## 実装方式の推奨案

1. `GameplayHaltState` など小さい製品側bridgeを作り、gameplay tick freeze判定から `VerificationShutdownService` への直接依存を外す
2. `TheUnderstory` のverify listener登録を `registerVerificationListeners` などへ集め、verification classが存在し、かつVERIFY suiteが有効なときだけ実行する
3. `DebugCommands` はverification classが存在しない公開jarでは登録しない。`understory.debugCommands=true` を付けても公開jarで有効化しない
4. `tasks.named('jar')` でverify packageとtest resourceをexcludeする
5. `check_release_package.py verify-built-jar` で対象class/resourceが0件であることを検査し、悪例selftestを追加する
6. built jarをmod folderへ使うproduction jar startup smokeを追加する。実験済みの経路なので必須要件へする

## built jar startup実験

`serverRunClasspath.txt` から `mod/build/classes/java/main` と `mod/build/resources/main` を除き、`fml.modFolders` を `understory%%mod/build/libs/understory-1.21.1-0.2.0.jar` へ置き換えて java direct起動を試した。現行jarで起動でき、mod listへ `The Understory 0.2.0` が出て、`testPlacements=0 testPlacementSuite=none` / `testChapterOverrides=0` / 本番placements読込まで確認できた。

つまりbuilt jar startup smokeは実現可能。verify分離後も同じ経路で、公開jarだけをmod folderへ使う起動確認をstandard gateへ入れるべき。

## 残る論点

- verify listener登録をguardしていても、constant poolへverify class名は残る。通常は実行されないmethod参照なら遅延解決だが、public jar startup smokeで確認するのが確実
- measurementを将来外す場合、計測hookを本番serviceから分離するか、逆にmeasurementを公開同梱する正式判断が必要。後者ならprivacy gateを公開運用前提で再レビューする

## 結論

verify-only分離は1PRで実施可能な見込み。measurement分離は別Issueへ切るべき。次はbuilt jar startup smokeを必須要件に据えて実装Issueを起票し、チケットレビューでguard境界と検証範囲を詰める。
