---
{
  "id": "HG-0372",
  "title": "ForeignChunkServiceの地形worldgen第一段分離",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "ForeignChunkServiceから地形生成・worldgen捕捉・地表scanをForeignSiteTerrainServiceへ分離し、公開APIとgameplay意味を保つ",
  "priority": 2,
  "issues": [508],
  "prs": [510],
  "refs": [
    "mod/src/main/java/com/understory/foreign/ForeignChunkService.java",
    "mod/src/main/java/com/understory/foreign/ForeignSiteTerrainService.java",
    "mod/src/main/java/com/understory/foreign/ForeignDeterminism.java",
    "work/audits/foreign_terrain_split_508_2026-12-20.md",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0371"
    }
  ]
}
---

# ForeignChunkServiceの地形worldgen第一段分離

## 現在有効な前提

- 公開入口は `ForeignChunkService` へ残し、地形生成・worldgen捕捉・地表scanは `ForeignSiteTerrainService` が持つ。
- `ForeignWorldData.get(server)` がforeign台帳アクセスの共通入口で、決定論hashは `ForeignDeterminism` が持つ。
- gameplay意味・正典・save schema・content registry・measurement contractは変えない。

## 残リスク

- 第一段なので、発見者overlay・転移filter・残置品・羅針盤は `ForeignChunkService` に残る。
- `ForeignSiteTerrainService` も490行あり、Chapter 2以降の地形種別増加時はさらに分ける余地がある。

## 次の行動

- 完了済み。参照のみ。後続でforeign残責務を分けるときはD262を確認し、汎用data accessや決定論hashをfeature helperへ閉じ込めない。

## 要点

worldgenスレッドからの引き渡しは従来どおりqueueを使い、server tick側だけがSavedDataへ反映する。段階生成は1tick1列のままで、完了時だけcoordinatorが発見者overlayを送る。位置決定・fallback・地形捕捉の算法は移動だけであり、public static method 42件のsignatureは変えていない。

## 完了条件

- 地形生成/worldgen捕捉が専用classへ分離される
- 公開API・worldgen引き渡し順序・段階生成・fallback・共有/個別site位置決定が変わらない
- VS-28/VS-29/VS-31/VS-35/VS-38がPASSする
- runtime変更に対応する全件通常/再起動回帰を実施する
- 監査・handoff・risk受入・fast/standard gate・PR/CI/merge/Issue #508 closeが完了する

## 完了証跡

- compile/JUnit 48件PASS（`/tmp/test508final.log`）
- targeted VS-28/29/31/35/38はALL PASS（`/tmp/vs508_targeted_final.log`）
- 全件通常回帰50件ALL PASS、aggregate `pass=2348 fail=0`（`/tmp/vs508_full_normal.log`）
- 全件再起動回帰11件ALL PASS、aggregate `pass=772 fail=0`（`/tmp/vs508_restart.log`）
- public static method 42件・public field 1件・public record 1件は分割前後で差なし（`/tmp/public_api_508.log`）
- 移動method本文比較は19methodとoverload一致（`/tmp/method_compare_508.log`）
- fast/standard gateはPASS。standardではasset再生成一致・公開package/evidence・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件まで確認（`/tmp/gate508_standard.log`）
