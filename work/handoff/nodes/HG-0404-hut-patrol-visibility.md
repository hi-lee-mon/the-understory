---
{
  "id": "HG-0404",
  "title": "小屋系施設の巡回立ち位置を南ドア屋外の軒の外へ",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "小屋系施設5種の巡回立ち位置を屋内中央から南ドア屋外の軒の外(z+4)へ。村人が村の通りから見えるようになり、救助した翁や住人の存在が視認できる",
  "priority": 3,
  "issues": [601],
  "prs": [604],
  "refs": [
    "work/audits/elder_hut_visibility_601_2026-12-21.md",
    "mod/src/main/java/com/understory/village/VillageDailyLifeService.java",
    "mod/src/main/java/com/understory/verify/Vs35StructureVillageVerification.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# 小屋系施設の巡回立ち位置を南ドア屋外の軒の外へ

## 現在有効な前提

- 小屋はhalfZ=2・南向きドア（z+2開口）・軒スラブはz+3まで張り出す。z+4が軒の外へ完全に出る最小の位置
- 手入れの演技（粒子・音）はanchor基準で屋内へ発生する。立ち位置は演技の向き・視認だけを決める
- letter_officeはtemplate構造で別設計。開放構造は影問題がなく据え置き

## 残リスク

- なし

## 次の行動

- 完了済み——再発防止として、構造物へ張り出し軒を追加するときはinteraction位置との幾何関係を確認する
