---
{
  "id": "HG-0107",
  "title": "行動・性能・イベント計測ロガー",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "Issue #244〜#252 HG-0107a〜hとNAV-01が完了。48 event計測とcontract fixtureを土台に、次は章量産基盤へ進む",
  "priority": 55,
  "issues": [243, 244, 245, 246, 247, 248, 249, 250, 251, 252],
  "prs": [253, 254, 256, 258, 260, 262, 264, 266, 268, 270],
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

## 現在有効な前提
- HG-0107a〜hとNAV-01が完了し、48 event catalog・writer/privacy gate・wall時刻順集計・公開build gateがmainへ入っている。
- 計測event contract fixtureも別改善として完了し、実装語彙と集計consumerのずれはCIで止められる。
- Issue #415 / HG-0335で、公開buildではmeasurement listener・payload・client計測経路を登録しない境界が入った。playtest buildでは従来どおり3段gateとoptional payloadで計測できる。

## 残リスク
- real client GUI/物理音声/マルチ実機の証明、厳密per-chunk CPU、enhanced迷子補助、未実装没腐度effectは未完了または欠測扱いである。

## 次の行動
- 完了済み。計測eventを追加/変更するときはcontract fixtureと対象VS runtime validationを通す。listenerやpayloadを追加するときはHG-0335の登録guardとVS-39 matrixも揃える。

## 要点

監査問題06。docs/41 §3.2-2・§6.6の48イベントが48/48未実装であり、L2/L3判定の分母を作れない。Issue #243の設計レビューと実装分割は完了。Issue #244 HG-0107aで、後続イベント実装が乗る計測基盤・session lifecycle・公開gate・privacy lintを実装済み。Issue #245 HG-0107bで転移・死亡・招待状・環礁来訪と異物発見proxyを実データへ接続し、`PlayerMeasurementState` schema v2で島訪問/異物発見dedupを保持する。Issue #248 HG-0107dで気づき・拾得・momentを実成功点へ接続し、26 M-ID trigger tableとpickup写像lint、schema v3のmoment/first view dedupを入れた。Issue #249 HG-0107eでボス戦・結末綴じ・村系momentを実state遷移と実演出発火点へ接続した。Issue #246 NAV-01で迷子判定を正典の場所系列zoneと発火条件へ適合させ、Issue #247 HG-0107cで `navigation.lost.*` の実イベント計測へ接続した。Issue #251 HG-0107gでclient echo、performance、multi syncをwhitelist計測へ接続した。Issue #250 HG-0107fで没腐度・放置・携行品没腐化をcause付き計測へ接続し、章クリア分解・閾値効果・複数閾値一括通過を専用fixtureで固定した。正典変更は不要と判断した。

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
- Issue #246 NAV-01：迷子判定の正典適合——**完了（PR #262）**
- Issue #247 HG-0107c：navigation計測——**完了（PR #264）**
- Issue #248 HG-0107d：気づき・拾得・moment——**完了（PR #258）**
- Issue #249 HG-0107e：ボス・結末——**完了（PR #260）**
- Issue #250 HG-0107f：没腐度・長期観測——**完了（PR #268）**
- Issue #251 HG-0107g：client echo・performance・multi sync——**完了（PR #266）**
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

## HG-0107eの実装結果（Issue #249 / PR #260）

`MoonWolfService` の実state遷移へボス戦計測を接続した。初回PATROL→ENGAGEDとINTERLUDE→ENGAGED再開は別々の `boss.fight.start` で、再開だけ `resumed_from_interlude=true` を持つ。ENGAGED→INTERLUDEは `result=flee` + `end_state=interlude`、参加者死亡の巻戻しは `result=wipe`、3窓目の充填で `beginLightReturn` へ入る確定点を `result=victory` とする。再開時は `combatStartedGameTime` をその試行へ置き直し、`duration_ms` は幕間休止と40tickの光帰還を含めない。`boss.telegraph.shown` は攻撃予備動作の開始、`boss.window.open/close` は満月窓遷移、programmaticなvictory/wipe退出ではtick遷移を bypass するcloseを明示記録、`attack.in_window` は窓内で `hurt` が確定した時点から出る。

結末側では、`openEndingScreen` で `ui.bind.open`、選択確定で `choice.ending`、binder/witnessの個別record確定で `chapter.clear`、先着確定で `ending.first_bind`、演出段階で `sequence.step` を出す。`choice=A/B` は `FULL_MOON/NEW_MOON` へ写し、`internal_choice` も残す。`deliberation_ms` は本人が選択可能な画面を最初に開いてから確定までで、read_only表示は開始時刻へ使わない。`curtain` は綴じ確定時ではなく暗転timerが完了してworld差分へ入る時点で、binder/witnessのonline personal record保持者へ出す。`preview` は個別交付なのでshared複写しない。

M-01-7〜M-01-13とM-V-1〜M-V-3をtrigger tableの `owner="hg0107e"` hookへ接続した。満月窓・月充填・翁到着・光帰還はarena参加者/観測者へのshared演出として、行は観測者個人の `moment.fired` に分ける。bossイベントは状態確定のため死亡participantを含めてよいが、momentは生存かつ非spectatorの観測者へ限定する。M-V-1はdeferred救出が後から完了しても、村到達時の表示flagとは独立に再評価する。

レビュー修正として、`curtain` をbind直後ではなく暗転完了時点へ移動、bossイベントaudienceと観測moment対象の混線を分離、deferred救出前にfarmRevealSeenが立ってもM-V-1を失わないようにした。fixture検証では使い捨てserverがrunner停止後も残る問題を見つけ、VS-40/41/42 scriptがcwd一致のJava子プロセスへTERM後KILLするよう修正した。checklistへD105/D106/D107/E29を追加した。

検証は VS-42 `pass=58 fail=0` / privacy lint PASS files=2、関連通常回帰 `vs23/vs24/vs25/vs26/vs28/vs35/vs36` ALL PASS、VS-39 matrix `pass=67 fail=0`、VS-40 `pass=25 fail=0`、VS-41 `pass=15 fail=0`、各privacy lint PASS、`scripts/gradle-run.sh build` PASS、save schema lint PASS（15 SavedData/9 attachments）、handoff graph PASS（33 nodes/0 warnings）、measurement content lint/selftest PASS、discard statistics lint PASS。CI buildとDevin Reviewは最終HEAD `2466450` でPASS、Devin Reviewは新規指摘0件。実装レビュー用子セッションはorg quotaで起動できなかったため、checklist C5/C6/D12/E4/E12/E15/D104を含む自己レビューで修正を完了した。

残る前提は、M-01-12がclient実表示ではなくserverの `EndingVisualPayload` 送信proxyであること、M-V-2が自分の拾得記録を持つfallback図鑑open proxyであり実際に頁を読んだ証明ではないこと、M-V-3が距離/視線/LOSによる視認proxyであること、`rescue`/`color_return` がpayload recipientであるUnderstory内online player限定でofflineや別次元へ遡及しないこと、現在の満月窓ではwolfの攻撃が止まるため `attack.in_window target_player=false` 固定であること。client実表示や `ui.bind.close`、client時計推定はHG-0107g側で検証する。


## NAV-01の実装結果（Issue #246 / PR #262）

16block格子の迷子判定を、正典の場所系列zoneと発火条件へ置き換えた。`navigation_routes/*.json` がreefごとの主経路anchor列・corridor半径・主線淀みencounterを持ち、`slice_layout` reefにroute欠落、未知anchor/reef、重複encounter、不安全なSavedData名があるとreload時にfailする。drift_beachは岸の主線と村branch、moon_forestはmainline/shortcut/detour、moonlit_isletはtrial_loopを持つ。branch/shortcut/detourを corridor へ含めるのは「歩ける主経路網」の実装解釈であり、正典の場所系列IDや一次導線の新制定ではない。

滞留迷子は一次導線勾配圏外で90秒滞留した場合だけ発火する。戦闘・採掘・読書中は滞留90秒の検出時計だけを止め、既に開始した迷子状態の継続時間や最終段270秒は止めない。戦闘は攻撃/被攻撃・構え中武器、採掘は `BreakSpeed` の連続採掘、読書はserverが開いた経路・use開始・client close echoで観測する。client close echoは切断時には送らず、欠損時は移動/logout/次元移動/respawnで掃除する。vanilla書物UIまで完全にserver権威で追えたとは偽装しない。

周回迷子は、共有世界に未消化の主線淀みが残る間だけ、直近の場所系列zone列への出戻りで発火する。90秒の固定時間窓は使わず、大きな環礁をゆっくり回る周回も検出する。`country:unzoned` は場所系列zoneではないので同一zone2回目へ数えない。淀みの存否は個人の未完recordではなく共有 `SmallEncounterData` を見るため、他人が消化した後まで未参加者へ「残っている」扱いを残さない。SavedData未生成は未消化ではなく未到達/未活性として扱い、将来の章の淀みをroute表へ足しただけで序盤の周回判定が有効化されないようにする。周回迷子の回復は一次導線入線を必須とし、圏内発火では24blockの局所円環脱出をproxyとして使う。

`PlayerNomiState` schema v2は `lost_zone/lost_trigger/timer_game_time/lost_zone_counts/last_recovery_via` を追加する。triggerは `dwell_90s/loop_silt`、viaは `env_represent/device_compass/nomi_voice/final_stage` の正典語彙。schema v1の旧16block履歴からzone発火回数を捏造せず、malformedな `lost_zone_counts` や未知keyも保全する。`resetLostState` は発火回数を消さず、再起動・回復後の同一zone2回目でfinal stageへ進む。`navigation.lost_assist_level=enhanced` は未実装なので、180秒早発化は実装しない。

検証は VS-19 `pass=56 fail=0`、関連通常回帰 `vs19/vs20/vs21/vs22/vs26/vs28/vs32/vs35/vs36` ALL PASS（VS-36 `pass=141 fail=0`）、再起動回帰 VS-35 `first pass=90/restart pass=67`・VS-37 `write pass=4/verify pass=39` でfail=0、`scripts/gradle-run.sh build` PASS、VERIFYなしproduction startup smoke PASS、save schema/handoff graph/placement/discard/privacy lint PASS。CI buildとDevin ReviewはPR #262でPASS、Devin Reviewは新規指摘0件。実装レビュー用子セッションはorg quotaで起動できなかったため、checklist C2/C3/D4/D8/D37/E1/E2/E4/E12を含む自己レビューで修正を完了し、D108/D109を追加した。

残る前提は、route表のbranch/shortcut/detourを一次導線corridorへ含める実装解釈、周回回復の24block局所proxy、読書closeのclient echo依存、enhanced未実装の欠測。`navigation.lost.*` のJSONL出力はHG-0107c側で、この正典発火条件へ接続する。

## HG-0107cの実装結果（Issue #247 / PR #264）

NAV-01の発火確定点へ `navigation.lost.start`、主線復帰確定点へ `navigation.lost.recover`、最終段進入確定点へ `navigation.lost.final_stage` を接続した。`trigger_type` は `dwell_90s/loop_silt`、viaは `env_represent/device_compass/nomi_voice/final_stage` の正典語彙だけを書く。共通fieldの `zone` は発行時点の現在地、`data.zone_id` は発火した区画なので、回復行で現在地と発火区画を混ぜない。迷子判定や回復段階の状態機械は計測側から変更しない。

`duration_ticks/duration_ms` は発火から復帰・最終段までのgame timeを50ms/tickの標準値で表す。最終段は `elapsed_threshold`・`same_zone_second`・`zone_fire_count`・`threshold_ticks` を独立した根拠として同じ行へ残し、270秒経過と同一zone2回目を排他扱いしない。`zone_fire_count` はgameplay側が追跡する発火zoneごとの回数であり、JSONL行数ではない。schema v1から残ったtrigger不明な迷子状態へ正典値を捏造せず、canonical triggerが無い場合は行を出さない。

privacy guardとoffline lintでは `trigger_type`・`zone_id`・`via` をserver権威のcontrolled valueとして扱う。VS-43はあえてplayer名 `loop_silt` を使い、正典enumと同名のplayer名があっても `loop_silt` や `env_represent` の行を落とさないことを固定する。fixtureは滞留・周回・回復・最終段の4系統に加えて、消化済み淀みで周回が発火しないこと、同一zone2回目の即時最終段、`PlayerMeasurementState` 非汚染、共有 `SmallEncounterData` と新規生成Nomi実体の復元を確認する。

検証は VS-43 `pass=26 fail=0` / privacy lint PASS、VS-19 `pass=56 fail=0`、VS-39 `pass=67 fail=0`、VS-40 `pass=25 fail=0`、VS-41 `pass=15 fail=0`、VS-42 `pass=58 fail=0`、各privacy lint PASS、`scripts/gradle-run.sh build` PASS、save schema lint PASS（15 SavedData/9 attachments）、handoff graph PASS（33 nodes/0 warnings）、measurement content lint/selftest PASS、measurement privacy selftest PASS、discard statistics lint PASS。CI buildとDevin ReviewはPR #264でPASS、Devin Reviewは新規指摘0件。実装レビュー用子セッションはorg quotaで起動できなかったため、checklist C3/D8/E1/E2/E4/E12とD96/D100/D103/D108/D109を含む自己レビューで、canonical値とplayer名の衝突、fixture由来のNomi実体残置を修正し、E30を追加した。

残る前提は、`duration_ms` がwall clockではなくserver game time基準の標準値であること、計測開始前に既に迷子だった episode を遡って `lost.start` へ補完しないこと、writer queueより後の非同期的なdisk failureはHG-0107aのdrop/欠測運用へ委ねること。読書closeのclient echo依存、周回回復の24block proxy、enhanced未実装はNAV-01側の前提として引き継ぐ。

## HG-0107fの実装結果（Issue #250 / PR #268）

`MolderEconomyService` の実gameplay増減をcause付きAPIへ整理し、`molder.value` を `death/idle/rescue/bind/contribution/village` 付きで出すようにした。各行は `value/before_value/delta/actual_delta/cause/clamped` を持ち、clampされた単独causeでは名目deltaと実変化を混ぜない。章クリア `-5` はgameplay上は従来どおり1回の原子適用だが、計測では正典の意味どおり `rescue=-3` と `bind=-2` の2行へ分解する。0でclampされた場合だけ、複合causeの実合計変化を `clamped_total_delta` へ残し、閾値通知も2回に分けない。

放置逓増は7/12/15/18日の絶対閾値を `interval=7d/5d/3d/3d` へ写し、長期不在後の一括通過でも各閾値ごとに `idle.tick` → `molder.value(cause=idle)` を時系列で出す。各行はその閾値に到達した累計放置日数を持ち、15日後と18日後を正典にない別labelへ分けない。携行品没腐化は実際に汚染されたitem種別だけを `item.decay` へ出し、item idをregistry正本文字列へcanonical化する。確率ロール非発火、登録済み/加工済み/対象外のみ、0件適用では行を出さない。

`molder.effect` は閾値3/5/8を跨いだときだけ、実装済み効果を `applied/removed/changed` へ分けて出す。深腐→歪みのように効果が弱く残る場合は `removed` へ偽装せず、係数・rate・粒子数のbefore/afterを残す。実装対象は `enemy_strength`・`resident_alert`・`resident_hostility`・`decay`・`discard_distortion` で、素材の精の接近範囲・待ちぼうけの獣の速度/ダメージ差分も `enemy_strength` へ含める。係数や効果対象は計測側へ複写せず `MolderEconomyService` のgameplay正本helperを使う。住人敵対化は実装どおり `reef_resident_pick` scopeへ限定し、未実装の `ambient_molder_bed` / `discard_remnant` / resident favor reduction / mold compass / discard edge loss は発火させない。

レビュー修正として、章クリア分解でgameplay適用や閾値通知を2回に分けないこと、深腐↔歪みで残る効果を偽解除しないこと、係数/rate/scopeを計測側へ複写しないこと、fixtureのattachment復元を例外時も行うことを入れた。checklistへD112/D113/D114を追加し、HG-0107g時点で本文が落ちていたD110/D111も復元した。

検証は VS-45 `pass=15 fail=0` / privacy lint PASS、VS-39 matrix `pass=67 fail=0`、VS-40 `pass=25 fail=0`、VS-42 `pass=58 fail=0`、各privacy lint PASS、通常回帰 `vs24/vs30/vs31` ALL PASS、再起動回帰 VS-35 `first pass=90/restart pass=67`・VS-37 `write pass=4/verify pass=39` でfail=0、`scripts/gradle-run.sh build` PASS、production startup smoke PASS、save schema lint PASS（15 SavedData/9 attachments）、handoff graph PASS（33 nodes/0 warnings）、measurement content lint/selftest PASS。CI buildとDevin ReviewはPR #268でPASS、Devin Reviewは新規指摘0件。実装レビュー用子セッションはorg quotaで起動できなかったため、checklist C24/D38/D81/E4/E5/E12とD112/D113/D114を含む自己レビューで修正を完了した。

残る前提は、`molder.effect` がband ruleの状態遷移を記録するものであり、個々の住人や敵実体がその瞬間に一律で振る舞いを変えたことの証明ではないこと（住人挙動にはヒステリシスや距離条件がある）、未実装の正典効果は発火せずHG-0107hの集計で欠測表示へ回ること、`item.decay` の `cause=country_stay` は実適用点が国滞在tickであることを示しfixtureの直接呼出は検証用であること、放置日数はserver game timeではなく現実時計の経過を使う既存gameplay意味に従うこと、VS-45が同じ評価路を直接刻む fixture であり実日数を待つE2Eではないこと。長期バランスの集計・未実装効果の欠測表示はHG-0107hで扱う。

## HG-0107gの実装結果（Issue #251 / PR #266）

client echoを `fps_sample/ui_bind_close/inspect_lore/se_fired/sync_echo` の5種だけへ限定し、固定wire record・kindごとの値域検査・token bucket rate limit・1tick上限・drop計測を接続した。未知wire idもdecode時に潰さずserver側で `unknown_kind` として数える。自由JSON・任意文字列eventは受けない。`ui.bind.close` はclient close echoをserver側の `open_instance`・`read_only`・dwellへ突合し、`inspect.lore` はclient hoverを主証拠、server拾得proxyを `source=server_pickup_proxy` とする副証拠にする。item idはregistry正本文字列へcanonical化してからdedupするため、`stick` と `minecraft:stick` の表記差で同一player/item/owner約5秒dedupを破らせない。

`se.fired` はmeasurement sound catalogにある音だけを受け、catalog `layer` と `subtitle_shown` を記録する。NeoForge 1.21.1の `PlaySoundEvent` はcancel不能で、音量0・empty sound等のengine判定より前に発火するため、実client到達を偽装しない実装解釈として `SoundEventListener`（SubtitleOverlayと同じ通知経路）を使う。これはIssue文のLOWEST優先度フックとは字面が違うが、cancel後という状態がAPI上存在せず、engine抑制前の音を「届いた」と偽装しないための意図的な厳密化である。画面pixelや物理音声デバイスまでの証明ではない。

`perf.mspt` は100 tick窓の平均・p95・maxを出し、fpsはclient echo cacheのTTL 10秒を超えたらnullにする。player不在時はSERVERログへ `scene_tag=server` の行を出す。`perf.gen` は村構造materialize・構造物module・捨て場生成・異物/縁の地同期生成・共有異物staging・転移burstを `measurement_kind` つきwall timeで記録し、`ms_per_chunk` は常にnullで偽装しない。転移burstは到着後最初のplayer tickと周辺5x5 chunkのfull load完了までを見て、complete/timeout/logout/supersededを区別する。完了確認は `getChunkNow` だけを使い、計測自身がchunk生成をblocking待ちして観測対象を悪化させない。

`multi.event.sync` はserver単調時計の `server_fire_ms/server_echo_recv_ms`、片道推定した `recv_ts`、apply delay、RTT、error boundを記録し、client OS時計へ依存しない。結末の暗転開始/色戻りと転移開始へmarkerを接続した。`measurement_sound_catalog.json` はoffline lintで `assets/understory/sounds.json` との過不足とlayer enumを検査し、悪例selftestでは各汚染を独立へ戻す。

検証は VS-44 `pass=26 fail=0` / privacy lint PASS、VS-39 matrix `pass=67 fail=0`、VS-40 `pass=25 fail=0`、VS-41 `pass=15 fail=0`、VS-42 `pass=58 fail=0`、VS-43 `pass=26 fail=0`、各privacy lint PASS、通常回帰 `vs20/vs22/vs28/vs29/vs31/vs35/vs36` ALL PASS（VS-36 `pass=141 fail=0`）、再起動回帰 VS-35 `first pass=90/restart pass=67`・VS-37 `write pass=4/verify pass=39` でfail=0、`scripts/gradle-run.sh build` PASS、production startup smoke PASS、save schema lint PASS（15 SavedData/9 attachments）、handoff graph PASS（33 nodes/0 warnings）、measurement content lint/selftest PASS、discard statistics lint PASS。CI buildとDevin ReviewはPR #266でPASS、Devin Reviewは新規指摘0件。実装レビュー用子セッションはorg quotaで起動できなかったため、checklist D12/D16/D79/D93/D95/E4/E6/E8/E12を含む自己レビューで、blocking chunk待ち・item ID表記差・lint selftest汚染継続を修正し、D110/D111/E31を追加した。

残る前提は、client echoが改ざんを完全には防げないためserver権威イベント・録画・聴取との突合が必要なこと、`subtitle_shown` がSubtitleOverlayと同じ通知経路上の判定で画面pixel証明ではないこと、sync時刻がserver時計推定でserver側network→main thread待ちや非対称RTTを完全には分離できないこと、厳密per-chunk CPUがjustified_deferredなこと、VS-44がserver fixture中心で実client GUIのhover/close/FPS/soundを端末実機では未証明なこと。月・ボスの個々の共有演出へどこまでmarkerを増やすかは、T-7実測で不足が見えた場合に別途見直す。

## HG-0107hの実装結果（Issue #252）

`work/measurement/event_classification.json` を48 eventの分類正本として追加した。45件は `implemented`、`player.quit/observer.intervention/survey.point` の3件は `manual`、event全体を欠く `justified_deferred` は0件である。厳密per-chunk CPU、enhanced迷子補助、未実装没腐度effectはevent本体の欠落ではなく `deferred_capabilities` として分け、没腐度effect名はmachine-readableな `effect_types` で保持する。`scripts/check_measurement_events.py` は docs/41 §3.2-2/§6.6、`MeasurementEvents`、client echo whitelist、trigger table、分類JSONを突合し、48件一致・無分類・status/method不整合・分類methodと実装sourceの不一致・echo追加・trigger owner欠落をCI failにする。

`scripts/analyze_measurement_log.py` は物理行順ではなく `ts.wall_ms/ts.tick/input order` で全体とsession内を並べ、posthoc逆順・partial line・壊れたJSONを欠測として数える。SERVERログを個人分母へ混ぜず、shared行は `(build,seed,event,broadcast_id)` でdedupする。`event_id` は `multi.event.sync` 専用とし、他eventで見つけた場合はmisuse件数を出す。session時間、E-2着弾〜結末時間、転移route/島、迷子回数・回復時間・同一zone二度目・最終段、拾得、boss時間、molder度数とeffect、perf mean/window p95/max、writer drop、manual event、欠測、E-1/E-2/E-3/E-4/E-5/A-2/T-1/T-7用の `judgement_form_inputs` を出力する。`discard.first_view` は視認証明ではなくproxyであり、気づきや面白さの合否はscriptが自動決定しない。

A-2分母は `config.state` 1行ではなく更新系列で判定する。単一のon/offへ確定したsessionだけを入れ、on/off混在、明示後unknown、hello未確認、unknown/not_implementedだけのsessionは理由つきで外す。writer dropはterminalがないsessionでもperf累計値から上限を出し、server restartでcounterが下がった場合は世代ごとに合算する。複数terminal行ではsession最大値だけを使い、二重計上しない。`multi.event.sync` はRTT・片道推定・apply delay・error boundを出す。server再起動でevent_idは1へ戻りうるため、session内重複は欠測確定ではなく観測値とする。

`scripts/check_measurement_release_gate.py` は通常build jarの `META-INF/understory-measurement-build.properties` が `playtest=false` 1行だけであることを検査する。true・余計な行・marker欠損をfailにし、source側では `MeasurementGate` のAND gate、Gradle input、VS-39のconfig/property/marker否定case、D93〜D95のstatic契約も確認する。build-security CIではmeasurement content lint、privacy lint、event catalog lint、aggregation selftest、build後release gateが同じgateでfailできる。

実装レビューでは、有効な数値0を `or fallback` で欠損へ潰す型、`config.state` 更新系列を先頭1行で判定する型、複数terminal行のwriter drop二重計上、deferred capability正本の複写、実ログに無いfield名での空集計、`isle_id/zone_id` と共通zoneの取り違え、personal perf行の分母落とし、per-person分母をper-sessionへ潰す誤り、分類methodと実装sourceの不一致を通すlint漏れを修正した。D115/D116/D117/D118をchecklistへ追加し、更新記録だけで本文が欠けていたE31も復元した。

検証は build PASS、event catalog lint/selftest PASS、aggregation selftest PASS、release gate check/selftest PASS、privacy fixture lint PASS、save schema lint PASS（15 SavedData/9 attachments）、handoff graph PASS。VS-39 `pass=67 fail=0`、VS-40 `pass=25 fail=0`、VS-41 `pass=15 fail=0`、VS-42 `pass=58 fail=0`、VS-43 `pass=26 fail=0`、VS-44 `pass=26 fail=0`、VS-45 `pass=15 fail=0`。VS-40再起動は write `pass=25 fail=0` / verify `pass=8 fail=0`、VS-41再起動は write `pass=15 fail=0` / verify `pass=5 fail=0`。実ログ集計ではVS-42がbroadcast unique 21 / duplicate除去21、boss 3/3、VS-43がlost 4/3/2、VS-41がpickup map未解決0だった。direct-server検証ログはreal client helloがないためA-2分母から除外される。これは期待どおりの欠測であり、shader体験判定はL1/L2実プレイログで行う。

残る前提は、厳密per-chunk CPUが `ms_per_chunk=null` の性能欠測であること、enhanced迷子補助が未実装であること、未実装没腐度effectは実測0ではなく未実装であること、VS-44が実client GUI/物理音声デバイスの端末証明ではないこと、sync error boundがserver network→main thread待ちや非対称RTTを完全分離しないこと、measurement JSONLがworld save schemaへ入らない運用成果物であること。


## レビュー結果

- 設計レビューr1：48イベント個別表、network/公開build gate、マルチ時計同期、session再接続、`perf.gen` の非偽装、Issue分割依存を指摘
- 設計レビューr2：M-00-3と正式な自分の捨て場の逆転、`ms_per_chunk` へのwall latency混入、HG-0107cへのgameplay修正内包、hello待機中切断/再接続、M-ID担当境界、集計安全側ガードを指摘
- 追加自己レビュー：`foreign.discovered` の生成時紐付誤発火、boss幕間の正典enum外result、session meta先頭破損時の追記停止を修正
- 最終レビュー：指摘0件で受理。NeoForge 21.1の `NetworkRegistry.hasChannel` 正確なAPIシグネチャはHG-0107a実装時に型定義で確認する
- checklistへD93/D94/D95を追加済み
- HG-0107e自己レビュー：段階完了を開始/予約で発火する型、イベントaudienceと観測momentの混線、一度きり演出flagによる後到達前提の封鎖を修正し、D105/D106/D107/E29を追加
- HG-0107c自己レビュー：正典controlled valueとplayer名の衝突、状態だけのfixtureによる同伴Nomi実体残置を修正し、E30を追加
- HG-0107g自己レビュー：計測observerによるblocking chunk待ち、client入力IDのcanonical化忘れ、悪例selftestの汚染継続を修正し、D110/D111/E31を追加
- HG-0107f自己レビュー：計測分解によるgameplay原子性喪失、強さ変更の偽解除、計測用係数複写と実装済み効果inventory欠測を修正し、D112/D113/D114を追加
- HG-0107h自己レビュー：数値0の真偽値fallback潰し、時系列環境状態の1行潰し、writer dropのterminal二重計上、deferred capability正本複写、実ログfield名の想像読み、権威metadata突合漏れを修正し、D115/D116/D117/D118を追加。E31本文も復元
