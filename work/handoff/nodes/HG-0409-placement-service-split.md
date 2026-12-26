---
{
  "id": "HG-0409",
  "title": "ContentPlacementServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-22",
  "summary": "placement1015行をfacade＋5責務クラス（拾得物/環境文字/NPC/構造物/封じた手紙）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [620],
  "prs": [622],
  "refs": [
    "work/audits/placement_split_620_2026-12-22.md",
    "mod/src/main/java/com/understory/salvage/ContentPlacementService.java",
    "mod/src/main/java/com/understory/salvage/SalvageObjectPlacement.java",
    "mod/src/main/java/com/understory/salvage/EnvironmentTextPlacement.java",
    "mod/src/main/java/com/understory/salvage/NpcPlacement.java",
    "mod/src/main/java/com/understory/salvage/StructurePlacement.java",
    "mod/src/main/java/com/understory/salvage/SealedLetterPlacement.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# ContentPlacementServiceの責務分割

## 現在有効な前提

- placementの外部APIは`ContentPlacementService`へ向けたまま——materialize/retire/environmentTextComponentの呼び出し側は分割を意識しない
- 依存方向は一方向：salvage/envtextが底、letters/npc/structureがその上
- materialize制御（queue/gate/優先度/chunk連携）はmainの責務——個別実体化は各責務クラス

## 残リスク

- main437行はmaterialize制御のオーケストレーションが主体でこれ以上の分割効果は小さい

## 次の行動

- 拾得物/環境文字/NPC/構造物/封じた手紙の実体化へ触れる変更は該当クラス側で行い、mainへ戻さない
