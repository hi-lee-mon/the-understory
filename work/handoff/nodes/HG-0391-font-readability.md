---
{
  "id": "HG-0391",
  "title": "結末選択hintと文書フォントの視認性",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "歪み演出フォントfadedで描かれていた警告/hint/カウントをbodyへ切替え、oversampleを3.0へ上げて描画を鮮明化する",
  "priority": 3,
  "issues": [559],
  "prs": [567],
  "refs": [
    "mod/src/main/java/com/understory/client/EndingScreen.java",
    "mod/src/main/resources/assets/understory/font/body.json",
    "mod/src/main/resources/assets/understory/font/faded.json",
    "work/audits/font_readability_559_2026-12-21.md"
  ],
  "links": []
}
---

# 結末選択hintと文書フォントの視認性

## 現在有効な前提

- `faded`は歪み演出フォント——飾り・フレーバー専用。情報テキスト（警告・hint・カウント）は`body`で描く原則。
- oversample 3.0で鮮明化済み。size 9.0の拡大は実機評価待ちの後続候補。

## 残リスク

- 低: size自体の小ささは残る。実機で不足なら別Issue。

## 次の行動

- 実機視認確認後にPR・マージしIssue #559をcloseする。次は#560（翁埋没）。
