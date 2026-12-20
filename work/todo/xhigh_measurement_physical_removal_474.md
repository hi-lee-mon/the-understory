# x-high TODO — Issue #474 measurement実装classの公開jar物理除去

> このファイル1つを起点に、ローカルのx-highセッションがIssue #474の設計を再開できるようにする。対象は**measurement物理除去の方式確定、保存/network/build/検証境界の設計、最初の実装Issue起票まで**である。mainセッション側で結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #474、measurement packageの削除、measurement network payload削除、`MeasurementClientState`削除、measurement resource/catalog削除、production gameplay hook抽象化、`PlayerMeasurementState` attachment/保存migration、public/playtest build分離、measurement release gateの意味変更を行うエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装・build構成変更・save schema変更へ進まず停止する。**

例外：登録guardやrelease gateの明確なbugで、物理除去や保存意味を変えない修正は別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #474へ確定コメントがある
- 採用案が、現行hardened inclusionを否定しない理由つきで確定している
- production hook、measurement実装、client echo、network payload、save attachment、build artifact、verificationの境界が分かれて定義されている
- public jarに何を残し何を残さないかがclass/package単位で書かれている
- 既存saveの `player_measurement` attachment方針が、現行saveの読み込み実験またはNeoForge仕様確認に基づいて書かれている
- playtest buildでVS-39〜45・VS-60などmeasurement検証を維持する方法が書かれている
- 最初の実装Issueが起票されている。変更不要という結論なら、その理由と公開リスク判断が記録されている
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #474はmeasurement contract・公開build境界・network payload・保存schema/migration・Gradle build構成・本番gameplay hookを跨ぐ。2026-12-19確定のx-high設計ゲート対象である。現行の正式判断は「classは残すが公開buildでは収集経路を登録しない」hardened inclusionであり、単純な物理除去はこの判断とsave互換を壊しうる。mainセッションや実装都合でsourceSet分離を先取りしない。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0112
   python3 scripts/handoff_graph.py brief HG-0335
   python3 scripts/handoff_graph.py brief HG-0107
   python3 scripts/handoff_graph.py brief HG-0304
   python3 scripts/handoff_graph.py brief HG-0342
   ```
4. GitHub Issues/PR
   ```bash
   gh issue view 474 --comments
   gh issue view 475 --comments
   gh issue view 415 --comments
   gh pr view 418 --comments
   gh issue view 436 --comments
   gh pr view 437 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue/PR本文とコメントを読む。
5. 正典・運用docs
   - `docs/76_security_supply_chain.md`
   - `docs/43_release_plan.md`
   - `docs/41_playtest_plan.md`
   - `docs/78_client_performance_measurement.md`
   - `docs/30_adr/0009_performance_policy.md`
6. 実装・検証
   - `mod/src/main/java/com/understory/MeasurementRuntime.java`
   - `mod/src/main/java/com/understory/TheUnderstory.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementGate.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementService.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementGameplayService.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementContent.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementCommands.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementConfig.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementEvents.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementSessionFile.java`
   - `mod/src/main/java/com/understory/measurement/MeasurementWriter.java`
   - `mod/src/main/java/com/understory/client/MeasurementClientState.java`
   - `mod/src/main/java/com/understory/client/UnderstoryClient.java`
   - `mod/src/main/java/com/understory/client/OriginTooltipHandler.java`
   - `mod/src/main/java/com/understory/network/UnderstoryNetwork.java`
   - `mod/src/main/java/com/understory/network/MeasurementControlPayload.java`
   - `mod/src/main/java/com/understory/network/MeasurementSyncMarkerPayload.java`
   - `mod/src/main/java/com/understory/network/MeasurementClientHelloPayload.java`
   - `mod/src/main/java/com/understory/network/MeasurementClientEventPayload.java`
   - `mod/src/main/java/com/understory/attachment/PlayerMeasurementState.java`
   - `mod/src/main/java/com/understory/attachment/UnderstoryAttachments.java`
   - `mod/src/main/java/com/understory/content/ContentDefinitions.java`
   - `mod/src/main/java/com/understory/content/UnderstoryContentManager.java`
   - `mod/build.gradle`
   - `mod/src/main/resources/data/understory/measurement_item_pickup_map.json`
   - `mod/src/main/resources/data/understory/measurement_sound_catalog.json`
   - `mod/src/main/resources/data/understory/measurement_triggers/chapter01.json`
   - `mod/src/main/resources/data/understory/measurement_triggers/chapter02.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter01_moon_forest.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter02_unread_harbor.json`
   - `scripts/check_measurement_release_gate.py`
   - `scripts/check_release_package.py`
   - `scripts/run-vs39-measurement-foundation.sh`
   - `scripts/check_measurement_content.py`
   - `work/measurement/event_contract.json`
   - `work/measurement/event_classification.json`
7. このTODOがmainへ入った後の状態を起点にする。

## 1. 正典と現行実装

### 1.1 現行の正式判断（最初に尊重する）

- measurement実装classは現行アルファ期の公開jarへ残す
- 残す理由は、production gameplay hookが広く入り、`PlayerMeasurementState` が保存互換へ関わるため
- 公開buildではmeasurement listener、measurement payload、client計測経路を登録しない
- playtest buildかつmeasurement class存在時だけ登録する
- measurement payloadはoptional channelなので、public clientとplaytest serverが混ざっても接続拒否へ変えない
- `MeasurementRuntime` がbuild/version/commit/playtest判定の単一正本
- `scripts/check_measurement_release_gate.py` はmarkerだけでなく、登録guard・順序・baseline payload巻き込み・client guardをstatic検査する
- VS-39はmock connectionの `NetworkPayloadSetup` からmeasurement payload登録有無とversion `2` を確認する

この判断を覆す場合は、覆す理由と公開リスク低減の根拠を書く。単に「classが残っているのは嫌だから」では不十分。

### 1.2 現行の物理的依存

2026-12-20時点の棚卸し：

- `MeasurementService.` / `MeasurementGameplayService.` のgrep一致行はmeasurement package外に161件ある。これは一意な呼出し数ではなく、marker文字列・network登録・コメントを含みうる概数である
- そのうちverify配下は62件、verifyを除くproduction側は99件である。99件をそのままgameplay hook数と読まず、x-highで実呼出し・登録・marker文字列へ分類する
- verify外の主な参照集中は `TransferService` 16件、`MoonWolfService` 12件、`ForeignChunkService` 9件、`ChapterEndingService` 9件、`MolderEconomyService` 8件、`UnreadShipEncounterService` 8件である
- `MeasurementClientState` への参照はlistener登録だけでなく、`OriginTooltipHandler` のtooltip処理からもある
- `TheUnderstory` のmeasurement listener登録は3つのguard済みblockに分かれている
- `UnderstoryNetwork` ではbaseline payloadをversion `1`、measurement payloadをversion `2` optionalとして登録する
- measurement content reloadもplaytest専用listenerとして登録される

物理除去でmeasurement classを単純削除すると、guardされた登録だけでなく、production gameplay内の直接static callがclassloading/linking failureになりうる。したがってhook抽象化なしの削除は成立しない。

### 1.3 保存依存

- `PlayerMeasurementState` は `player_measurement` attachmentとして登録される
- `schemaVersion` は `CURRENT_SCHEMA_VERSION = 3`
- `copyOnDeath` があり、client同期はない
- `firedMoments`、`isleVisits`、`foreignDiscoveries`、`currentIsle`、`discardFirstView`、`uiBindOpen`、`uiBindOpenedWallMs`、unknown fieldsを保持する
- legacy migrationとmalformed tagの修復検証がVS-39にある
- measurement側はこのstateをdedup/session跨ぎ連続性へ使う
- 現行のgameplay本体がこのstateを意味決定へ読む証拠は見つかっていないが、x-highで再確認する

### 1.4 resource/content依存

- `mod/src/main/resources/data/understory/measurement_item_pickup_map.json`、`measurement_sound_catalog.json`、`measurement_triggers/chapter01.json`、`measurement_triggers/chapter02.json` がある
- chapter01/chapter02のproduction content JSONには `measurement_trigger_files` と `measurement_hooks` がある
- planned章やtest章にも `measurement_trigger_files` のschema fieldがある
- `check_content_definitions.py` は `measurement_trigger_files` をverification用keyとして扱う。つまりgameplay正本そのものではなく、検証/計測へ渡すmetadataである可能性が高い。ただしx-highで実使用経路を確認する
- したがってmeasurement resource/catalog除去はjar内class除去より広く、content registry schemaとlintへ触れる。inert metadataを残すか、measurement専用resourceへ分離するかを決める必要がある

### 1.5 measurementの検証依存

- VS-39はfoundation/matrixとpayload登録境界を見る
- VS-40はgameplay measurementとforeign discovery、再起動write/verifyを見る
- VS-41はdiscovery measurement、VS-42はboss/ending measurement、VS-43はnavigation measurement、VS-44はclient performance measurement、VS-45はmolder measurementを見る
- VS-60はChapter2 measurement rowsとpositive measurement検証を持つ
- measurement contract/event catalog/privacy lintはfast gateへ入っている
- measurement完全除去後も、playtest buildではこれらの検証が意味を保つ必要がある

## 2. 目的

Issue #474を、実装Issueへ移せる精度まで確定する。対象は次の7つ。

1. public jarから物理的に外す対象をclass/package単位で決める
2. production gameplay hookをmeasurement実装から切り離す方法を決める
3. `PlayerMeasurementState` attachmentと既存saveの扱いを決める
4. public clientとplaytest server混在のnetwork互換性を決める
5. playtest buildでmeasurement検証を維持するbuild構成を決める
6. public jarにmeasurement実装がないことをruntime/lintで証明する方法を決める
7. 段階分解した最初の実装Issueを起票する

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 第一候補は「製品側に小さい観測port/no-op境界を置き、measurement本体はplaytest側から実装を注入する」方向である
- `MeasurementGameplayService` は既に多くのhookが呼ぶfacadeに近い。実装classを消すのではなく、製品側API/no-op shellとplaytest側実装へ分ける方が、99件の直接参照を一度に書き換えるより差分を抑えられる可能性がある
- `MeasurementClientState` についても、client gameplay/表示側からの直接呼出しを小さいclient観測portへ寄せる必要がありそうである
- `PlayerMeasurementState` は保存schema型として残し、measurement収集実装とは分離する案が有力である。ただしmeasurementデータを公開buildへ残す意味と privacy 解釈を確認する必要がある
- measurement payloadはpublic buildに無くてもoptional設計の意味が保てる可能性があるが、混在時のネゴシエーション実挙動を確認する必要がある
- measurement resourceはinertなmetadataとactiveな収集実装を分けて考える必要がある。章JSONの `measurement_hooks` / `measurement_trigger_files` はgameplay側facadeへhook名を渡す入力でもあるため、実装class除去と同じ扱いで消せるとは限らない
- GradleのsourceSet分割だけでは、production classがmeasurement classを直接参照している限りcompileもruntimeも成立しない。hook抽象化が先である

## 3. 現時点で確定している前提（壊さない骨格）

- 公開buildで無同意計測を行わない
- 公開buildでmeasurement listener/network/client経路を登録しない現行境界を、設計確定前に弱めない
- measurement payloadを必須channel化しない
- baseline payloadをmeasurement guardへ巻き込まない
- 既存saveを migration なしで読めなくしない
- measurementはgameplayの進行判定へ使わない。観測専用に留める
- playtest buildでは引き続き行動計測とVS検証が動く
- event contract/privacy lintの意味を弱めない
- 実client手動計測はHG-0111のユーザー作業であり、この設計で代替しない

## 4. x-highで必ず詰める未決論点

1. public jarから外す対象は `com.understory.measurement` だけか、measurement payload4種、`MeasurementClientState`、measurement専用resource/catalogまで含めるか
2. `PlayerMeasurementState` はmeasurement実装か、save互換schema型か。どちらと定義するか
3. `player_measurement` attachmentをpublic buildでも登録し続けるか。登録をやめる場合、既存saveに残ったattachmentをNeoForgeがどう扱うか
4. attachment登録を残す場合、空のdedup stateが公開saveへ増え続けることを許すか。新規saveでは書かない方法があるか
5. production gameplay hookの直接参照99件を、facade注入、interface化、event bus、observer object、生成コードのどれで外すか
6. `MeasurementGameplayService` を製品側API/no-op shellとして残し、playtest側実装をdelegateする案は可能か。class名を変えずにbuild差分を作れるか
7. facade delegateのinstallタイミングはmod construction、server starting、static initのどこが安全か。install忘れをどう検知するか
8. production hookがmeasurement implementation不在でもclassloading failureしないことを、どのruntime smokeで証明するか
9. `MeasurementService` への直接参照をfacadeへ寄せるか、`MeasurementService`自体も製品側no-op shellへするか
10. `MeasurementClientState.noteInspectLore` を `OriginTooltipHandler` から切る方法は何か。client側もserver側と同じportを使うか
11. playtest実装注入をservice loader、static installer、sourceSet差し替え、class shadowingのどれで行うか。class shadowingは避けるべきか
12. measurement payload classがpublic jarに無い場合、optional channel未対応peerとの混在が本当に接続拒否にならないか。NeoForge/network仕様または実験で確認する
13. public client + playtest server、playtest client + public server、public client + public serverの3組合せをどう検証するか
14. measurement payload version `2` optionalの現行意味を変えないで済むか
15. measurement event listenerをplaytest専用sourceSetへ移す場合、TheUnderstoryの3 guardは残るか。guard自体を整理するか
16. measurement content reloadをplaytest側へ残す方法は何か
17. verify配下の62件はproduction分離後どうするか。verifyは公開jarから除外済みでも、compile依存がある
18. measurement resource/catalogをpublic jarから外すか。外す場合、content JSONの `measurement_trigger_files` / `measurement_hooks` とcontent definitions lintをどう整合させるか
19. playtest buildはpublic jarへmeasurement追加jarを重ねるのか、別のplaytest jarを作るのか。release artifactの命名とmods metadataはどうするか
20. sourceSet分割、multi-module、single source＋facade、bytecode除外、現状維持の少なくとも5案を比較する
21. bytecode除外やjar post-processingは避けるべきか。避ける理由を明記する
22. `MeasurementRuntime.measurementClassesPresent()` はclass不在が普通になった後も必要か。markerだけの判定へ縮退できるか
23. `check_measurement_release_gate.py` はclass不在をfailにする現行前提をどう変えるか。public jarではabsence、playtest jarではpresenceを検査する二面にするか
24. measurement contract/event catalog/privacy lintはpublic repoへ残すか。公開jarへの同梱とrepo内検証資産を分けるか
25. hook抽象化でgameplay eventの発火タイミングがずれないか。特にtick順・login/logout・death/respawn・sound eventの順序をどう保存するか
26. measurementがgameplayへ与えるtickコストを、public buildで完全に0へできるか。facade呼出し自体の微コストは許すか
27. facadeのmethod群をどう整理するか。現行public static APIをそのまま残すと太い。event envelope化するか、用途別portへ分けるか
28. `PlayerMeasurementState` のdedup stateはplaytest buildでだけ更新されるべきか。public buildで同じsaveをplaytest buildへ戻したとき連続性を保つか
29. save migrationが必要な場合、schema_version 4へするか、attachmentをlegacy読み込み専用にするか。unknown fieldsの扱いはどうするか
30. VS-39〜45・VS-60をplaytest profileで実行する際、通常回帰とmeasurement回帰のどちらへ入れるか。公開buildの全件回帰ではmeasurement absenceを確認するか
31. 段階1をどこへ切るか。例：facade導入のみでclass同梱を維持 → hook移行完了 → playtest分離 → public absence gate、のような逐次 migration が必要か

## 5. やること（TODO）

- [ ] 上記の現行境界と依存を読み、Issue #474の結論材料を作る
- [ ] verify外99行の参照を分類する。少なくとも実gameplay hook、listener/network登録、marker文字列、state read/write、sound/client echo、foreign/perf補助、コメント/誤検出へ分ける
- [ ] `PlayerMeasurementState` attachmentをpublic buildで登録しない場合の既存save挙動について、NeoForge docs/codeまたは最小実験で確認する。推測で書かない
- [ ] measurement payloadが片側に無い場合のoptional channel挙動を、NeoForge docs/codeまたは最小実験で確認する。推測で書かない
- [ ] sourceSet分割、multi-module、single source＋facade、bytecode除外、現状維持hardened inclusionを比較し、推奨案を選ぶ
- [ ] public jarに残すclass/resourceと外すclass/resourceを表にする
- [ ] save migration/後方互換方針、network互換方針、playtest検証維持方針、公開absence証明、段階分解を書く
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #474または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueを起票する。チケットレビューを最低3回行い、3回目でもクリティカルでなければ実装へ進める運用を明記する。変更不要という結論なら、その理由と現行hardened inclusionで十分という公開リスク判断を書く
- [ ] Issue #474へ確定コメントを残す。何が確定し、何を対象外へ残したか、次のIssueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。HG-0112とHG-0335へ参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_measurement_release_gate.py check
  python3 scripts/check_measurement_release_gate.py selftest
  python3 scripts/check_measurement_contract.py check
  python3 scripts/check_measurement_contract.py selftest
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- main/通常エージェントが結論を先取りしない
- measurement packageやpayloadをhook抽象化なしで削除しない
- `PlayerMeasurementState` をsave migration方針なしで削除しない
- optional channelを必須channel化しない
- baseline payloadをmeasurement guardへ巻き込まない
- 公開buildでmeasurement listener/network/client経路を再登録しない
- bytecode strippingやjar post-processingを検証なしで採用しない
- playtest検証を消して解決しない
- 「classless化できた」ことをsource lintだけで断言しない。public jar startupと混在networkをruntime確認する
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR

## 7. 検証と品質基準

設計だけなら全件回帰は不要。ただしmeasurement release gate、measurement contract、handoff検証、fast gateは必須とする。runtime game logic・保存schema・measurement contract・network payload・build構成へ踏み込む場合は設計TODOの範囲外なので停止し、実装Issue側で全件通常/再起動回帰、public jar startup、playtest measurement matrixを必須にする。

レビューは少なくとも次の観点で1巡ずつ見る。

1. 公開buildの無同意計測防止
2. production gameplay hookのclassloading安全性
3. `PlayerMeasurementState` と既存save互換
4. optional network channelと混在client/server
5. playtest measurement検証の維持
6. Gradle/build artifactの再現性
7. measurement contract/privacy lintの意味維持
8. facade/no-opがgameplay挙動を変えないこと
9. 段階migrationが中途半端なまま公開されないこと

## 8. 成果物

完了時に少なくとも次があること。

1. measurement物理除去の採用方式とpublic/playtest境界を確定した設計正本
2. public jar残留/除去class-resource表
3. save attachment・network・検証・buildの方針
4. 最初の実装Issueまたは変更不要の根拠
5. Issue #474の確定コメント
6. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
7. 新規または更新済みhandoff node（少なくともHG-0112/HG-0335）
8. `STATE.md` 再生成結果
9. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #474のmeasurement物理除去、hook抽象化、`PlayerMeasurementState` migration、public/playtest build分離へ進まない。登録guardやrelease gateの明確なbugは、意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
