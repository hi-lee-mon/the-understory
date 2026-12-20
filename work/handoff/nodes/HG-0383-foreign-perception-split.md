---
{
  "id": "HG-0383",
  "title": "ForeignChunkService知覚責務の第三段分離",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "ForeignChunkServiceから発見者overlay・発見・羅針盤・cue・接触の知覚実装をForeignPerceptionServiceへ分離する",
  "priority": 2,
  "issues": [538],
  "prs": [539],
  "refs": [
    "mod/src/main/java/com/understory/foreign/ForeignChunkService.java",
    "mod/src/main/java/com/understory/foreign/ForeignPerceptionService.java",
    "mod/src/main/java/com/understory/foreign/ForeignTransferService.java",
    "mod/src/main/java/com/understory/foreign/ForeignSiteTerrainService.java",
    "scripts/check_foreign_hotpath_scan.py",
    "work/audits/foreign_perception_split_538_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0382"
    }
  ]
}
---

# ForeignChunkService知覚責務の第三段分離

## 現在有効な前提

- `ForeignChunkService` は公開入口のfacade（307行）として残り、公開API signatureは変えない。
- 発見者overlay・偽表示同期・発見記録・culminated生成・縁の羅針盤・cue・接触tickは `ForeignPerceptionService`（421行）が持つ。
- 依存方向はfacade→perception/transfer/terrainの片方向で、perception→transferは接触転移triggerの片方向だけ。perception→facadeの逆行参照はない（公開record型参照を除く）。
- gameplay意味・正典・save schema・content registry・measurement contractは変更しない。
- これで巨大service分解の方針決定にある `ForeignChunkService` の三段分離は完結した。

## 残リスク

- Chapter 3以降で章固有cueや知覚ルールが増えるなら、overlay同期系と発見/羅針盤/cue系をさらに分ける余地がある。
- `resolveCompassTarget` の戻り型は公開API互換のため `ForeignChunkService.CompassTarget` を参照する。型参照だけで振る舞いの逆依存はない。
- 実clientでの見え方変更は意図していない。最終的な視認性は公開前プレイテストで確認する。

## 次の行動

- 完了済み。参照のみ。`snapshotContainer`/`restoreContainer` の転移経路間重複は、次に転移経路へ触るタイミングで改善メモどおり検討する。

## 要点

第二段後もfacade本体に残っていた知覚実装約300行を `ForeignPerceptionService` へ移し、facadeは公開API委譲とイベントcoordinationだけになった。偽表示同期と発見/羅針盤/cueは「発見者にだけ見せる」状態を共有するため1serviceへまとめた。

hotpath lintは実装owner追随へ更新し、複数行signatureのowner誤帰属を直し、第一段で漏れていた `ForeignSiteTerrainService` の全件scan走査も追加した。terrainの正当なglobal scan2件とperceptionの `synchronizeRealBlocks` は理由付きallowlistで管理する。

## 完了条件

- 知覚実装が `ForeignPerceptionService` へ分離され、`ForeignChunkService` は公開API委譲とイベント入口だけになる
- public static method/field/recordのsignatureが分割前後で同じ
- measurement呼出順序と `enterForeign` trigger条件を変えない
- gameplay意味・save schema・content registry意味・measurement contractを変えない
- hotpath lintが実装owner追随へ更新され、check/selftestがPASSする
- compile/JUnitがPASSする
- VS-28/VS-29/VS-31/VS-35/VS-38/VS-40/VS-41がPASSする
- runtime変更なので全件通常回帰と全件再起動回帰を実施し、PR本文へ `全件回帰実施` と結果を記載する
- 監査・handoff・risk受入・fast/standard gate・PR/CI/merge/closeoutが完了する

## 完了証跡

- PR #539がmain `08acb73` へマージ済み。CI build/review-evidence PASS、Devin Review実施済みで指摘なし。
- compile/JUnit 48件PASS、public API差なし（44件一致）、移動21method本文比較一致。
- targeted VS-28/29/31/35/38 ALL PASS、VS-40 `pass=26 fail=0`、VS-41 `pass=15 fail=0`。
- 全件通常回帰50件ALL PASS aggregate `pass=2348 fail=0`、全件再起動回帰11件ALL PASS first/write `pass=378 fail=0`・restart/verify `pass=340 fail=0`。
- fast/standard gate PASS、RV-2026-12-20-39記録済み。
