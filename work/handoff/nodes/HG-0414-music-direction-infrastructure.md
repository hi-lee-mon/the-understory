---
{
  "id": "HG-0414",
  "title": "MUS-01 音楽状態同期基盤",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-26",
  "summary": "docs/80の音楽基盤——server意味状態directionとclient MusicDirector再生ミキシング。旧AmbientAudioService音楽直送経路を廃止",
  "priority": 2,
  "issues": [636],
  "prs": [638],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "work/audits/mus01_music_infrastructure_636_2026-12-26.md",
    "mod/src/main/java/com/understory/music/MusicDirectionService.java",
    "mod/src/main/java/com/understory/client/MusicDirector.java",
    "mod/src/main/java/com/understory/verify/Vs61MusicDirectionVerification.java"
  ],
  "depends_on": [],
  "canonical_refs": ["docs/19_audio_direction.md"]
}
---

# MUS-01 音楽状態同期基盤

## 現在有効な前提

- serverは音を直接発火しない。意味状態（scene/suppression/track/serial/entry/elapsed）を`MusicDirectionSyncPayload`で送り、clientが再生ミキシングする（ADR-0012）
- serialはcombat入場遷移と探索episode開始でのみ引く。intermissionは同じengagementの一部でserialを持ち越す。BOSS以外へ出てからの再入場では新しいserialを引く
- episode serialはplayer session内で厳密単調——saveしない。server restartではruntime初期化され、boss epochは最初の観測をpast-completeとして扱う
- catalogはSHARED sync（login/reloadのOnDatapackSync）、directionはPERSONAL。OGG本体はpayloadへ載せない
- バニラ音楽はSelectMusicEventで選択段階から抑制する（国次元のみ）。PlaySoundEventキャンセルは使わない

## 残リスク

- client実発音はserver検証の外——実client手動確認はユーザー依頼形式
- boss01にINTRO segmentがないためintro接続回路はMUS-02まで未使用（実装済み）
- silence zoneはprovider interfaceの形のみ（MUS-06）
- MUS-02（boss stem）・MUS-03（Chapter2正式boss曲）・MUS-04（cue）・MUS-05（読み上げBGM）・MUS-06（silence zone/性能）は未起票——MUS-01マージ後に起票する

## 次の行動

- 音楽episodeの開始・中断・復帰はMusicDirectionService、client再生はMusicDirectorで変更する。AmbientAudioServiceへ音楽を戻さない（bedだけの責務）
- VS-61へ音楽状態の回帰検査を追加するときは`tickPlayerForVerification`＋`musicDirections()`系列検査の型に従う
