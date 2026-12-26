---
{
  "id": "HG-0388",
  "title": "boss遭遇の手紙・核心entity hitboxを表示へ揃える",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "boss戦の開封手紙・F11・核心で表示約1mに対しhitboxが0.18〜0.55しかなく照準が乗っても反応しない問題を、#503と同型に表示spansへ揃えて修正する",
  "priority": 3,
  "issues": [553],
  "prs": [554],
  "refs": [
    "mod/src/main/java/com/understory/foreign/UnderstoryEntities.java",
    "mod/src/main/java/com/understory/verify/Vs56UnreadShipBossVerification.java",
    "work/audits/boss_interaction_hitbox_553_2026-12-21.md"
  ],
  "links": []
}
---

# boss遭遇の手紙・核心entity hitboxを表示へ揃える

## 現在有効な前提

- display entityのhitboxはinteraction pickingへ効く。表示倍率とhitboxは同じspansへ揃える（#503の結晶・#553のboss entityで確立した規則）。
- sealed/senderlessは1.0×0.5、核心はrenderer scale 1.75へ揃え1.75×1.75。寸法はVS-56で固定。

## 残リスク

- 実機での体感確認は未実施。次回playtestで確かめる。

## 次の行動

- 全件回帰・gate・PRのCI確認後にマージしIssue #553をcloseする。
