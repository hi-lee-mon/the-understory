---
{
  "id": "HG-0326",
  "title": "章横断音楽stem基盤の設計とx-high引き継ぎ",
  "type": "decision",
  "status": "completed",
  "canonicality": "operational",
  "truth": "docs",
  "updated": "2026-12-26",
  "summary": "Issue #399の設計をx-highで完成。docs/80が実装正本、MUS-01〜06へ分割しMUS-01をIssue #636として起票。server意味状態/client再生ミキシング分離を確定",
  "priority": 1,
  "issues": [
    399,
    636
  ],
  "prs": [],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "docs/30_adr/0012_music_state_authority.md",
    "docs/19_audio_direction.md",
    "work/todo/xhigh_music_infrastructure_399.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0325"
    },
    {
      "rel": "references",
      "target": "HG-0209"
    }
  ]
}
---

# 章横断音楽stem基盤の設計とx-high引き継ぎ

## 現在有効な前提

- 設計は完了。正本は `docs/80_music_infrastructure_design.md` で、scene×suppressionのserver意味状態とclient MusicDirectorの権威分離（ADR-0012）に従う。
- boss曲は開戦intro、phase不変、機械的intermission退避、復帰loop、完了outro。接近だけでは鳴らし、途中参加と再起動ではintroを返さない。
- 機械的intermissionはwitness境界内だけが観測し、外へ出たparticipantは探索の間欠へ戻す。死亡/離脱では `cue_bridge` を鳴らさない。
- 読み上げBGMは `ReadingMusicContextPayload` のcontext hint方式で、serverが形式解決しclientがbook screen開示中だけoverlayする。`OpenBookPayload` は拡張しない。
- episode serialはplayer session内で厳密に単調増加し、boss epochでも再利用しない。有限episodeは中断後に再送しない。heartbeat復帰はboss loopのみ実効を持つ。
- 実装はMUS-01〜06分割。MUS-01は Issue #636（catalog・direction sync・MusicDirector・探索/boss01 loop-only・Chapter2空track移行・blackout最小統合）。

## 残リスク

- stem素材の作曲品質はIssue #26側の課題で、MUS-02/03は構造の証明が先。R-61は構造だけでは解消しない。
- ducking実数値・reading BGM密度・同時再生headroomは実client PoC待ち。実client自動起動は禁止で、ユーザー手動で行う。
- 05響界の完全連携はChapter 5実装Issueへ残し、MUS-06ではinterfaceと代表検証まで。

## 次の行動

- 設計作業は完了済み。MUS-01実装へ進むときは Issue #636 とdocs/80最新版を読み、`XHIGH_DESIGN_STATUS: COMPLETE` を確認してから着手する。
- MUS-02以降の起票素材は docs/80 §15.2 にある。実装の進行に合わせて必要になった時点で起票する。

## 要点

現行の単発 `ClientboundSoundEntityPacket` 方式ではstem接続・crossfade・blackout復帰ができないため、ADR-0012でserver/clientの権威分離を記録した。x-high反復で20件の未決論点をすべて決定し、docs/80 §18へ一覧化した。主要な修正は、機械的intermissionのwitness限定、読書context専用payload、serial厳密単調増加、有限episodeの自然終了/喪失の区別、次元進入の100tick繰り上げ。vanilla `SoundEngine` がtickable soundの音量を毎tick再評価することを実ソースで確認し、client側mixingの技術的根拠とした。review checklistへD277（単調serialへの意味同一性の再利用）を追加済み。

## 詳細

- 設計完了コメント: Issue #399 (2026-12-26)
- MUS-01実装Issue: #636（チケットレビュー3回・受入条件13件・検証計画込み）
- ADR-0012は編集せず、設計はその委任範囲内に収まるため新ADRは不要と判断
