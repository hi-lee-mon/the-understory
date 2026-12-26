# MUS-06監査——無音区画・blackout復帰・multiplayer/performance総合（Issue #643）

## 対象と受入の対応

1. **silence zone provider interfaceへ実区画を接続**——`SilenceZoneRegistry`（dimensionつき閉cuboidの登録簿）を新設し、TheUnderstory起動時に `registerSilenceZoneProvider` へ接続。Chapter 5（歌姫の汀）が本番区画を登録するまでregistryは空で、空では抑制しない。VS-62で代表区画を登録し、区画内でSILENCE_ZONE suppression・区画外で解除・探索episodeのhard interruptionと非復活を検証で固定
2. **blackout復帰の代表検証（server restart後のaudience再構成を含む）**——vs62をrestart regressionへ登録。first相でblackout窓を永続world dataへ書き、restart相で新JVMの空runtimeから抑制が再構成されることを検証。audience側のplayer attachmentはfake playerがplayerdataへ書かれないため書き戻しでシミュレートし、構造証拠（PlayerChapterStatesがNBT serializerつきattachment・isBlackoutAudienceがruntime cacheを持たない）を併せて固定
3. **複数playerの個別状態・heartbeat負荷**——2 player同時評価で suppression/探索episode/track提示が個別に成立しserialが単調を保つこと。250tickの状態不変でdirection送信がheartbeat分だけに抑えられること、評価コストがplayerあたりtick 500us未満であることを検証
4. **client echo統合検証**——sound engine受理後のlistener経路（実受理音だけを返す設計）とMusicDirector/ReadingMusicOverlayのsound manager経由再生を静的検証で固定。実client performance測定はユーザー手動（自動起動しない）
5. **Chapter 5連携はinterfaceと代表検証まで**——完全な05連携はChapter 5実装Issueへ残す

## measurement検討（Issue備考）

`se.server_fired` を汎用せず別event追加を検討——**行化しない判断**：docs/80 §14の既定どおり初回はpayload検証を優先しcontractを広げない。boss stemのsound IDはcatalogと突合できるためclient echoで実再生証拠は既に取れる。server意味状態のmeasurement行化が必要になった時点で別event追加をChapter 5実装Issue側で検討する。VS-62でdirection送信がmeasurement eventへ行化されないことを静的に固定

## 設計上の判断

- silence zoneの登録簿はserver runtimeでsaveしない——区画の再登録は各章の責務（Chapter 5実装時にその区画生成へ接続する）。server停止時にclear
- 優先順位はblackout > silence zoneの1つだけ（docs/80 §8.1）——既存実装が既にこの順で、VS-62で初めて検証固定
- 評価コストの閾値500us/player-tickは実測の数倍〜数十倍の余裕を持つ上限で、退行検出用。実測値はログへ記録

## 残リスク

- 実client performance測定（stem遷移・同時発音のクリップ計測）はユーザー手動（docs/80 §14——ユーザー依頼形式）
- Chapter 5本番区画の接続はChapter 5実装Issue
