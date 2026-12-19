---
{
  "id": "HG-0317",
  "title": "検証停止前のchunk generation settle",
  "type": "implementation",
  "status": "superseded",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "generation claim待ちを導入した履歴ノード。現行の停止条件はHG-0329",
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
- このノードは履歴。現行の停止条件と診断手順はHG-0329を正本として読む。
- generation claim待ちは必要だが十分条件ではない。生成task・saveSync・queue・lightingも見る。

## 残リスク
- なし。generation claim 0後の保存停止hangはIssue #404 / HG-0329で処理済み。

## 次の行動
- 完了済み。現行手順だけが必要ならHG-0329を読む。

## 要点

VS-28再起動回帰で、検証はpassしながら `Saving worlds` から `All dimensions are saved` へ進まないhangが再発した。thread dumpではServer threadが `ChunkMap.processUnloads` から `scheduleUnload` を繰り返し呼んでいた。原因は、停止時にgeneration claimを持つchunkをunloadしようとして `isReadyForSaving()` が永遠にfalseになり、shutdown中の `hasMoreTime=true` が再schedule loopを止められないことだった。

修正は検証ハーネス側へ限定し、`VerificationChecker` からの停止要求を `VerificationShutdownService` 経由にした。claimが残っていればserver tickを通常どおり回し、全dimensionでclaimが解放されてからhaltする。VS-28 first/restartのログでは、1122 holder/8906 claimが3tickで、restart側も575 holder/1587 claimが9tickでsettleした。managedBlockだけではgeneration taskが進まないことを実測で確認したため、通常tickを使う。

実装レビューで、pendingUnloadsへ移動済みのchunkだけを見落とす型を検出し、updating/pending両方を走査する形へ修正した。この型はE41へ追加済み。
