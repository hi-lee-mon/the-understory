---
{
  "id": "HG-0400",
  "title": "結末シーケンスの演出視認性——epilogue後まで予告交付遅延・本文頁直開き・hint配置",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "epilogue visual（色の回帰）が予告頁UIへ隠れる問題を交付遅延で解消し、予告頁の初回表示を本文頁直開きへ、結末選択hintを対応ボタン直下へ修正。epilogue再生完了まで書物が開かないことをVS-26で固定",
  "priority": 3,
  "issues": [591],
  "prs": [592],
  "refs": [
    "work/audits/ending_visibility_591_2026-12-21.md",
    "mod/src/main/java/com/understory/chapter/ChapterEndingService.java",
    "mod/src/main/java/com/understory/client/EndingScreen.java",
    "mod/src/main/java/com/understory/village/VillageBookService.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# 結末シーケンスの演出視認性——epilogue後まで予告交付遅延・本文頁直開き・hint配置

## 現在有効な前提

- 予告頁の自動交付は `blackoutEndsAt + visualTicks + 40tick` まで遅延される。epilogue visualの長さはblackout schemaのdurationTicksと同じで、余韻2秒を足す
- legacy record（blackoutEndsAt未設定）は即時交付の旧動作のまま
- 図鑑の予告頁は題字頁が節構造として残るが、交付時は題字の次の本文頁が直接開く
- 結末選択のhintは対応する選択肢ボタンの直下へ置く。pitchは33px（ボタン20px+hint10px）

## 残リスク

- 複数章を短時間に連続で綴じる場合の演出重なりは正典外なので考慮しない

## 次の行動

- なし——本件は完了。漂着浜fallbackの設計論点は改善メモからx-high送りへ
