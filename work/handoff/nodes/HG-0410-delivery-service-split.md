---
{
  "id": "HG-0410",
  "title": "OriginDeliveryServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-22",
  "summary": "配達service907行をfacade＋2責務クラス（targeting/reconcile）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [621],
  "prs": [624],
  "refs": [
    "work/audits/delivery_split_621_2026-12-22.md",
    "mod/src/main/java/com/understory/discard/OriginDeliveryService.java",
    "mod/src/main/java/com/understory/discard/OriginDeliveryTargeting.java",
    "mod/src/main/java/com/understory/discard/OriginDeliveryReconcile.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# OriginDeliveryServiceの責務分割

## 現在有効な前提

- 配達の外部APIは`OriginDeliveryService`へ向けたまま——destinationFor/onPicked/isTerminalPlacement等の呼び出し側は分割を意識しない
- targetingは純粋計算層（依存なし）——アフィニティ循環（#350）の実装はここへ手を入れる
- 実体化reconcileと終端配置は相互参照が強く1クラス（OriginDeliveryReconcile）

## 残リスク

- main534行のmemory制御はdegradation判定とオーケストレーションが混ざるが、これ以上の分割効果は小さい

## 次の行動

- 配達先計算はTargeting、実体化/終端はReconcileで変更し、mainへ戻さない
