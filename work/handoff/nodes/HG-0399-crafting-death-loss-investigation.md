---
{
  "id": "HG-0399",
  "title": "作業台入力品の死亡消失観測の調査とVS-04回帰カバレッジ（bugなし・確認位置ずれ）",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "作業台UI入力品が死亡時に消失する観測を精密再現し、bugではなく遺留物配置位置と確認位置のずれによるartifactと確定。vanilla CraftingMenu経路の回帰fixtureをVS-04へ追加し全経路を固定",
  "priority": 3,
  "issues": [587],
  "prs": [589],
  "refs": [
    "work/audits/crafting_menu_death_loss_587_2026-12-21.md",
    "mod/src/main/java/com/understory/verify/Vs04DeathRespawnVerification.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# 作業台入力品の死亡消失観測の調査とVS-04回帰カバレッジ

## 現在有効な前提

- 死亡喪失の全経路（inventory・cursor・2x2・vanilla作業台menu・custom menu）は`LivingDeathEvent`で正しく捕捉され、喪失品は遺留物へ必ず入る。menu closeよりdeath eventが先なので取出し競合はない
- 遺留物配置は死亡座標が置けないとき近傍検索でずれる——回収可能性は保たれるが見た目の位置は死亡座標と一致しないことがある
- custom menu（SalvageForgeMenu/NamingStandMenu）は`ItemCombinerMenu`継承で抽出対象に含まれる。新規menuを足すときは`hasTransientInputSlots`の網羅を確認する

## 残リスク

- なし。新規menu種別を追加する際の取出し対象確認はreview checklistの既存項目と開発者の注意に委ねる

## 次の行動

- closeoutでstatus: completedへ
