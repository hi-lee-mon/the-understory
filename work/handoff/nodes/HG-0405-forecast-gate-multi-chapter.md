---
{
  "id": "HG-0405",
  "title": "複数章完了局面の予告交付ゲート修正",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "chapter02結末の暗転/epilogueが古い予告頁で隠れるbugを修正——窓計算を全章対象へ・交付はtargetにつき1度・交付本文の頁を直接開く",
  "priority": 3,
  "issues": [606],
  "prs": [608],
  "refs": [
    "work/audits/forecast_gate_multi_chapter_606_2026-12-21.md",
    "mod/src/main/java/com/understory/chapter/ChapterEndingService.java",
    "mod/src/main/java/com/understory/village/VillageBookService.java",
    "mod/src/main/java/com/understory/verify/Vs26ChapterEndingVerification.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# 複数章完了局面の予告交付ゲート修正

## 現在有効な前提

- 結末を綴んだ直後の章は暗転終了まで`worldEffectsApplied`が立たず`applied`へ入らない——交付窓やeffect依存の判定を`applied`基準で書くと暗転中の章が見えない
- 書物内の予告頁の順序は章entryの格納順であって交付順ではない——「最終頁＝最新」は成り立たない
- 交付はepilogue完了＋余韻40tick後。記録は直近の完了章（blackoutEndsAt最大）へ1度だけ

## 残リスク

- 既存worldの重複記録はmigrationしない（新たな重複は防止済み。既存の重複表示は残るが無害）
- `limitPages`80頁capで予告節が欠けるpre-existing edgeは未対応（実用上到達困難）

## 次の行動

- 完了後は、予告交付に関わる状態（`worldEffectsApplied`の立つタイミング・章entry格納順）を変える変更の際にVS-26の複数章fixtureを確認する

## 教訓（fixture設計）

- fixtureは実機の観測から逆算して作る——`worldEffectsApplied=true`で鍛えた初版fixtureは実機と違う経路を検証していて、実機検証で初版修正の不十分さが露呈した
