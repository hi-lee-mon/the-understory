---
{
  "id": "HG-0387",
  "title": "L1ゴミ箱のrecipe unlock advancement追加",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "板材入手でvanillaレシピ本へL1ゴミ箱が解禁されるようにし、JEI非依存の初回発見導線を確保する",
  "priority": 3,
  "issues": [550],
  "prs": [551],
  "refs": [
    "mod/src/main/resources/data/understory/advancement/recipes/misc/l1_trash_bin.json",
    "work/audits/l1_recipe_unlock_550_2026-12-20.md"
  ],
  "links": []
}
---

# L1ゴミ箱のrecipe unlock advancement追加

## 現在有効な前提

- vanillaのレシピ本表示はadvancement駆動。L1は板材入手で解禁、L2は招待状主条件のまま。
- 他のcrafting recipeもunlock advancementを持たない（JEI依存）。正典上の教示経路の確認後に別途監査する。

## 残リスク

- recipe bookの新規badge表示までは保証しない（vanilla任せ）。

## 次の行動

- なし。PR #551はmain `75d841f` へマージ済み。実機検証で初版のtag配列形式の不発を検出し文字列形式へ修正、板材入手→解禁toast→クラフト台レシピ本表示まで確認済み。
