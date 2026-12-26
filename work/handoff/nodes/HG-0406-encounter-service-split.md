---
{
  "id": "HG-0406",
  "title": "UnreadShipEncounterServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "座礁船bossサービス1470行をfacade＋4責務クラス（assault/cargo/supply/presentation）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [611],
  "prs": [612],
  "refs": [
    "work/audits/encounter_split_611_2026-12-21.md",
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java",
    "mod/src/main/java/com/understory/encounter/UnreadShipAssaultService.java",
    "mod/src/main/java/com/understory/encounter/UnreadShipCargoService.java",
    "mod/src/main/java/com/understory/encounter/UnreadShipSupplyService.java",
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterPresentation.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# UnreadShipEncounterServiceの責務分割

## 現在有効な前提

- 座礁船encounterの外部APIは`UnreadShipEncounterService`へ向けたまま——data/insideBossArena/CHAPTER_ID/interactSenderlessLetter/tickEncounter等の呼び出し側は分割を意識しない
- 責務ごとの実体はassault（波状攻撃）・cargo（貨物室/F11/核心）・supply（供給変換/台帳）・presentation（装甲視覚/boss bar）のpackage-privateクラス。依存方向は抽出→serviceの一方向
- boss戦の挙動変更はx-high #557論点10の領域——この分割は挙動を変えていない

## 残リスク

- service640行はまだ大きい——state遷移本体（tickState/rewards）はboss設計の再検討（x-high）と結び付くため今回は分割対象外
- ARMOR_BARS等のstatic状態はserver単位で複数worldが並ぶ場合の分離は既存のまま（分割前と同じ設計）

## 次の行動

- この責務へ触れる変更は該当クラス側で行い、serviceへ戻さない。新しい責務が生まれたらクラスを足す
