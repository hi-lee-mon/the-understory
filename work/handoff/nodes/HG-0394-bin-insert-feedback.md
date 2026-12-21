---
{
  "id": "HG-0394",
  "title": "ゴミ箱一括投入の納得感",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "ゴミ箱の一括投入が初見で事故に見えないよう、tooltip事前期待・個数スケールの音/粒子feedbackで納得感を作る",
  "priority": 3,
  "issues": [562],
  "prs": [573],
  "refs": [
    "mod/src/main/java/com/understory/item/BinBlockItem.java",
    "mod/src/main/java/com/understory/trashbin/L1TrashBinService.java",
    "mod/src/main/java/com/understory/trashbin/L1TrashBinBlock.java",
    "mod/src/main/java/com/understory/trashbin/L2TrashBinBlock.java",
    "mod/src/main/java/com/understory/trashbin/VillageCommonBinBlock.java",
    "work/audits/bin_insert_feedback_562_2026-12-21.md"
  ],
  "links": []
}
---

# ゴミ箱一括投入の納得感

## 現在有効な前提

- ゴミ箱投入は従来どおり一括。変えたのは期待設定とfeedbackのみ。
- スニーク操作分岐はvanillaのinteraction抑止仕様で不可能——今後も検討しない。
- POOF粒子はneutral白。拾得の朱は色予約で使わない。

## 残リスク

- 低: 音スケールは体験値——実機評価で調整余地。

## 次の行動

- 全件回帰・実機確認・gate・PRのCI確認後にマージしIssue #562をcloseする。B類残りはなく、次はC/D類メモの再現確認またはissue山の再整理。
