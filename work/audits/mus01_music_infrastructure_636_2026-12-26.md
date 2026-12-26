# Issue #636 監査——MUS-01 音楽状態同期基盤

## 対象

docs/80（x-high #399設計正本）に基づく音楽基盤の実装。serverは意味状態だけを評価してdirectionを送り、clientは再生ミキシングを担う（ADR-0012）。旧`AmbientAudioService`の音楽直送経路（ClientboundSoundEntityPacket）を廃止する。

## 構造

| 要素 | 場所 | 責務 |
|---|---|---|
| MusicTrackCatalog | music/ | track JSON loader・スキーマlint・revisionカウンタ |
| MusicCatalogSyncPayload | network/ | catalog metadataのSHARED sync（revision・entries・segments） |
| MusicDirectionSyncPayload | network/ | player個別のscene/suppression/track/serial/entry/elapsed（PERSONAL） |
| MusicDirectionService | music/ | server意味状態——boss毎tick・探索20tick評価、変化即時・heartbeat 100tick送信 |
| MusicCatalogSyncService | music/ | OnDatapackSync（login/reload）でcatalogを送る |
| MusicDirector | client/ | directionからtickable sound instanceを組み立てる。crossfade規則表・intro接続・冪等適用 |
| DirectedMusicSoundInstance | client/ | fade envelopeつき非定位MUSICのtickable instance |

## 設計判断の記録

- **serial配線の最初の誤り**：初版は評価ごとにserialを引いていてheartbeat冪等が成立しなかった。serialは「combat入場遷移」と「探索episode開始」でのみ引く形へ書き直した
- **intermission復帰のserial**：初版は`sentScene != BOSS_COMBAT`で新serialを引いていたため、intermission復帰でepisodeが切れた。BOSS_INTERMISSIONを同じengagementの一部として扱うよう修正し、VS-61で再現確認した
- **epochの初回観測**：restart直後に進行中のcombatを観測してもentry=STARTへ誤って戻らないよう、サービス起動後の最初の観測はpast-completeとして扱う（docs/80 §8.3）。検証では`clearVerificationState`が初期化済みepochを置くためrising edgeを本物の開戦として検証できる
- **探索開始の20tick境界**：`server.getTickCount() % 20`だと検証で非決定的になるため、評価時刻`now`のmoduloへ揃えた（本番では同じ値）
- **上位領域繰り上げ**：初版は入れ子条件が不整合だった。`upperEntry && episode開始経験あり && candidate-now > 100`の一条件へ整理
- **SelectMusicEvent**：旧PlaySoundEventキャンセルは再生済み扱いでバニラMusicManagerの内部状態を進めてしまう。NeoForge 21.1.268のSelectMusicEventで選択段階から抑える形へ置き換え（javapで存在確認済み）

## client実装

- `DirectedMusicSoundInstance`はSimpleSoundInstance＋TickableSoundInstanceで、fade in/out envelopeをtickで進める。engineが毎tick volumeを再評価する
- crossfade規則表（docs/80 §9.3）：探索→boss fade20/intro attack2、combat→intermission/exploration loop fade30、intermission→combat resume fade10、blackout/silence即時、unscored fade10
- intro→loop接続はclient内でtickカウント（intro終了検出でloopへ入る）
- heartbeat冪等：`(scene, track, serial, suppression)`が同じ再送では有限episodeを鳴り直さない。初見elapsed>10の有限曲は再生せずfinished扱い（seek不能のため）
- blackout/silenceで中断された有限episodeはfinishedへ倒し、解除後の再送でも鳴らさない

## 検証

- VS-61新規（pass=50 fail=0——Devin Review指摘4件の修正で回帰検査3件追加）：catalog sync・revision増分・privacy行・cadence・heartbeat冪等・serial単調・探索scheduler（初回遅延/境界跨ぎ/無音窓/上位繰り上げ/初回login非適用）・Ch1 boss flow（START→RESUME/intermission持ち越し/witness境界/serial非再利用）・blackout audience（binder/outsider・有限episode非復帰・boss loop復帰）・se.server_fired非汚染
- VS-34移植（pass=60 fail=0）：amb00 episode選択をdirection payload検証へ。hooks静検査をSelectMusicEventへ
- VS-60移植（pass=52 fail=0）：theme02選択・港bed交代（episode占有クエリ駆動）・村優先・boss優先・Ch2空track移行形・P2→P3_OPEN状態不変・COMPLETED探索復帰
- 音lint（check_audio_assets.py）：music_tracks/*.jsonのスキーマ・family規則・sound参照・必須5本をfast gateで固定。selftest PASS
- 全件通常回帰（最終revision）：51件 ALL PASS total-pass=2446 fail=0
- 全件再起動回帰（最終revision）：11件 ALL PASS first=385 restart=345＋f11=7 fail=0（baseline一致）
- fast/standard gate PASS・音lint（実尺±2tick・category/stream/字幕なし/stereo含む）PASS

## Devin Review修正の記録（最終ラウンド）

- **バニラ音楽の抑制**：`event.setMusic(null)`必須（cancelだけでは最新setが使われる——NeoForge 21.1.268仕様をsources jarで確認）
- **fade-inの無音開始**：volume 0のSoundInstanceはengineが再生しない——最初の1stepから始める
- **boss loopの残留**：無音待ちでloopは自然終了しないため明示fade out
- **intermission中合流者**：serial未採番playerへのcombat復帰で-1を送らない——そのplayerにとっての初回episodeとして採番
- lint堅牢化3件：truncated OGGの誤判定・複数候補の検査漏れ・stream文字列"false"のtruthy誤通過

## 残リスク

- clientの実際の発音（fadeの聞こえ方・intro接続）はserver検証の外——実client手動確認はユーザー依頼形式で行う（自動起動しない）
- boss01はINTROを持たないためintro接続経路はMUS-02のstem素材投入まで未使用——回路は実装済み
- silence zoneはprovider interfaceの形のみ（MUS-06で実区画接続）
- 単一playerの検証が中心——複数audienceの同時評価はserver tick本体経路で動くがVSでは個別評価で検証した
