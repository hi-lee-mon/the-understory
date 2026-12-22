---
{
  "id": "HG-0412",
  "title": "DiscardHeapServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-22",
  "summary": "heap service837行をfacade＋4責務クラス（plots/aggregates/signs/physical-objects）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [629],
  "prs": [631],
  "refs": [
    "work/audits/heap_split_629_2026-12-22.md",
    "mod/src/main/java/com/understory/discard/DiscardHeapService.java",
    "mod/src/main/java/com/understory/discard/DiscardHeapPlots.java",
    "mod/src/main/java/com/understory/discard/DiscardHeapAggregates.java",
    "mod/src/main/java/com/understory/discard/DiscardHeapSigns.java",
    "mod/src/main/java/com/understory/discard/DiscardHeapPhysicalObjects.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# DiscardHeapServiceの責務分割

## 現在有効な前提

- heapの外部APIは`DiscardHeapService`へ向けたまま——syncOwner/expansionStage/aggregateCategoryOfBlock等の呼び出し側は分割を意識しない
- 依存方向は一方向：signs→plots+aggregateのみ
- 投棄feedbackの調整はx-high材料メモ確定後——この分割は挙動を変えていない

## 残リスク

- main346行はowner sync/統計が主体でこれ以上の分割効果は小さい

## 次の行動

- 塊の見え方はAggregates、区画/床はPlots、看板はSigns、物理オブジェクトはPhysicalObjectsで変更し、mainへ戻さない
