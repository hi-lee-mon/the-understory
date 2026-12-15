---
{
  "id": "HG-0108",
  "title": "章量産基盤",
  "type": "implementation",
  "status": "active",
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
    293
  ],
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md",
    "work/design/2026-12-15_hg0108_inventory.md",
    "work/design/2026-12-15_hg0108_content_owner_map.md",
    "work/design/2026-12-15_hg0108a_schema_decisions.md"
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
- Issue #282 / HG-0108aがPR #291で、Issue #283 / HG-0108bがPR #293でmainへ入り、schema宣言・canonical章ID・共有/個別保存schema migrationが利用可能である。
- 共有`ChapterProgressData`はschema v3、村報は`VillageReportData`、個別章状態は`PlayerChapterStates`が正本。旧`player_chapter01`はmigration source専用で、runtimeの新規読み書きへ使わない。
- 正典変更が必要な本体設計はないが、docs/48のマルチ予告記述は #289 でユーザー確認へ分離したままである。

## 残リスク
- registry contractのplanned adapter/effect entryは#284/#285/#288で消費されるまで残るため、放置をlintだけに頼らず追跡する。
- 予告target算出はHG-0108eまでのschema駆動bridgeであり、個別層派生の本計算ではない。村報の正典文言・frame描画もHG-0108eの残件である。
- chapter05 preview sound、preview illustration、chapter04 Y-6 loreはforward referenceであり、後続Issueで実体化が必要である。

## 次の行動
- 次は #284 / HG-0108c で結末ライフサイクル本体を章汎化し、その後 #285〜#288 を依存順に進める。

## 要点

監査問題01。現行は `PLAYER_CHAPTER01` など章1前提で、第2章はデータ追加だけでは作れない。章の場所列・進行・結末・救出条件・検証をschema化する。

## 実装Issue分割

1. #282 / HG-0108a：章schema v2・preview definition・content lint——**完了（PR #291）**
2. #283 / HG-0108b：共通章状態schema v3と個別`PlayerChapterStates` migration——**完了（PR #293）**
3. #284 / HG-0108c：結末ライフサイクル本体の章汎化
4. #285 / HG-0108d：第1章ending effectsのtyped effect migration
5. #286 / HG-0108e：村書物・予告頁・淀み計算のデータ消費
6. #287 / HG-0108f：宝箱loot table化と正典構成への適合
7. #288 / HG-0108g：第2章試験データでの端到端証明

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
