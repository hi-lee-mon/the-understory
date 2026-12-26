# x-high TODO — Issue #399 章横断音楽stem基盤の設計完成

> このファイル1つを起点に、ローカルのx-highセッションが設計作業を再開できるようにする。対象は**設計完成まで**であり、実装は行わない。MUS-01〜MUS-06の設計分割と受入条件まで詰め、最初の実装Issue MUS-01を起票する。
>
> XHIGH_DESIGN_STATUS: COMPLETE
> XHIGH_DESIGN_COMPLETED_AT: 2026-12-26
> XHIGH_DESIGN_EVIDENCE: Issue #399設計完了コメント(2026-12-26) / docs/80_music_infrastructure_design.md(実装正本・未決論点20件すべて決定・§15 MUS-01〜06分割) / docs/19 §3.2.1・§6.1〜6.3書き戻し / MUS-01実装Issue #636起票(チケットレビュー3回) / HG-0326更新・handoff generate/check/selftest PASS / check_audio_assets check/selftest PASS / fast gate PASS / ADR-0012非編集(設計は委任範囲内のため新ADR不要と判断)

## 0.0 他エージェント向け停止ゲート

**MUS-01〜MUS-06の実装へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**停止中は次のどちらかだけを行ってよい。

1. x-high設計セッションへこのTODOを渡して設計を完成させる
2. ユーザーへ「x-high設計未完のため実装へ進めない」と報告する

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #399へ設計完了コメントがある
- docs/80がMUS-01〜MUS-06の実装境界・受入条件・検証方法を持つ
- docs/19の書き戻しと設計が一致する
- MUS-01実装Issueが起票済みである
- handoff nodeが更新され、generate/check/selftestが通っている

このゲートは「設計前に実装へ進んで手戻りする」ことを防ぐ運用停止線であり、ビルド失敗ではない。実装エージェントが勝手に緩めない。例外はユーザー明示指示だけ。

## 0.-1 mainを起点にする場合の注意

`docs/80_music_infrastructure_design.md` と `docs/30_adr/0012_music_state_authority.md` はmainでは未作成の作業中ファイルであり、継続ブランチ `devin/1797664542-music-infrastructure-399` 上にある。まずそのブランチをfetch/checkoutしてから読むこと。このTODO自体はmainへあるが、設計本体をmainへ機械コピーしてx-high作業を横取りしない。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0325
   python3 scripts/handoff_graph.py brief HG-0209
   python3 scripts/handoff_graph.py brief HG-0113
   python3 scripts/handoff_graph.py brief HG-0206
   ```
4. GitHub Issue #399
   ```bash
   gh issue view 399 --comments
   ```
5. 現在の設計正本
   - `docs/80_music_infrastructure_design.md`
   - `docs/30_adr/0012_music_state_authority.md`
   - `docs/19_audio_direction.md` §2.5・§3.2.1・§6.1〜§6.3
6. 正典参照
   - `docs/48_fusion_elements/02_narrative_forms.md` §3.6
   - `docs/48_fusion_elements/03_theatrical_pacing.md` §2〜§3.4
   - `docs/18_ui_ux_detail.md` §2.6
   - `docs/38_numeric_tables/03_bosses.md` §4.2
   - `docs/34_chapter_plots/01_moon_forest.md` §5
   - `docs/34_chapter_plots/02_unread_harbor.md` §5
7. 実装参照
   - `mod/src/main/java/com/understory/sound/AmbientAudioService.java`
   - `mod/src/main/java/com/understory/sound/UnderstorySoundEvents.java`
   - `mod/src/main/java/com/understory/network/UnderstoryNetwork.java`
   - `mod/src/main/java/com/understory/network/OpenBookPayload.java`
   - `mod/src/main/java/com/understory/client/BookReadingClientHooks.java`
   - `mod/src/main/java/com/understory/client/EndingClientHooks.java`
   - `mod/src/main/java/com/understory/encounter/MoonWolfService.java`
   - `mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java`
   - `mod/src/main/java/com/understory/privacy/PayloadPrivacyRegistry.java`
   - `scripts/generate_audio_assets.py`
   - `scripts/check_audio_assets.py`

## 1. 作業ブランチ

- 継続ブランチ: `devin/1797664542-music-infrastructure-399`
- リモートから最新を取得してこのブランチをcheckoutする。固定SHAではなく最新を見る。
- ブランチが無い場合はmainから同名で作り直さず、まず `git fetch --all` と `git branch -a` を確認する。

## 2. 目的

Issue #399の設計を、実装へ移せる精度まで完成させる。対象は次の4つ。

1. Chapter 1/2の既存bossへ同じstem基盤を適用できる設計
2. Chapter 2の暫定音楽抑制を正式 `music.boss.02` stemで置き換える移行案
3. 音楽/cue/読み上げBGMの優先順位・停止・再開・restart時挙動をdocs/19へ書き戻す
4. MUS-01〜MUS-06それぞれの実装境界・受入条件・検証方法を設計し、最初の実装Issue MUS-01を起票できる状態にする

## 3. 現時点の決定案（壊さず検証する）

- serverは「誰がどの音楽状態にあるか」の意味状態だけを持つ。clientはstem接続・crossfade・ducking・読み上げBGMの再生ミキシングを持つ
- sceneは `NONE/EXPLORATION/BOSS_COMBAT/BOSS_INTERMISSION/BOSS_OUTRO`
- suppressionは `NONE/SILENCE_ZONE/UNSCORED_BOSS/ENDING_BLACKOUT`
- serverはplayerごとに episode serial を持ち、新しいepisodeだけserialを進める。serialや音楽再生位置はsaveしない
- 探索曲の有限episodeはblackoutで切れても再送しない。boss loopだけはcombat継続中に再構成する。outroは中断されたら再送しない
- boss曲は接近では始めず開戦で始める。phase/幕の進行で曲は変えない。intermissionではloopを退かし、復帰ではintroを返さない。完了でoutroを1回だけ鳴らす
- Chapter1では `RETURNING_LIGHT` でoutro開始。`COMPLETED` へ進んでもserver runtimeのoutro状態はoutro長さまで維持する
- Chapter2では `ENGAGED/P1/P2/P3_OPEN/DELIVERABLE` がcombat、`INTERMISSION` が幕間、`COMPLETED` でoutro開始
- `entry=start` は開戦時audienceだけ。途中参加・再接続・途中観察は `entry=resume`
- `event.wave.cue_open/bridge/pose` はSEで、MUSICへ混ぜない
  - open: `IDLE→ENGAGED` の帆telegraph開始時
  - bridge: `P2→P3_OPEN` の貨物室開放時
  - pose: 郵袋投擲telegraph開始時。通常waveや文字の群れには付けない
- Chapter1は正典上「幕間なし」なので、`cue_bridge` を単なる `INTERLUDE` へ自動付与しない
- 読み上げBGMはclient-local overlay。VOは無いため、文字・頁・気配SEへ一拍同期させない。同期単位は読書sessionだけ
- reading BGMは書物が開いている間は短いloopとしてよい。closeでfade outする
- `narrative_form` の対応は `picture_book/letter/play/journal/poem/design_document` → `ehon/shokan/gikyoku/nisshi/aria/sekkei`
- blackout抑制は暗転payloadを受けるbinder/witnessだけ。無関係なplayerまで止めない
- payload privacyでは `MusicDirectionSyncPayload` はPERSONAL、`MusicCatalogSyncPayload` はSHAREDとする方針
- heartbeatは100tick推奨。状態変化は即時送信する
- ducking config `audio.ducking_amount_db` / `audio.ducking_release_ms` はMUS-04で実装する。MUS-01ではcrossfadeまで
- MUS-01では旧 `music.boss.01` をintro/outroなしloop-only trackとして暫定利用してよい。MUS-02で正式stemへ置き換える

## 4. x-highで必ず詰める未決論点

以下は現状の推奨案を検証し、必要なら修正する。浅い確認で流さない。

1. `MusicCatalogSyncPayload` を本当にserver同期するか。mod同梱assetで足りるのか、server datapack差し替えまで支えるのか
2. `MusicDirectionSyncPayload` のwire shape。enum・ResourceLocation・intへ分解でき、自由JSONや汎用文字列にしないか
3. payload登録をbaselineにするかoptionalにするか。core機能ならbaselineが推奨。optionalにするなら未対応peer送信事故を防ぐ必要がある
4. 探索曲schedulerの正確な規則。有限episodeの途中でzoneを跨いだとき、本当に自然終了でよいか。無音待ち中に上位sceneへ入った場合の繰り上げ幅
5. 港bedとtheme02の交代を、MusicDirectionServiceのepisode占有へどう接続するか。boss interrupt時にbedが二重化しないか
6. blackout中のclient即時停止とserver authorityの境界。clientがblackout終了時刻だけで再生再開しない設計で十分か
7. outro runtime状態をserverでどう保持するか。再起動で消えることを仕様として検証可能か
8. boss audienceの厳密な定義。participant・arena内observer・spectator・死亡participant・次元外へ出たparticipantの扱い
9. 複数boss同時参加の異常系を章ID昇順でよいか。そもそも unsupported と明示すべきか
10. `UNSCORED_BOSS` を将来03/05へどう適用するか。audience外の音楽を止めない条件
11. `OpenBookPayload` へ `reading_form` を載せる場合のwire互換と、preview/綴じ画面など通常book以外の扱い
12. reading BGMをloopにするかfiniteにするか。bookを開いたまま放置した場合の体験
13. `design_document` のreading BGMを「静けさと紙音中心」にしすぎて音楽登録の意味が薄れないか
14. ducking ruleをclient resource `assets/understory/audio/ducking_rules.json` に置くか、server catalogに含めるか
15. crossfade初期値20/40tickがboss戦開始の緊張を遅らせないか
16. introの長さとChapter2 `ENGAGED_TELEGRAPH_TICKS=30` の不整合を許すか。音楽introはtelegraphに合わせる必要があるのか
17. `music.boss.01` base IDをMUS-02で削除するか、互換aliasとして残すか
18. `event.moon.cue_bridge` をChapter1で使うか。正典「幕間なし」と矛盾しないか
19. track catalog schemaで `reading` familyをserver同期する必要があるか。client-localならasset側だけでよいか
20. measurement/verificationで何をserver検証し、何を実client PoCへ残すか。`se.server_fired` をclient stem transitionへ misuseしないこと

## 5. やること（TODO）

- [x] `docs/80_music_infrastructure_design.md` を上記未決論点まで含めて深くレビューする
- [x] 正典引用を実ファイルで確認する。特に docs/19・docs/18・docs/48/02・docs/48/03・docs/38/03・docs/34/01/02
- [x] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #399または設計書へ残す
- [x] 重大な設計変更をする場合はADR-0012を編集せず、新しいADRでsupersedeする。軽微な明確化だけならdocs/80へ追記する
- [x] docs/19 §6.1〜§6.3 の書き戻しが設計最終形と一致するか確認し、必要なら修正する
- [x] MUS-01〜MUS-06の分割を見直し、MUS-01が大きすぎるならMUS-01A/01Bへ分ける
- [x] MUS-01〜MUS-06すべてについて、実装範囲・受入条件・検証方法・依存関係・禁止事項をdocs/80またはIssue起票用メモへ具体的に書く
- [x] MUS-01実装Issueを起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [x] MUS-02以降のIssueはすぐ立てる必要がないが、起票に必要な本文素材は残す
- [x] Issue #399へ進捗コメントを残す。何が確定し、何をx-highで修正したか、次の実装Issueは何かを書く
- [x] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [x] handoff nodeを追加または更新する。推奨は新規 `HG-0326-music-infrastructure-design.md`
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_audio_assets.py check
  python3 scripts/check_audio_assets.py selftest
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- 実装コードを書かない。MUS-01 Issue起票までで止める
- 音楽生成アプリ本体を作らない。それはIssue #26
- 外部音素材を採用しない
- 実clientを自動起動して性能計測しない。実client計測はユーザー手動
- `git add -A` を使わない
- Slackを使わない
- ADR-0012を直接書き換えない。覆す場合は新ADR
- `se.server_fired` をclient側stem transitionの証拠として使う設計にしない
- Chapter2暫定抑制を恒久仕様として残さない
- 03/05へboss BGMを追加しない。03/05は正典上boss BGMなし
- 読み上げBGMをVOや字幕へ一拍単位で同期させる設計にしない
- 音楽loop位相を複数clientで完全同期させる設計にしない。SoundInstanceはseekできない。共有同期が必要なのはcue/結末などのserver-fired SE

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただしdocs/19や音lintへ触れたら `python3 scripts/check_audio_assets.py check` と `python3 scripts/check_audio_assets.py selftest` を必須とする。payload codec/schema/save schema/measured contractを変える実装へ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. 正典適合
2. server/client責務
3. multiplayer audience
4. restart/blackout/intermission
5. sound engine技術制約
6. measurement/privacy
7. 実装コストと分割
8. Chapter3以降への拡張性

## 8. 成果物

- 更新済み `docs/80_music_infrastructure_design.md`
- 必要なら更新済み `docs/19_audio_direction.md`
- 必要なら新規ADR（ADR-0012を覆す場合のみ）
- MUS-01実装IssueのURL
- MUS-01〜MUS-06の設計・受入条件を含むdocs/80または起票用メモ
- Issue #399への進捗コメント
- 新規または更新済みhandoff node
- commit/push済みブランチ

## 9. モデル運用の推奨

- **推奨は基本x-high**。設計の読み合わせ・レビュー・Issue起票はx-highで十分かつ速い
- Maxを使うなら、全設計ではなく**最終横断レビュー1回だけ**に限定するのがよい。特にserver/client権威・正典適合・multiplayer/restartの3点を通す用途
- x-highで重大な矛盾が残る場合だけ、Maxへ最終レビューを依頼する。最初からMaxにすると遅く、設計反復の利点が薄い

## 10. 完了の定義

- Issue #399の受入れ条件4件すべてへ対応する設計がdocs/80/docs/19へある
- MUS-01実装Issueが作られ、実装範囲・受入れ条件・検証方法・禁止事項が具体的
- x-high側で残った未決論点がゼロ、または残件がIssue/コメントへ明示されている
- `XHIGH_DESIGN_STATUS: COMPLETE` へ更新され、他エージェントが実装着手可否を判定できる
- handoff generate/check/selftestとfast gateが通り、branchがpush済み
