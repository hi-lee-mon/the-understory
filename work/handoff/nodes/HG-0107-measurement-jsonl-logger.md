---
{
  "id": "HG-0107",
  "title": "行動・性能・イベント計測ロガー",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "Issue #244/#245/#248 HG-0107a/b/dが完了。次は依存順にIssue #246/#249/#250/#251へ進み、#247と#252は依存完了後に実装する",
  "priority": 55,
  "issues": [243, 244, 245, 246, 247, 248, 249, 250, 251, 252],
  "prs": [253, 254, 256, 258],
  "refs": [
    "docs/41_playtest_plan.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0106"
    },
    {
      "rel": "next",
      "target": "HG-0108"
    }
  ]
}
---

# 行動・性能・イベント計測ロガー

## 要点

監査問題06。docs/41 §3.2-2・§6.6の48イベントが48/48未実装であり、L2/L3判定の分母を作れない。Issue #243の設計レビューと実装分割は完了。Issue #244 HG-0107aで、後続イベント実装が乗る計測基盤・session lifecycle・公開gate・privacy lintを実装済み。Issue #245 HG-0107bで転移・死亡・招待状・環礁来訪と異物発見proxyを実データへ接続し、`PlayerMeasurementState` schema v2で島訪問/異物発見dedupを保持する。Issue #248 HG-0107dで気づき・拾得・momentを実成功点へ接続し、26 M-ID trigger tableとpickup写像lint、schema v3のmoment/first view dedupを入れた。正典変更は不要と判断した。

## 設計結果（Issue #243）

推奨案は「サーバー権威JSONL基盤＋必要最小のclient echo＋catalog/lint/集計script」。主要契約は次のとおり。

1. `MeasurementService` は `MinecraftServer` ごとの実体とし、`MeasurementEvents` catalogと `emit` 1入口へ集約する。ゲーム正本へログは保存せず、必要最小の発火状態だけ typed `PlayerMeasurementState` attachment schema v1 へ持つ
2. session fileは `{tester_id}_{session_id}_{build}_{seed}.jsonl`、APPENDのみ。再接続でmetaを重複させず、通常logout/server stopを `player.quit` と誤変換しない。終端は個人chapter clear後のlogoutか運用確定だけ
3. client helloを最大100 tick待ち、初期session行をbufferする。早期切断ではlogin/logoutを落とさず、再接続ごとに `config.state`→`session.login` を書く
4. writerは単一writer thread・queue上限・drop計測・writeごとflush・server stop drain。partial lineは集計で欠測扱いする
5. privacyは匿名ID/fallback擬似IDへ限定し、UUID・player名・Discord ID・自由長文をJSONLへ書かない
6. 三段ゲート（config・JVM property・build marker）でだけ有効化し、measurement payloadはoptional登録、送信前にchannel確認、本番OFFではcommandも出力も発火させない
7. client echoは `fps_sample/ui_bind_close/inspect_lore/se_fired/sync_echo` のwhitelistだけ。自由JSONは受けない
8. `multi.event.sync` はclient OS時計を使わず、server単一の単調時計とecho RTTで推定する
9. zone idは計測用の安定ID。共同堆積plotと正式な自分の捨て場を分け、M-00-3/`discard.first_view` は共同堆積plot、M-V-3/`discard.generated` は正式な自分の捨て場側へ寄せる
10. 迷子判定の正典適合は計測へ混ぜず、独立Issue NAV-01で修正する。HG-0107cはその修正済み判定へ接続するだけにする
11. `foreign.discovered` は生成/所有者紐付ではなく、共有異物の近接発見、個別保証/culminated異物の初回近接・接触proxyで出す
12. boss幕間は正典enumを変えず `result=flee` + `data.end_state=interlude` とする
13. `perf.gen` のwall latencyを `ms_per_chunk` へ偽装しない。厳密per-chunk CPUは初期スコープではjustified_deferredとし、T-1判定保留リスクを残す

## 実装Issue分割

- Issue #244 HG-0107a：計測基盤・session lifecycle・公開gate——**完了（PR #254）**
- Issue #245 HG-0107b：転移・死亡・招待状・環礁来訪——**完了（PR #256）**
- Issue #246 NAV-01：迷子判定の正典適合（計測と並行するgameplay修正）
- Issue #247 HG-0107c：navigation計測。NAV-01依存
- Issue #248 HG-0107d：気づき・拾得・moment——**完了（PR #258）**
- Issue #249 HG-0107e：ボス・結末
- Issue #250 HG-0107f：没腐度・長期観測
- Issue #251 HG-0107g：client echo・performance・multi sync
- Issue #252 HG-0107h：catalog/lint・集計script・最終証明。全件完了後

実施順は #244 を先頭にしつつ、#246 NAV-01と #245/#248/#249/#250/#251 を並行可能な作業列として扱う。#247だけはNAV-01依存、#252は全件完了後。PR競合を避けるため実際のマージは直列で進める。依存グラフは `a→(b,d,f,NAV-01)`、`NAV-01→c`、`d→e`、`(b,e)→g`、全件→h。


## HG-0107aの実装結果（Issue #244 / PR #254）

`MeasurementService` を `MinecraftServer` 単位の計測入口として実装し、server権威の append-only JSONL writer、session lifecycle、三段ゲート、optional measurement payload、client hello、共通 `ZoneResolver`、`PlayerMeasurementState` schema v1、観測運営コマンド、privacy lint、posthoc追記scriptを入れた。計測は `config.enabled`・`-Dunderstory.measurement.playtest=true`・Gradle生成marker `playtest=true` の3条件が揃ったときだけ有効で、OFF時はcommand・JSONL出力・client echo送信を起動しない。

session fileは `{tester_id}_{session_id}_{build}_{seed}.jsonl`、SERVER fileは `SERVER_SERVER_{build}_{seed}.jsonl`。先頭有効行が `session.meta` でない既存fileへは追記せず、終端後はposthoc行があってもclosedと判定する。writer busyでprobeできなかった場合やprobe未確定の退出・再接続ではsessionを永久rejectせず、predecessor chainで前世代を確定してから新しいloginを書く。client helloは最大100 tick待ち、初期行はlogin時刻とlogin時点のdimension/pos/zoneを使い、早期切断では `missing_disconnect` としてlogin/logoutを落とさない。

JSONL top-levelは `ts/event/tester_id/session_id/build/seed/dim/pos/layer/data` に限定し、`dim=reality/country/other`、other時だけ `data.dimension_id` を持つ。event sourceやbroadcast IDは `data` 内へ入れる。client payloadは自由JSONを受けず、hello/control/event/sync markerをoptional登録し、送信前にchannel確認する。network VERSIONは既存payloadをbaseline `"1"`、measurement payloadを `"2"` へ分けた。

検証は VS-39 gate matrix `pass=65 fail=0`、privacy lint `PASS files=6`、build PASS、VERIFYなしproduction startup smoke PASS、通常回帰 `vs28 pass=69/vs35 pass=90/vs36 pass=138 fail=0`、再起動回帰 VS-35 `first pass=90/restart pass=67`・VS-37 `write pass=4/verify pass=36` いずれも `fail=0`。save schema lint、handoff graph、placement selftest、measurement privacy selftestもPASS。CI buildとDevin Reviewは最終HEAD `ccb6d9a` でPASS、Devin Reviewは新規指摘0件。

残る前提は、echo handler本体・rate limit・perf/domain event hook・集計script最終版が #245〜#252 の範囲であること、fixtureのfake playerはserver player listへ入らないため `player_count` の実人数挙動は実client/multiplayer検証側で確認すること、計測クラスの物理的配布分離は公開準備問題側の範囲であること。

## HG-0107bの実装結果（Issue #245 / PR #256）

`TransferService`・`ForeignChunkService`・`DeathRespawnService` の成功点へ `session.start`、`transit.enter/exit`、`respawn.point`、`player.death` を接続した。routeは `dustbin_self/dustbin_large/foreign/joint_bin/respawn`、owner関係を `data.owner_relation` に残し、foreign片道へ復路を作らない。死亡は没腐加算前に記録し、player killerはtester IDまたはfallback擬似ID、entity killerは種別だけを書く。`invite.fired` は `named_first_insert/cumulative_64/foreign_direct` へ分類し、event bus経路でfixture化した。

`foreign.discovered` は生成/所有者紐付では発火しない。共有異物はgameplayの発見者追加成功点 `markDiscovered` へ接続し、個別保証/culminated異物は視認対象となった後の初回近接・接触proxyで発火する。`discovery_basis=proximity_proxy/contact` を残し、raw UUIDを含むsite idはzone表現側で `personal_self/personal_other/culminated_self/culminated_other` へ匿名化する。`isle.visit` はreef zone入域ごとに発火し、`PlayerMeasurementState` schema v2の `isleVisits/currentIsle/foreignDiscoveries` で再起動跨ぎの初回/再訪と異物発見dedupを保持する。v1保存データは新規field既定値で読める。

レビュー修正として、emit/enqueue失敗時に永続dedupだけ進めないこと、JSONL scanをstreaming化してI/O失敗を成功cacheへ確定しないこと、probe未確定の前世代sessionでも `session.start` dedupを引き継ぐこと、共有異物を半径scanの二重実装ではなくgameplay発見成功点へ接続することを入れた。checklistへD102/D103を追加した。

検証は VS-40 `pass=25 fail=0`、VS-40再起動 write `pass=25 fail=0`/verify `pass=8 fail=0`、VS-39 matrix `pass=67 fail=0`、関連通常回帰 `vs03/vs04/vs05/vs07/vs20/vs27/vs28/vs29/vs35/vs36` ALL PASS、`scripts/gradle-run.sh build` PASS、save schema/handoff graph PASS。privacy lintもPASS。CI buildとDevin Reviewは最終HEAD `6142e05` でPASS、Devin Reviewは新規指摘0件。

残る前提は、転移measurementのhookは転移成功時点のイベントであり、既に国内へいる状態で計測を開始した場合の過去到着を遡らないこと、`foreign.discovered` はserver観測proxyであって主観的な気づきそのものではないこと、writer queueの非同期的なdisk failureまではemit時点で保証しないこと。いずれもdocs/41の行動proxy/欠測運用の範囲で後続Issueの集計・観察へ渡す。


## HG-0107dの実装結果（Issue #248 / PR #258）

`DiscardSiteService` の正式な自分の捨て場生成確定点へ `discard.generated`、共同堆積の自分の区画への距離14m・視線dot・line of sight・40tick滞留proxyへ `discard.first_view` を接続した。`SalvagePickupService.tryPickup` 成功点で `item.pickup` を出し、配置ID→category/location_idを `measurement_item_pickup_map.json` から引き、自分の捨て物はowner UUID一致だけを `discard.repick` として記録する。`choice.small` は正典の小選択へ限定し、投棄操作や命名台ではなく、`left`=窪地を未完のまま離れる/初回帰還時に自分の物を置いてくる、`repicked`=序章の自分の物を拾い直す、`named`=ノミへ名札を使う確定点へ接続した。

26件のM-IDを `measurement_triggers/chapter01.json` へ写し、HG-0107d担当16件はOP/序章/探索系momentとして発火させ、HG-0107e担当10件は `owner="hg0107e"` のhook指定として残す。lintはdocs/40 §1.3との過不足、未知ID、pickup配置欠落、anchor参照切れをfailにし、悪例selftestもCIへ入れた。`PlayerMeasurementState` schema v3はfired momentとfirst view dedupを保持し、v2保存は新規field既定値でmigrationする。first view本体が受理済みでmoment emitだけ失敗した場合は、発生時点でnamed由来物経路だった資格をruntime retryへ限定し、後から条件を満たしただけの人へ遡及発火させない。

検証は VS-41 `pass=15 fail=0` / privacy lint PASS、VS-41再起動 write `pass=15 fail=0` / verify `pass=5 fail=0` / privacy lint PASS、VS-39 matrix `pass=67 fail=0`、VS-40 `pass=25 fail=0`、関連通常回帰 `vs20/vs21/vs23/vs28/vs35/vs36` ALL PASS、`scripts/gradle-run.sh build` PASS、save schema lint PASS（15 SavedData/9 attachments）、handoff graph PASS（33 nodes/0 warnings）。measurement content lint/selftestもPASS。CI buildとDevin Reviewは最終HEAD `4b0a526` でPASS、Devin Reviewは新規指摘0件。実装レビューでは複数tick fixtureのfinish遮断（E28）、first view retryの遡及発火（D104）、trigger lintの参照切れ見逃しを修正した。

残る前提は、`M-00-7` が最初に記録された小選択で発火する実装解釈であること、`M-01-2` のfixtureは根の開放条件全体でなく成功点adapterでmoment発火を確認すること、`M-00-5` はオンラインで居合わせた参加者への個人到達として記録しオフライン参加者へ遡及しないこと。`tx00_cip01_rune_fragment` はloreを持つ稀少品として `treasure` へ分類し、集計script側で再分類できるよう写像表だけを正本にした。

## レビュー結果

- 設計レビューr1：48イベント個別表、network/公開build gate、マルチ時計同期、session再接続、`perf.gen` の非偽装、Issue分割依存を指摘
- 設計レビューr2：M-00-3と正式な自分の捨て場の逆転、`ms_per_chunk` へのwall latency混入、HG-0107cへのgameplay修正内包、hello待機中切断/再接続、M-ID担当境界、集計安全側ガードを指摘
- 追加自己レビュー：`foreign.discovered` の生成時紐付誤発火、boss幕間の正典enum外result、session meta先頭破損時の追記停止を修正
- 最終レビュー：指摘0件で受理。NeoForge 21.1の `NetworkRegistry.hasChannel` 正確なAPIシグネチャはHG-0107a実装時に型定義で確認する
- checklistへD93/D94/D95を追加済み
