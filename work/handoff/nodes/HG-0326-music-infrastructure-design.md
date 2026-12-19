---
{
  "id": "HG-0326",
  "title": "章横断音楽stem基盤の設計とx-high引き継ぎ",
  "type": "decision",
  "status": "active",
  "canonicality": "operational",
  "truth": "docs",
  "updated": "2026-12-19",
  "summary": "Issue #399の設計草案・docs/19書き戻し・ADR-0012・x-high向けTODOを作成。server意味状態/client再生ミキシング分離を採用し、設計完成はx-highへ引き継ぐ",
  "priority": 1,
  "issues": [
    399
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

- serverは誰がどの音楽状態にあるかを持ち、clientはstem遷移・crossfade・ducking・読み上げBGMの再生ミキシングを持つ設計案。
- boss曲は開戦intro、phase不変、intermission退避、復帰loop、完了outro。接近だけでは鳴らし、途中参加と再起動ではintroを返さない。
- `event.wave.cue_*` はSEのままで、開戦・P2→P3幕転換・郵袋見得へ限定する。死亡/離脱intermissionではbridgeを鳴らさない。
- 読み上げBGMはclient-local overlayで、VOや字幕へ一拍同期させない。同期単位は読書sessionだけ。
- x-highへ渡す自己完結TODOは `work/todo/xhigh_music_infrastructure_399.md`。設計反復はx-high、最終横断レビューだけ必要ならMaxが推奨。

## 残リスク

- docs/80は実装可能な草案まで進んだが、payload shape・探索scheduler・audience境界など20件の未決論点がx-high確認待ち。
- stem素材の作曲品質はIssue #26側の課題で、構造実装だけではR-61を解消しない。
- 子セッションquota不足のため深い設計レビューは現状self-review中心。x-high側で独立レビュー相当を行う必要がある。

## 次の行動

- ローカルx-highがTODOファイルを起点にdocs/80・docs/19・実装分割を再レビューし、MUS-01実装Issueを起票する。
- mainセッションはx-highの設計完了後、MUS-01実装へ進む。実装前にdocs/80の最新版を読み直す。

## 要点

現行の単発 `ClientboundSoundEntityPacket` 方式ではstem接続・crossfade・blackout復帰ができないため、ADR-0012でserver/clientの権威分離を記録した。docs/19 §6.1〜§6.3には正典側の運用規則を書き戻し済み。詳細な実装境界はdocs/80が正本で、x-highでの再レビュー対象はTODOへ列挙済み。
