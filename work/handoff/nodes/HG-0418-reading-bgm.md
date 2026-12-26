---
{
  "id": "HG-0418",
  "title": "MUS-05 reading form metadata・reading context検出・reading BGM",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-26",
  "summary": "reading_form codec・6形式loop・server統一検出・client-local overlay——読書の時間に形式別の音色を持たせる",
  "priority": 2,
  "issues": [642],
  "prs": [],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "work/audits/mus05_reading_bgm_642_2026-12-26.md",
    "mod/src/main/java/com/understory/music/ReadingMusicService.java",
    "mod/src/main/java/com/understory/client/ReadingMusicOverlay.java"
  ],
  "depends_on": ["HG-0417"],
  "canonical_refs": ["docs/19_audio_direction.md"]
}
---

# MUS-05 reading BGM

## 現在有効な前提

- 読み上げBGMはclient-local overlay——形式解決だけがserver。`ReadingMusicContextPayload`はstart/stop protocolではなく開封metadataのhintで、clientは20tickだけ保持する
- `OpenBookPayload`へformを載せない——掲示板・名付け台・guidebook fallbackを無差別に音楽化しない
- mixing：探索episodeへ乗るとき探索側0.35倍、boss combat/outro中はoverlay側0.45倍。blackout・無音区画・次元移動では停止
- prologueのloreは章formへ倒せないためreading_form明示値がlint必須

## 残リスク

- 聞こえ方・mixing比率・クリップ計測は実client PoC（docs/80 §14——ユーザー依頼形式）

## 次の行動

- 完了——MUS-06（#643：silence zone実区画・blackout復帰・複数player/heartbeat・client echo）へ引き継ぐ
