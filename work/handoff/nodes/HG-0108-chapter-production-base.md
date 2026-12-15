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
- Issue #282 / HG-0108aがPR #291でmainへ入り、schema v2・preview_pages・content_owner・registry/canonical-text contract・横断lintが利用可能である。
- schemaはまだ宣言層であり、chapter01 gameplay runtimeの章汎化consumerはHG-0108c/d以降である。
- 正典変更が必要な本体設計はないが、docs/48のマルチ予告記述は #289 でユーザー確認へ分離したままである。

## 残リスク
- registry contractのplanned adapter/effect entryは#284/#285/#288で消費されるまで残るため、放置をlintだけに頼らず追跡する。
- 共有/個別保存migrationとnetwork payload変更はVS-26/28/36/37/42へ影響しやすい。
- chapter05 preview sound、preview illustration、chapter04 Y-6 loreはforward referenceであり、後続Issueで実体化が必要である。

## 次の行動
- 次は #283 / HG-0108b で共通章状態schema v3と個別`PlayerChapterStates` migrationを実装し、その後 #284〜#288 を依存順に進める。

## 要点

監査問題01。現行は `PLAYER_CHAPTER01` など章1前提で、第2章はデータ追加だけでは作れない。章の場所列・進行・結末・救出条件・検証をschema化する。

## 実装Issue分割

1. #282 / HG-0108a：章schema v2・preview definition・content lint——**完了（PR #291）**
2. #283 / HG-0108b：共通章状態schema v3と個別`PlayerChapterStates` migration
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
