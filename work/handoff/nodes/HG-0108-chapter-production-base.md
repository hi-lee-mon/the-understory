---
{
  "id": "HG-0108",
  "title": "章量産基盤",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "章schema v2・共通章状態・結末adapter/effect・村書物/予告・宝箱lootを7実装Issueで整え、第2章をデータ追加中心で作れるようにする",
  "priority": 80,
  "issues": [
    281,
    282,
    283,
    284,
    285,
    286,
    287,
    288,
    289,
    140
  ],
  "prs": [
    290,
    291,
    292,
    293,
    294,
    295,
    296,
    297,
    298,
    299,
    300,
    301,
    302,
    303
  ],
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md",
    "work/design/2026-12-15_hg0108_inventory.md",
    "work/design/2026-12-15_hg0108_content_owner_map.md",
    "work/design/2026-12-15_hg0108a_schema_decisions.md",
    "work/design/2026-12-15_hg0108g_test_chapter_fixture.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0107"
    },
    {
      "rel": "blocks",
      "target": "HG-0200"
    },
    {
      "rel": "next",
      "target": "HG-0109"
    }
  ]
}
---

# 章量産基盤

## 現在有効な前提
- Issue #282 / HG-0108a（PR #291）、#283 / HG-0108b（PR #293）、#284 / HG-0108c（PR #295）、#285 / HG-0108d（PR #297）、#286 / HG-0108e（PR #299）、#287 / HG-0108f（PR #301）、#288 / HG-0108g（PR #303）がすべてmainへ入り、schema宣言・canonical章ID・共有/個別保存schema migration・gameplay adapter registry・章汎化された結末lifecycle・typed ending effect lifecycle・村書物/村報/予告頁/淀みforecastのデータ消費・loot table drivenな宝箱・章中立な端到端骨格の証明までそろった。**章量産基盤シリーズは完了**で、第2章本体はデータ追加中心で作れる（実地形・実ボス・返信機構・正典文言はIssue #140側）。
- 共有`ChapterProgressData`はschema v3、村報は`VillageReportData`、個別章状態は`PlayerChapterStates`が正本。旧`player_chapter01`はmigration source専用で、runtimeの新規読み書きへ使わない。
- 結末lifecycle本体は`GameplayAdapters.activeChapters`経由で章schemaとadapterから動き、第1章固有処理は`MoonForestChapterAdapter`にのみある。最終頁は`final_page_chapter` componentを正本とし、component欠損の旧stackだけchapter01 fallbackで読む。
- 正典変更が必要な本体設計はないが、docs/48のマルチ予告記述は #289 でユーザー確認へ分離したままである。
- `chapters_test`はVERIFY suite有効時だけ読むoverride rootで、planned本番章だけを同じcanonical IDでoverrideできる。overrideは章が宣言する`verification.suites`へ選ばれたsuiteが含まれるときだけ効く。test adapter/effectは`registerForTest`でVERIFY時だけ登録され、本番起動ではtest章・test adapter・test effectがすべて消える。test文言は`TX-TEST-`接頭辞がlintで強制される。

## 残リスク
- 村報のframeは号発行時のsnapshotでなく描画時に現行templateから解決する。frameが将来変わるときは号ではなくtemplate側の改訂として扱う運用で、定期号・臨時号・最終号の全体系は未実装（#286 non-goalどおり後続Issue）。
- chapter05 preview sound、preview illustration、chapter04 Y-6 loreはforward referenceであり、後続Issueで実体化が必要である。
- 予告頁のマルチ選択正典確認は #289 でユーザー承認待ちのまま。実装は推奨案どおり個別層派生で進んでおり、#289の結論が共有固定なら再設計が要る。

## 次の行動
- 章量産基盤シリーズは完了。次は #289（予告頁マルチ選択の正典確認——ユーザー承認待ち）の結論と、Issue #140の第2章本体設計（実地形・実ボス・返信機構・正典文言）へ進む。test章fixtureの作り方は`work/design/2026-12-15_hg0108g_test_chapter_fixture.md`を参照。

## 要点

監査問題01。現行は `PLAYER_CHAPTER01` など章1前提で、第2章はデータ追加だけでは作れない。章の場所列・進行・結末・救出条件・検証をschema化する。

## 実装Issue分割

1. #282 / HG-0108a：章schema v2・preview definition・content lint——**完了（PR #291）**
2. #283 / HG-0108b：共通章状態schema v3と個別`PlayerChapterStates` migration——**完了（PR #293）**
3. #284 / HG-0108c：結末ライフサイクル本体の章汎化——**完了（PR #295）**
4. #285 / HG-0108d：第1章ending effectsのtyped effect migration——**完了（PR #297）**
5. #286 / HG-0108e：村書物・予告頁・淀み計算のデータ消費——**完了（PR #299）**
6. #287 / HG-0108f：宝箱loot table化と正典構成への適合——**完了（PR #301）**
7. #288 / HG-0108g：第2章試験データでの端到端証明——**完了（PR #303）**

レビュー子セッションはorg quotaで起動できないため、設計とチケットは親セッションでchecklist自己レビュー済み。主要な追加修正はIssue #281のレビュー記録に記載している。


## HG-0108aの実装結果（Issue #282 / PR #291）

chapter schema v2をJava data definitionと本番chapter JSONへ導入し、`implementation_status`/`canonical_id`/progression/narrative form/primary channel/reefs/place sequence/boss/rescuer/ending/effects/post_clear/content_metrics/verificationを宣言できるようにした。chapter01をfull schema v2へ移行し、chapter02〜05/finalをplanned shellとして登録した。`prologue`と`dummy_next_chapter`は正式chapter registryから外し、prologueはcontent ownerとして残した。

target別の`preview_pages`を追加し、TX-01共有方角差分、TX-03/04/05-NOMI02、Y-6条件差分、色・情景・cue、illustration asset状態を宣言した。source chapter側へ文言を複写しない。村報は固定frame（TX-VIL-NP01）と号別差分（TX-VIL-NP02）を分け、templateと発行effectの双方向参照をlintする。

137 production placementと27 loreへ`content_owner`を明示し、test placementは`test` ownerにした。owner分類は`work/design/2026-12-15_hg0108_content_owner_map.md`、schema上の判断は`work/design/2026-12-15_hg0108a_schema_decisions.md`へ残した。`content_registry_contract.json`はstructure kind/NPC role/gameplay adapter/effect type/rescuer behaviorを`active/planned`×`production/test`で管理し、Java active registryと照合する。`canonical_text_contract.json`は正本文言の実装側写しで、新しい正典正本ではない。

`check_content_definitions.py`はschema必須field・enum・unknown key、reef/anchor/lore/item参照、fragment/blackout、effect DAGとchoice整合、preview文言/色/conditional/cue、owner/test境界、registry contract、村報frame分離、verification参照、loot混入をfast gateで検査する。自己修復しない悪例selftestは37件。runtime loaderもschema version、planned/playable境界、rescuer source/destination、fragment/blackout、preview cue/palette/sceneを起動時に検査する。

検証：fast gate PASS、Gradle build PASS、VERIFYなしproduction startup smoke PASS、VS-11 `pass=42 fail=0`、直前standard gate PASS。実装レビュー用子セッションはorg quotaで起動できなかったため、checklist必須項を含む自己レビューを行い、村報固定枠/号別本文混在とplanned仮値の正典化を修正してD130へ記録した。

残件：schemaはまだconsumer不在の宣言層であり、#283/#284/#285で状態・結末・effectへ接続する。`understory:preview/chapter05_single_sound`、preview illustration asset、chapter04 Y-6 loreはforward referenceで、後続実装時に実体化する。final_seatの救出対象は正典上3名だが、aでは落慶王のidentityだけを保持し、final固有の複数救出schemaは結末実装時に扱う。

## HG-0108bの実装結果（Issue #283 / PR #293）

共有`ChapterProgressData`をschema v3へ移し、章keyを`chapter01_moon_forest`へcanonical化、endingを文字列ID化、第1章専用booleanをeffect state mapへ移した。binder/witness/blackoutなどの章共通fieldは残し、root/record/effect stateの未知tagを保存し、legacy `stagnation_indexes`はmigration時に読み捨てる。partial migrationではboolean OR、完了/開封済み保持、scalarはcanonical優先、witness等の集合はunionで進行を後退させない。load-time migrationはdirty化して次回保存へ確実に残す。

共有`VillageReportData`を新設し、号数・report type・章ID・trigger・発行時title/headline/body snapshot・作成tickを持つledgerにした。legacy `reportIssued`は翁救出号第1号へ移し、同一triggerでもreport typeが違う号は別entryへ連番を採番できる。現行UIの表示文言は最小互換のままで、正典frame/bodyのデータ化はHG-0108eへ残す。

個別`PlayerChapterStates`を新設し、章IDごとの最終頁/overflow/画面自動表示/個人結末/registry/forecast/preview delivery/hookと、配置ID keyed interaction stateを分離した。旧`player_chapter01`はregistry登録だけ残し、migration後はNeoForge 21.1の`AttachmentHolder.removeData`で除去する。`copyOnDeath`は現行どおり有効。`PlayerMolderState`は章IDごとの回復集合、`VillageProgressData`はcanonical完了keyへ移行した。手記写しの動的ID aliasは`ContentPlacementIds.journalCopy`へ集約し、計測`internal_choice`はcanonicalな`new_moon`へ揃えた。

検証：fast gate PASS、Gradle build PASS、VS-23 `pass=93 fail=0`、VS-26 `pass=52 fail=0`、VS-28 `pass=69 fail=0`、VS-30 `pass=42 fail=0`、VS-35 `pass=90 fail=0`、VS-36 `pass=160 fail=0`、VS-37 write `pass=4 fail=0`/verify `pass=46 fail=0`、VS-39 matrix `pass=67 fail=0`（contract rows=59）、VS-42 `pass=58 fail=0`（contract rows=107）。CI buildとDevin ReviewはPR #293でPASS、Devin Review新規指摘0件。実装レビュー子セッションはorg quotaで起動できなかったため、checklist自己レビューで動的ID alias、load-time migration dirty化、村報dedup粒度を修正し、D131〜D133へ記録した。

残件：forecast targetはschema駆動の最低free-order bridgeで、N-ECO-901の個別層派生計算ではない。村報UIはledger有無を読むだけで、正典frame/body snapshotの描画はHG-0108e。結末lifecycleとeffect実行本体は依然chapter01直結で、#284/#285がconsumer本体を作る。

## HG-0108cの実装結果（Issue #284 / PR #295）

`GameplayAdapter` interfaceと`GameplayAdapters` registryを導入した。active章は`implementation_status=playable`かつboss/ending schemaとadapter解決できるものだけで、boss完了判定・参加者UUID集合・arena中心/半径・tick hook・effect適用・legacy migration・個人評価をadapter経由で解決する。`unregisterForTest`は本番IDを保護し、test adapterは#288で注入する。`MoonForestChapterAdapter`（`moon_wolf_chapter01`、contract上active昇格）はMoonWolfService委譲＋結末effect（月周期・畑・世界差分・翁救出・手紙移動・むらだより発行）・救出tick・畑開示評価を収容する。

`ChapterEndingService`本体から`CHAPTER01`定数・MoonWolf参照・`FULL_MOON/NEW_MOON`分岐・`chapter01_end01..04`固定列挙を除去した。唯一残る章参照は`chapterIdOfPage`のlegacy fallback（component欠損の旧stackをchapter01として読むmigration helper）のみ。boss完了・欠片数・最終頁・binder/witness・暗転時間・効果音周期はすべて章schema/adapter/保存stateから解決し、第1章タイミングはschema値で不変。

最終頁へ`final_page_chapter` componentを付与し、新規発行は必ず章印を持つ。`countFinalPages`は章ごとに数え、複数章の未綴じ頁が混ざっても対応章へだけ使える。network payloadは`OpenEndingScreenPayload`へchapter ID・選択肢id/label/hint一覧・fragmentCount/Total・canChoose・generation、`SelectEndingPayload`へchapter ID＋generationを追加し、blackout/visual payloadにもchapter IDを入れた。visual色はschema choice visual palette由来、時間はblackout schema値を使う。serverは章解決・schema選択肢・boss完了・最終頁受領（個別層正本）・generation・重複綴じを再検証し、古い画面や別章選択を拒否して最新状態を返す。綴じ確定ごとに`screenGeneration`を進め、古い画面からの選択はgeneration不一致で拒否される。`MolderEconomyService.applyChapterClearRecovery(player, chapterId)`化で同じ章の二重回復を防止し、measurementのA/Bはschema選択肢順で読み替える（章IDやenum非依存）。

clientは`EndingScreen`の固定2択をやめpayloadの選択肢一覧を動的描画し、`EndingClientHooks`はfull/new moon固定色をやめpalette名から色を解決する（未知paletteは中立色）。選択肢hint文言は正典UI文言そのままをchapter schemaへ移した。

VS-26へwire/選択拒否fixture（+15assertion）を追加：4 payload codec roundtrip、live payloadの章ID/generation/選択肢検証、空章ID・adapter未登録章・未知章・未来generationの選択拒否、別章章印の頁の非カウント、legacy無印頁のfallback読み、新規発行頁のcomponent必須化。fixtureが作った章state/entity/itemは後始末する。

検証：build PASS、fast gate PASS、save schema validation PASS、VS-26 `pass=67 fail=0`、VS-28 `pass=69 fail=0`、VS-42 `pass=58 fail=0`、VS-45 `pass=15 fail=0`、VS-35 `pass=90 fail=0`、VS-23 `pass=93 fail=0`、VS-30 `pass=42 fail=0`、VS-36 `pass=160 fail=0`、VS-37再起動 write `pass=4`/verify `pass=46 fail=0`。CI buildとDevin ReviewはPR #295でPASS、新規指摘0件。実装レビュー子セッションはorg quotaで起動できなかったため、checklist自己レビュー（C3b/C7/C18/C19/D4/D6/D12/D105/D127/D132）を実施した。

残件：effect実行はadapter内の既存処理で、typed effect lifecycleへの置き換えは#285。村報・予告文言の正典データ化とforecast個別層派生計算は#286。visual durationはblackout schema値の転用で、独立したvisual時間schemaは必要になれば#285以降で検討する。

## HG-0108dの実装結果（Issue #285 / PR #297）

`com.understory.chapter.effect`へtyped ending effect lifecycleを新設した。`EndingEffectHandler`は`reconcile`をdesired-state冪等で書き、完了時だけtrueを返す。完了の確定はdispatcher（`EndingEffectService`）の責務で、正本はeffect stateの`status`/`applied_schema_version`。`ChapterEndingService`本体は`farmBuilt`などの章専用fieldを見ず、schemaのeffect列を宣言順と`depends_on`に従ってregistryへ渡すだけになった。

8typeを移行した：`moon_cycle`（月周期の冪等setter）、`farm_structure`（内部layout versionつき。骨格を壊さず隙間だけを埋めるupgrade repair）、`choice_world_difference`（完了後は再適用せずプレイヤー改変を食わない）、`rescuer_move`（entity data非同期読込のdeferred対応。完了後の位置enforceはadapter常駐挙動が同じreconcile本体を再利用。初回完了時だけ村の復帰演出とmeasurementのrescue段階を出す）、`move_letters`（机と手紙のdesired-state）、`village_report`（post_clearのtemplate IDを参照しframe/号labelから表題を組立て。template自体は発火しない）、`epilogue_visual`（schemaのchoice visual paletteとblackout時間を読み、編纂は重複行を足さない）、`rescuer_molder_rescue`。`GameplayAdapter`から`applyEndingEffects`/`ensureLegacyMigrations`を除去し、`MoonForestChapterAdapter`はboss/参加者/arena/救出enforce/個人評価だけへ痩せた。

blackout countdownとeffect reconcileを分離した。幕が折れた瞬間に初回reconcile pass、以後20tickごと未完だけを再開し、すべて完了すると`worldEffectsApplied`が立つ。1tick内で依存連鎖が尽きるまで繰り返すため、epilogue等の依存effectも実質同tickへ連鎖する。未完が長引くときはeffect IDとdeps-ready/deps-waitingつきの診断ログを1200tick間隔で出す。legacy世界（d以前に`worldEffectsApplied`へ達した記録）は、status未記入の適用effectへcompletedを補記して二重発火を防ぎ、`maintainChapter`がlegacy migrationとschema version repairだけを行う。未登録effect typeは章validationでload failになり、contractの8entryはactive化した。

検証：build PASS、fast gate PASS、VS-26 `pass=74 fail=0`（effect lifecycle fixture +7：再reconcile冪等・未完再開・blackout途中serialize roundtrip再開・legacy migration非二重発火）、VS-28 `pass=69 fail=0`、VS-36 `pass=160 fail=0`、VS-42 `pass=58 fail=0`、VS-23 `pass=93 fail=0`、VS-30 `pass=42 fail=0`、VS-35 `pass=90 fail=0`、VS-35再起動 `first 90/restart 67 fail=0`、VS-37再起動 `write 4/verify 46 fail=0`。CI buildとDevin ReviewはPR #297でPASS、新規指摘0件。実装レビュー子セッションはorg quotaで起動できなかったためchecklist自己レビューを実施し、空分岐・未使用importを修正した。

残件：blackout途中の実サーバー再起動はserialize roundtrip fixtureで代替しており、live restartの直接証明ではない（完了後再起動はVS-37がカバー）。epilogue visualはclientへの一方通行で、発火と完了保存の間にcrashすると一度だけ重複しうる（cosmeticのみ）。move_lettersのconfig `from/to`と実配置（農園脇の机）の整合は#286の正典文言化へ繋ぐ。村書物/予告文言の正典データ化とforecast個別層派生計算は#286、loot table化は#287、test章証明は#288。

## HG-0108gの実装結果（Issue #288 / PR #303）

章量産基盤の最終証明——`chapter01`という文字列やMoonWolf固有条件なしに、test playable `chapter02_unread_harbor`が端到端で完走することを証明した。

`chapters_test`はVERIFY suite有効時だけscanされるoverride root。本番planned章だけを同じcanonical IDでoverrideでき、playable本番章の上書きはload fail。overrideは章が宣言する`verification.suites`へ選ばれたsuiteが含まれるときだけ効き、無関係なsuite（vs11の本番schema検証など）ではplannedのまま見える。VERIFYなし本番起動ではscan自体が走らず、production smokeで`testChapterOverrides=0`を確認する。

test overrideは港reef layoutの既存center/anchorだけを使い、実地形・rescuer・返信機構を持たない。`TestChapter02Adapter`（contract `chapter02_test` scope=test）はboss完了と参加者をfixture注入し、test effect `test_chapter_clear`（アリーナへのsea lantern目印）と`test_world_difference`（選択肢別のblock差分）はVERIFY起動時だけbootで`EndingEffectRegistry.registerForTest`へ登録される。test文言は`TX-TEST-`接頭辞をlintで強制する。

VS-47（`pass=41 fail=0`）はboss完了→最終頁交付（章印component）→選択肢payload（test schemaのid/label/fragment数2）→不正選択拒否→選択→binder/witness分岐→暗転60tick→effect reconcile→村報発行（test schema見出し）→結末記録→予告対象の章中立な遷移までを通し、payload palette `test_palette_lit`がtest schema由来であること・measurement eventへmoon_wolf IDが混入しないことを確認した。再起動相当のsave/load後もeffect/村報の二重化なし。fixture終了後はSavedData/村報/編纂/block/attachmentをsnapshot復元し、test adapterをunregisterして`chapterContext`解消・結末記録なし・村報なしを断言する。

副次的な発見として、measurement contractの`choice.ending.internal_choice`が`['full_moon','new_moon']`へhardcodeされていた（第1章前提）ため、`enum_source: chapter_ending_choices`で章schemaから動的に引く仕組みへ章中立化した。また`ChapterEndingService`の参加者解決は`playersInUnderstory`と同じくlevel側も見る構えへ汎化した（実運用の挙動は不変）。

検証：VS-47 `pass=41 fail=0`・privacy lint PASS・measurement contract validation PASS、VS-11 `pass=42 fail=0`（他suiteではchapter02がplannedのまま）、VS-26 `pass=74 fail=0`、VS-28 `pass=69 fail=0`、VS-36 `pass=160 fail=0`、VS-46 `pass=28 fail=0`、VS-42 `pass=58 fail=0`、VS-37再起動 `write 4/verify 46 fail=0`、build PASS・fast gate PASS。CI buildとDevin ReviewはPR #303でPASS、新規指摘0件。実装レビュー用子セッションはorg quotaで起動できなかったためchecklist自己レビューを実施し、途中でVS-11のchapter02 planned断言がsuiteをまたいで壊れることを自分で検出してsuite絞り込みを入れた。

残件：第2章本体の実地形・実ボス・返信機構・正典文言はIssue #140側。test章fixtureの作り方は`work/design/2026-12-15_hg0108g_test_chapter_fixture.md`。
