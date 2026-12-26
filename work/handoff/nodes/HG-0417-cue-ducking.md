---
{
  "id": "HG-0417",
  "title": "MUS-04 wave/moon cueとducking基盤",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-26",
  "summary": "cue（拍子）5件の発火接続とducking config/rules/client engine——boss loopへ混ざらない重要音の増幅層",
  "priority": 2,
  "issues": [641],
  "prs": [649],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "work/audits/mus04_cue_ducking_641_2026-12-26.md",
    "mod/src/main/java/com/understory/client/DuckingController.java",
    "mod/src/main/java/com/understory/audio/DuckingRules.java",
    "mod/src/main/resources/assets/understory/audio/ducking_rules.json"
  ],
  "depends_on": ["HG-0416"],
  "canonical_refs": ["docs/19_audio_direction.md"]
}
---

# MUS-04 wave/moon cueとducking基盤

## 現在有効な前提

- cueはBLOCKS categoryの共有SE——MUSICへ混ぜない。`event.moon.cue_open/cue_pose`・`event.wave.cue_open/cue_bridge/cue_pose`の5件。`event.moon.cue_bridge`はChapter 1で使わない台帳語彙のため未登録
- cue_openは開戦遷移（PATROL/IDLE→ENGAGED）の1回のみ——INTERLUDE/機械的intermission復帰では鳴らないが、死亡巻き戻し後の再戦は新しい開幕として鳴り直す
- cue_poseの発火点はtelegraphが見え始める瞬間——郵袋はwave予約でなくspawnMailbag
- duckingはclient mixing調整——server発火音量を変えず、sound engine受理listenerで開始し音楽バスのみへ掛ける。rulesはclient resourceでwildcard禁止の列挙式

## 残リスク

- duckingの実音量変化とcueの聞こえ方は実client計測——ユーザー依頼形式
- `ui.page.bind`の読書中変動は実client PoC確認事項

## 次の行動

- MUS-05（#642）——reading BGM overlay。duckingの対象はreading overlayを含む音楽全体へ拡張される設計（docs/80 §13）
- 本nodeは完了——実client計測はユーザー依頼形式で別途
