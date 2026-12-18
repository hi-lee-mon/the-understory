---
{
  "id": "HG-0317",
  "title": "検証停止前のchunk generation settle",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-18",
  "summary": "検証serverの停止要求がchunk generation claimの解放を待ち、VS-28型の保存停止hangを防ぐ",
  "priority": 3,
  "issues": [356],
  "prs": [383],
  "refs": [
    "mod/src/main/java/com/understory/verify/VerificationShutdownService.java",
    "mod/src/main/java/com/understory/verify/VerificationChecker.java",
    "scripts/run-vs-restart-regression.sh",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0103"
    }
  ]
}
---

# 検証停止前のchunk generation settle

## 現在有効な前提
- 検証serverの停止要求は、進行中のchunk generation claimが残る間は即時haltしない。
- claim判定はupdatingChunkMapとpendingUnloadsの両方を見る。どちらかに残れば停止を次tickへ延期する。
- 通常回帰で集計後にrunnerがserverを切断する運用は変えない。再起動回帰の自然停止だけを待たせる。

## 残リスク
- updatingChunkMap/pendingUnloadsはMinecraft内部fieldなので、version upgrade時に名前や構造が変わる可能性がある。
- generation claimが1200tick経っても解放されない場合は診断ログを出してhaltするため、真の生成停滞は依然としてfailになる。

## 次の行動
- #356はPRマージ後に完了。同型hangがgeneration claim 0で再現したら、saveSync/lighting側を別原因として調べる。

## 要点

VS-28再起動回帰で、検証はpassしながら `Saving worlds` から `All dimensions are saved` へ進まないhangが再発した。thread dumpではServer threadが `ChunkMap.processUnloads` から `scheduleUnload` を繰り返し呼んでいた。原因は、停止時にgeneration claimを持つchunkをunloadしようとして `isReadyForSaving()` が永遠にfalseになり、shutdown中の `hasMoreTime=true` が再schedule loopを止められないことだった。

修正は検証ハーネス側へ限定し、`VerificationChecker` からの停止要求を `VerificationShutdownService` 経由にした。claimが残っていればserver tickを通常どおり回し、全dimensionでclaimが解放されてからhaltする。VS-28 first/restartのログでは、1122 holder/8906 claimが3tickで、restart側も575 holder/1587 claimが9tickでsettleした。managedBlockだけではgeneration taskが進まないことを実測で確認したため、通常tickを使う。

実装レビューで、pendingUnloadsへ移動済みのchunkだけを見落とす型を検出し、updating/pending両方を走査する形へ修正した。この型はE41へ追加済み。
