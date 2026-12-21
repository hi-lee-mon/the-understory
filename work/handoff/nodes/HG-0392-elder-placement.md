---
{
  "id": "HG-0392",
  "title": "月見翁の初期配置クリアランス",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "月見翁の初期配置がカートグラフィーテーブルと樽へゼロクリアランスで挟まれ視覚埋没していた問題を、配置を小屋中央へ移して解消し、VS-23でクリアランスを構造固定する",
  "priority": 3,
  "issues": [560],
  "prs": [569],
  "refs": [
    "mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/moon_viewing_elder.json",
    "mod/src/main/java/com/understory/verify/Vs23MoonForestVerification.java",
    "work/audits/elder_placement_560_2026-12-21.md"
  ],
  "links": []
}
---

# 月見翁の初期配置クリアランス

## 現在有効な前提

- 重要NPCの初期配置は水平4方向にsolid家具2面以上へ密着しない。VS-23で構造固定済み。
- 小屋灯りはlantern実在・中央照度13で、薄暗さは雰囲気の範囲（C類メモは確認済みで閉じた）。

## 残リスク

- 低: 巡回中の一時的接触はvanilla AIの範囲。

## 次の行動

- 全件回帰・実機確認・gate・PRのCI確認後にマージしIssue #560をcloseする。次は#561（赤輪郭密度）。
