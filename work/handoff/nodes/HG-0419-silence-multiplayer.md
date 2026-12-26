---
{
  "id": "HG-0419",
  "title": "MUS-06 無音区画・blackout復帰・multiplayer/performance総合",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-26",
  "summary": "silence zone実区画接続・blackout restart再構成・複数player個別状態・heartbeat負荷・client echo統合検証",
  "priority": 2,
  "issues": [643],
  "prs": [],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "work/audits/mus06_silence_multiplayer_643_2026-12-26.md",
    "mod/src/main/java/com/understory/music/SilenceZoneRegistry.java",
    "mod/src/main/java/com/understory/verify/Vs62MusicSilenceMultiplayerVerification.java"
  ],
  "depends_on": ["HG-0418"],
  "canonical_refs": ["docs/19_audio_direction.md"]
}
---

# MUS-06 無音区画・multiplayer総合

## 現在有効な前提

- silence zoneの登録簿はserver runtime——saveせず区画の再登録は各章の責務。Chapter 5が本番区画を登録するまで空で、空では抑制しない
- blackout抑制はruntime cacheを持たず永続入力（ChapterProgressDataの窓×PlayerChapterStatesのrecordWritten）だけから毎tick導出される——restart再構成は構造的に保証されるが代表検証で固定する
- measurement contractは広げない——server意味状態のmeasurement行化は別event検討をChapter 5実装Issueへ残す

## 残リスク

- 実client performance測定はユーザー手動（docs/80 §14）
- Chapter 5本番区画接続はChapter 5実装Issue

## 次の行動

- 完了——音楽基盤MUS-01〜06はすべて完結。Chapter 5実装時に本番silence区画の接続とmeasurement別event検討を引き継ぐ
