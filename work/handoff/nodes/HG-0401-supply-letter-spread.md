---
{
  "id": "HG-0401",
  "title": "boss戦供給手紙の重なり回避——空いているanchorへ分散",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "供給手紙の着地anchor選択で占有済みを避け、同一座標への重なりで開封済みか分からない問題を解消。全anchor占有時は従来どおり最近接。VS-56で分散を固定",
  "priority": 3,
  "issues": [594],
  "prs": [],
  "refs": [
    "work/audits/supply_letter_spread_594_2026-12-21.md",
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# boss戦供給手紙の重なり回避——空いているanchorへ分散

## 現在有効な前提

- 供給手紙の着地先はwave landing anchorの中で占有されていない最近接。全部埋まっていれば重なりを許容して最近接
- 台帳修復（arena外へ出た手紙の戻し）でも同じ回避ロジックを使い、自分自身の位置は占有判定から外す

## 残リスク

- なし（重なり自体はgameplayを壊さず視認性の問題のみ）

## 次の行動

- closeoutでstatus: completedへ
