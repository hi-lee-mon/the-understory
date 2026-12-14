---
{
  "id": "HG-0106",
  "title": "永続データ寿命と圧縮",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "設計レビューと実装分割が完了。次はIssue #226 HG-0106aで配達台帳lifecycle/indexとcompact archiveを実装する",
  "priority": 55,
  "issues": [225, 226, 227, 228, 229, 230],
  "prs": [],
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0105"
    },
    {
      "rel": "next",
      "target": "HG-0107"
    }
  ]
}
---

# 永続データ寿命と圧縮

## 要点

監査問題03。`discardHistory`・配達記録・placement世代・終章正本の寿命を分け、正本を落とさずに重いsnapshotと揮発履歴を圧縮する。設計Issue #225のレビューと実装分割は完了。正典変更は不要と判断した。

## 設計結果（Issue #225）

推奨案は段階実装。主要契約は次のとおり。

1. 新しいheap projection SavedDataは作らない。通常投棄分は `PlayerDiscards.discardStatistics`、degrade分は `OriginDeliveryData` 内のowner別集計を正本にし、heap表示時に合成する
2. `discardHistory` は直近ring（推奨32件）へし、`discard_event_count`・`heap_category:*`・`heap_physical:<originType>|<itemId>`・`heap_non_origin_count`・`origin_individual_count`・`small_choice:<type>` を長期統計へする
3. 配達lifecycleは `active-in-flow`（undelivered/materialized）、`item-custody`（held/returned）、`closed`（degraded/invalid）の3群。custody/closedではitem snapshotを落としたcompact recordにする
4. compact recordは返却/届け物とhidden重複取得防止のtombstone。`memoryCount = activeMemoryCount + degradedCount + custodyCount` を不変条件にする
5. placementではdiscard object世代を `maxSupersededGeneration/maxTakenGeneration` へ圧縮し、origin delivery terminal tombstoneはcompact delivery archiveへ寄せる
6. canonical degradationはactive-only容量で、古いactive memoryから個数単位で縮退する。遭遇コア・pickup locked・序章完了前のinvitationBaitは保護する
7. client syncはowner-only経路を残しつつwhitelist projectionにし、初版は `schemaVersion` のみ送る
8. 二度棄て/特大物は正典の個別記憶対象だけ個別正本化し、普通のガラクタは種類×量へ圧縮する。canonical individual memoryはhard deleteせず、snapshot dedupと監視で抑える

## 実装Issue分割

- Issue #226 HG-0106a：配達台帳lifecycle/index、compact archive、client sync whitelist——**次に着手**
- Issue #227 HG-0106b：heap統計、discardHistory ring、consumer移行
- Issue #228 HG-0106c：discard object世代とplacement terminal行の圧縮
- Issue #229 HG-0106d：canonical graceful degradation
- Issue #230 HG-0106e：二度棄て・特大物のterminal truth compression/guard

## レビュー結果

- 設計レビューR1：heap投影冪等性、terminal compact archive、active memory解放、個数単位degrade、client全量syncを指摘
- 設計レビューR2：共有heap projectionをやめて正本一元化、遭遇コア/invitationBait保護、custody状態分離、二度棄て無選別snapshotを指摘
- 設計レビューR3：event count、consumer移行表、owner-only whitelist sync、invitationBait保護解除、hard cap方針、整数飽和を確定
- チケットレビューR1/R2：個数不変条件、network projection初版、migration式、protection probe、hidden stack正本、個別記憶classifier、回帰suiteを各Issueへ反映
- checklistへ C37/D77/D78/D79 を追加済み
