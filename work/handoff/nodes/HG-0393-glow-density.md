---
{
  "id": "HG-0393",
  "title": "発見補助の発光輪郭を距離で絞る",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "SalvageObjectEntityの無条件発光を距離cap（半径24・ヒステリシス6）へ変え、月の林39件同時発光の密度混乱を解消する",
  "priority": 3,
  "issues": [561],
  "prs": [571],
  "refs": [
    "mod/src/main/java/com/understory/salvage/SalvageObjectEntity.java",
    "mod/src/main/java/com/understory/verify/Vs16SalvageObjectVerification.java",
    "work/audits/glow_density_561_2026-12-21.md"
  ],
  "links": []
}
---

# 発見補助の発光輪郭を距離で絞る

## 現在有効な前提

- 拾得物の発光輪郭は半径24（ヒステリシス6）で有効化される。壁透過は近距離で維持。
- 拾得トークン正典（発光＋微粒子2チャネル）は呈示の定義で描画距離を定めない——距離capは正典非抵触と解釈。確認メモはimprovement memos経由でx-high #557へ。
- multiplayerのper-player制御は未対応（x-high #157領域）。

## 残リスク

- 低: 半径24は体験値——実機評価で調整余地あり。

## 次の行動

- 全件回帰・実機確認・gate・PRのCI確認後にマージしIssue #561をcloseする。次は#562（一括投棄の納得感）。
