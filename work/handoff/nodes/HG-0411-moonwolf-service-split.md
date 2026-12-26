---
{
  "id": "HG-0411",
  "title": "MoonWolfServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-22",
  "summary": "月欠狼service817行をfacade＋3責務クラス（combat/reward/elder）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [626],
  "prs": [628],
  "refs": [
    "work/audits/moonwolf_split_626_2026-12-22.md",
    "mod/src/main/java/com/understory/encounter/MoonWolfService.java",
    "mod/src/main/java/com/understory/encounter/MoonWolfCombatService.java",
    "mod/src/main/java/com/understory/encounter/MoonWolfRewardService.java",
    "mod/src/main/java/com/understory/encounter/MoonWolfElderService.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# MoonWolfServiceの責務分割

## 現在有効な前提

- 月欠狼の外部APIは`MoonWolfService`へ向けたまま——canDamageWolf/grantReward/isPickupSuppressed等の呼び出し側は分割を意識しない
- 依存方向は一方向：elder←combat、rewardは独立
- 殺傷圧の調整はx-high #557論点10確定後——この分割は挙動を変えていない

## 残リスク

- main289行はfacadeと幾何/utilが主体でこれ以上の分割効果は小さい

## 次の行動

- 戦闘調整はCombatService、報酬はRewardService、翁の配置はElderServiceで変更し、mainへ戻さない
