---
{
  "id": "HG-0390",
  "title": "貨物室F11の視認性を上げる",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "boss戦P3で貨物室開放に気づけない問題を、封じられていた戸口（blockade位置）での開場粒子とF11在庫中の間欠粒子で解消する",
  "priority": 3,
  "issues": [558],
  "prs": [565],
  "refs": [
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java",
    "work/audits/f11_visibility_558_2026-12-21.md"
  ],
  "links": []
}
---

# 貨物室F11の視認性を上げる

## 現在有効な前提

- F11発見は3連鎖：開放に気づく→戸口へ行く→室内で見る。F11自体はsetGlowingTag(true)で壁透過の輪郭を持つ。
- 開場の合図は「戦闘中封じられていた戸口（boss_cargo_blockade）」で示すのが最も効く——プレイヤーが既知の場所だから。
- fireSharedMomentはmeasurement hookでplayer向け表示ではない。chatの新規正典文面はx-high領域（Issue #557論点3/4）。

## 残リスク

- 低: 粒子の視覚確認は実client未実施。次回playtestで確かめる。

## 次の行動

- 全件回帰・gate・PRのCI確認後にマージしIssue #558をcloseする。次は#559（フォント視認性）。
