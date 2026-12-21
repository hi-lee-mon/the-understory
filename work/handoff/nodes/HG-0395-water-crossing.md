---
{
  "id": "HG-0395",
  "title": "月の森への水上横断ルートの溺死解消",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "浜→月の森のbanked_bridge_flow土手を幅員拡大・嵩上げ・専用表面材で歩行維持できる渡りへ直し、正規ルート上の溺死を解消する",
  "priority": 3,
  "issues": [575],
  "refs": [
    "mod/src/main/java/com/understory/worldgen/IslandSkeleton.java",
    "mod/src/main/java/com/understory/worldgen/ReefSurfaceRuleSource.java",
    "mod/src/main/java/com/understory/verify/Vs13ReefConnectionVerification.java",
    "work/audits/water_crossing_575_2026-12-21.md"
  ],
  "links": [],
  "prs": [577]
}
---

# 月の森への水上横断ルートの溺死解消

## 現在有効な前提

- 接続はbanked_bridge_flow——設計上は濡れずに渡れる土手。溺死は生成バグでなく幅員・嵩上げ・表面材の強度不足だった。
- 変更3点：core幅3.4→4.5/edge幅8.8→10.0、deck最小高64.2→64.8・ノイズ0.16→0.12、banked_deck表面材（砂利/粗い土——y>=63でinfluence>0.35の帯）。
- moon_forest→unread_harborのbanked接続にも同じ変更が掛かる（同型の問題クラス）。
- swim_shallows（林→小島）は「泳ぐ浅瀬」が設計意図なので不変更。
- VS-13へ幅±2（5ブロック幅）と海域中央の最上面y>=64の構造固定を追加。

## 残リスク

- worldgen変更——既存worldの生成済みchunkは変わらず、新旧境界で段差が出る（検証world固有で実プレイ影響なし）。
- 幅員拡大が島影シルエット等他systemへ影響する可能性——全件回帰で確認。

## 次の行動

- 全件回帰・再起動回帰・gate後にPR→マージ→closeout。
- 実機で自然歩行の横断が溺死なしで通れることと道筋の視認性を確認する。
