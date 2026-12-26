# ADR-0012: 楽曲状態の権威分離 — serverは意味状態、clientは再生ミキシング

- Status: Accepted（2026-12-19——ユーザーの「確認が必要なものは推奨案で進めて」「効かないで推奨で進めてしまって良いよ」による本セッションの推奨案採用委任）
- Date: 2026-12-19
- Deciders: 65banseki + Devin
- Related: docs/80_music_infrastructure_design.md・docs/19_audio_direction.md §6・ADR-0008（マルチプレイ）・Issue #399

## Context

Chapter 1/2のboss曲は正典上 intro/loop/outro のstem構造だが、現行実装はserverが単発の `ClientboundSoundEntityPacket` で楽曲を直接再生する方式である。この方式ではcrossfade、intermissionからのloop復帰、途中参加、blackout後の再構成、重要SEに応じたduckingを扱えない。一方で、誰がboss戦のaudienceか、無音区画やblackout中か、章進行がどうかはserverだけが権威を持つ状態である。

## Decision

楽曲について、**serverは「誰がどの意味状態にあるか」だけを持ち、clientはstem遷移・crossfade・ducking・読み上げBGMの個別重なりを持つ**。

- serverは探索・boss戦闘・幕間・outro・抑制の意味状態とepisode serialをplayerごとに評価し、変化時とheartbeatでclientへ送る
- clientは受け取った意味状態から `TickableSoundInstance` による再生を組み立て、fade/duckを行う
- 再生位置は保存しない。再起動後は永続化された章・boss・結末状態から意味状態のみ再構成する
- 読み上げBGMは個人の読書体験に従うclient-local overlayとし、serverの章状態へ混ぜない

詳細な遷移表・payload項目・実装分割は docs/80 を正本とする。

## Alternatives Considered

- **serverが各stemを直接 `playSound` する**：server権威として単純だが、client側の音量フェードやstem接続を制御できず、blackoutで止まった後の復帰や途中参加で二重再生・無音固定を起こしやすいため却下
- **clientがboss/章状態を独自推測する**：ネットワークを増やさないが、参加者・arena・intermission・blackoutの判定がserverとずれ、ADR-0008のserver権威前提に反するため却下
- **再生位置まで永続化する**：再起動後に完全な位置復帰はできるが、save schemaを重くする割に演出価値が小さいため却下。loopの意味状態復帰で十分と判断

## Consequences

- boss開始・幕間・復帰・完了を音楽の形で安定して表現できる
- client側の実装が増えるが、 Chapter 3以降の無BGM boss・歌姫・響界・読み上げBGMへ同じ境界を再利用できる
- server検証だけでは実際の音を証明できないため、payload状態検証とclient echo/実client確認を分けて運用する必要がある
- track catalogをserverからclientへ同期する通信が増える。payload privacy台帳で個別状態をPERSONAL、catalogをSHAREDとして扱う必要がある

## Open Questions

なし。ducking量・復帰窓の数値は既存の係留どおり実client PoC後に docs/19 §6.1・docs/63 §4.5 へ書き戻す。
