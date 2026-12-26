---
{
  "id": "HG-0407",
  "title": "NomiServiceの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "ノミサービス1066行をfacade＋3責務クラス（lost-guidance/rescue/entity-lifecycle）へ分割——公開APIとgameplay不変",
  "priority": 3,
  "issues": [614],
  "prs": [615],
  "refs": [
    "work/audits/nomi_split_614_2026-12-21.md",
    "mod/src/main/java/com/understory/nomi/NomiService.java",
    "mod/src/main/java/com/understory/nomi/NomiLostGuidance.java",
    "mod/src/main/java/com/understory/nomi/NomiRescueService.java",
    "mod/src/main/java/com/understory/nomi/NomiEntityLifecycle.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# NomiServiceの責務分割

## 現在有効な前提

- ノミの外部APIは`NomiService`へ向けたまま——showStagnationCue/recoveryTarget/isMoonlitTravelArea等の呼び出し側は分割を意識しない
- 迷子検出と導線cueは1責務（NomiLostGuidance）——evaluateLostStateとcue系の結合が強く分離すると双方向参照になる
- イベントハンドラ（on*系）はエントリポイントとしてmainへ残す——責務クラスへの委譲は内部で行う
- ノミの導線/cue調整はx-high #557確定後に入る——この分割は挙動を変えていない

## 残リスク

- main607行のイベント取り込み層は薄いためこれ以上の分割効果は小さい
- RESCUE/HARBOR時計mapは永続化しない既存設計のまま（分割前と同一）

## 次の行動

- 迷子/cue/救出会話へ触れる変更は該当クラス側で行い、serviceへ戻さない
