---
{
  "id": "HG-0382",
  "title": "ForeignChunkService転移/残置責務の第二段分離",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "ForeignChunkServiceから転移filter・rollback・残置責務をForeignTransferServiceへ分離する",
  "priority": 2,
  "issues": [535],
  "prs": [536],
  "refs": [
    "mod/src/main/java/com/understory/foreign/ForeignChunkService.java",
    "mod/src/main/java/com/understory/foreign/ForeignTransferService.java",
    "mod/src/main/java/com/understory/foreign/ForeignSiteTerrainService.java",
    "scripts/check_foreign_hotpath_scan.py",
    "work/audits/foreign_transfer_split_535_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0372"
    }
  ]
}
---

# ForeignChunkService転移/残置責務の第二段分離

## 現在有効な前提

- `ForeignChunkService` は公開入口のfacadeとして残り、公開API signatureは変えない。
- 転移時の不安定filter・携行品nested走査・rollback・残置記録・残置entity整合は `ForeignTransferService` が持つ。
- 発見者判定はfacadeからlazyなsupplierで注入し、分割先はfacadeへ逆依存しない。
- gameplay意味・正典・save schema・content registry・measurement contractは変更しない。
- 羅針盤・発見者overlay・cue・接触tickはfacade側へ残り、第三段候補である。

## 残リスク

- `snapshotContainer`/`restoreContainer` は通常転移 `TransferService` との重複が残る。共通化は後続改善。
- `ForeignTransferService` も432行あり、Chapter 2以降で転移種別が増えるならfilter・rollback・残置をさらに分ける余地がある。
- 実clientでの見え方変更は意図していない。自動回帰はserver権威の転移・残置・measurementを確認するが、最終的な視認性は公開前プレイテストで確認する。

## 次の行動

- 完了済み。参照のみ。羅針盤・発見者overlay・cue・接触tickの第三段分離は、残責務の利用頻度を見て別Issueで判断する。

## 要点

`ForeignChunkService` は第一段分離後も転移filter・rollback・残置品を抱えて約1000行だった。第二段ではそれらを `ForeignTransferService` へ移し、facade 654行＋転移service 432行へ分ける。公開入口は変えず、呼び出し側の変更はない。

`enterForeign` のmeasurement呼出順序（beginTransferBurst→filter→noteDestination→changeDimension→recordTransferEnter→storeLeftovers）は据え置き。発見者判定はsupplierで遅延注入し、元実装の評価地点と逆依存のない構造を両立させた。

`ensureLeftoverEntities` の実装ownerが移るため、`check_foreign_hotpath_scan.py` もfacadeではなく `ForeignTransferService` を検査するよう追随させた。

## 完了条件

- 転移/残置責務が専用classへ分離され、`ForeignChunkService` が薄いfacadeへ近づく
- public static method/field/recordのsignatureが分割前後で同じ
- gameplay意味・save schema・content registry意味・measurement contractを変えない
- compile/JUnitがPASSする
- VS-28/VS-31/VS-35/VS-38/VS-40/VS-41がPASSする
- runtime変更なので全件通常回帰と全件再起動回帰を実施し、PR本文へ `全件回帰実施` と結果を記載する
- 監査・handoff・risk受入・fast/standard gate・PR/CI/merge/closeoutが完了する

## 完了証跡

- `scripts/gradle-run.sh compileJava` PASS。JUnit 48件PASS（`/tmp/test535.log`）
- public API互換: 分割前後でpublic static method欠落・追加・signature差なし（`/tmp/public_api_535_before.log` / `/tmp/public_api_535_after.log`）
- targeted回帰: VS-28/29/31/35/38 ALL PASS（`/tmp/vs535_targeted_final.log`）
- VS-40 measurement gameplay `pass=26 fail=0`、VS-41 discovery measurement `pass=15 fail=0`（`/tmp/vs535_40.log` / `/tmp/vs535_41.log`）
- 全件通常回帰: 50件ALL PASS、aggregate `pass=2348 fail=0`（`/tmp/vs535_full_normal.log`）
- 全件再起動回帰: 11件ALL PASS、first/write `pass=382 fail=0`・restart/verify `pass=388 fail=0`（`/tmp/vs535_restart.log`）
- handoff graph generate/check/selftest PASS（114node、warning 0件）
- fast gate PASS（`/tmp/gate535_fast.log`）
- standard gate PASS（`/tmp/gate535_standard.log`、OSV direct 0件）
- D268/D269をreview checklistへ追加
- risk受入票RV-2026-12-20-38をdocs/42へ記録
- PR #536をmain `7cb75d0` へmerge
