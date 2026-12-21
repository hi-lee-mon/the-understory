---
{
  "id": "HG-0389",
  "title": "改善メモ17件の方針会話と振り分け",
  "type": "workflow",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "実client探索2回分の改善メモ17件をA:x-high(7)/B:main実装(6メモ→5Issue)/C:再現確認(2)/D:自然進行再検証(2)へ振り分け、B類をIssue #558-#562へ展開した",
  "priority": 3,
  "issues": [556, 557, 558, 559, 560, 561, 562],
  "prs": [563],
  "refs": [
    "work/todo/xhigh_playtest_experience_design_557.md",
    "work/scrum/improvement_memos.md",
    "work/audits/memo_triage_556_2026-12-21.md"
  ],
  "links": []
}
---

# 改善メモ17件の方針会話と振り分け

## 現在有効な前提

- x-high queueは15件INCOMPLETE。実client探索の体験設計論点は`xhigh_playtest_experience_design_557.md`へ集約。
- main実装laneはIssue #558（F11視認）・#559（フォント視認性）・#560（翁埋没）・#561（赤輪郭密度）・#562（投棄納得感）が動ける。
- 配達中の敵性は正典解釈待ち——`shouldStopHostility`はboss状態を見ないコード事実を論点5へ記録済み。

## 残リスク

- 低: C/D類4件は再現確認待ちで滞留する。次回playtestで確認する運用。

## 次の行動

- B類Issueを優先順（#558→#559→#560→#561→#562の見込み）で実装消化する。
