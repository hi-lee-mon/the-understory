---
{
  "id": "HG-0413",
  "title": "MoonlightEnvironmentServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-22",
  "summary": "月光環境service680行をfacade＋4責務クラス（beast/roots/streaks/cycle）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [633],
  "prs": [634],
  "refs": [
    "work/audits/moonlight_split_633_2026-12-22.md",
    "mod/src/main/java/com/understory/moonlight/MoonlightEnvironmentService.java",
    "mod/src/main/java/com/understory/moonlight/MoonlightBeast.java",
    "mod/src/main/java/com/understory/moonlight/MoonlightRoots.java",
    "mod/src/main/java/com/understory/moonlight/MoonlightStreaks.java",
    "mod/src/main/java/com/understory/moonlight/MoonlightCycle.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# MoonlightEnvironmentServiceの責務分割

## 現在有効な前提

- 月光環境の外部APIは`MoonlightEnvironmentService`へ向けたまま——isMoonlit/syncCycle/materializeBeast等の呼び出し側は分割を意識しない
- 依存方向は層状一方向：cycle基底←roots←streaks、beastはmainの共有幾何へ依存
- 月光環境のcue/難度調整はx-high材料メモ確定後——この分割は挙動を変えていない

## 残リスク

- main273行はfacadeと共有幾何が主体でこれ以上の分割効果は小さい

## 次の行動

- 獣の調整はBeast、根の開閉はRoots、光の条はStreaks、cycle同期はCycleで変更し、mainへ戻さない
