# LICENSES-AUDIO.md — 音素材権利台帳

> **本書の役割**：音素材（SE・楽曲・環境床）の権利情報を素材単位で記録する唯一の台帳（docs/19 §7.2）。発注・収録・加工履歴を管理し、権利クリーンでない素材が実装・公開物へ侵入することを防ぐ。
> **作成根拠**：42-U3-Q4 承認（2026-10-05・Issue #7）——作成時期を「公開工程直前」から **Phase 1 着手まで**へ前倒し確定。docs/19 §9 追記どおり。
> **作成日**：2026-11-30（Phase 0→1 境界棚卸し RV-2026-11-30-01 に伴う先行作成——R-23① の発火条件の事前除去）。

## 1. 権利方針（docs/19 §7.2 から引用——変更は docs/19 側で行い本書へ反映する）

- **自作本線**：独自楽曲・SE は自作を本線とする
- **CC0 限定**：外部素材は CC0 のみ採用可
- **CC-BY 原則不採用**：帰属表記が要る素材は原則不採用（例外的に採る場合のみ帰属表記を整備）
- **生成 AI 受入条件**：生成 AI 素材は「権利クリーン確認＋修正・加工の自由があること」を条件に限定受入
- **Content ID 非登録**（docs/19 §7.3）：自作楽曲は Content ID に登録しない（配信者の動画が著作権ヒットしない設計）

## 2. 台帳の運用

- 素材の組込み（実装・公開物への使用）時点で、当該行の権利状態が「確定」であること。未確定のままの組込みは R-35②/R-23③ の発火として検出される（docs/42 §2）。
- 外部素材・生成 AI 素材は採用前に本書へ行を追加し、権利確認の記録（確認日・確認根拠）を残す。
- jarJar 同梱を伴う素材の個別同梱可否は Issue #13 の 57-H-28（依存 MOD 同梱検証）に併設して確認する（42-U3-Q4）。
- 素材の差し替えは docs/40 §7 台帳形式で「切った理由・再候補条件・受け渡し先」を記録する（R-23 発生時対処）。

## 3. 台帳本体

| # | 素材（仮称——正典名は docs/19 §3.6 字幕名台帳の確定に従う） | 区分 | 種別 | 権利状態 | 発注・収録・加工履歴 | ライセンス/出典 | 備考 |
|---|---|---|---|---|---|---|---|
| 1 | 書物器：頁めくり | P0（書物器） | 自作SE | 確定 | `ui/page_turn.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 2 | 書物器：開閉 | P0（書物器） | 自作SE | 確定 | `ui/page_open.ogg`・`ui/page_close.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 3 | 書物器：綴じ | P0（書物器） | 自作SE | 確定 | `ui/page_bind.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 4 | 拾得通知 | P0 | 自作SE | 確定 | `ui/notify_pickup.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 5 | ゴミ箱着弾 | P0 | 自作SE | 確定 | `world/bin_arrive.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 6 | 環境床：序章 | P0（環境床） | 自作環境床 | 確定 | `ambient/wave_raspy_bed.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 7 | 環境床：01章 | P0（環境床） | 自作環境床 | 確定 | `ambient/forest_moon_bed.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 8 | 環境床：03章 | P0（環境床） | 自作環境床 | 確定 | `ambient/beat_bed.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 9 | 環境床：04章 | P0（環境床） | 自作環境床 | 確定 | `ambient/forge_bed.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 10 | 幕切れ | P0 | 自作SE | 確定 | `event/curtain_fall.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 11 | 鐘：径 | P0（鐘） | 自作SE | 確定 | `world/bell_kyoukai.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 12 | 鐘：大鐘 | P0（鐘） | 自作SE | 確定 | `event/bell_great.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 13 | 鐘：結末 | P0（鐘） | 自作SE | 確定 | `event/bell_final.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 14 | 打鍵 | P0 | 自作SE | 確定 | `event/forge_final.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 15 | 転移音 | P0 | 自作SE | 確定 | `event/transit_close.ogg`・`event/transit_break.ogg`・`event/transit_land.ogg`・`event/transit_open.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 16 | 歌姫攻撃 | P0 | 自作SE | 確定 | `mob/songstress_attack.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 17 | 音消える | P0 | 自作SE | 確定 | `event/silence_dome.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 18 | ゴミ箱投入・蓋 | S2-05実装追加 | 自作SE | 確定 | `world/bin_insert.ogg`・`world/bin_lid.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 19 | 招待状到着 | S2-05実装追加 | 自作SE | 確定 | `world/invite_pop.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 20 | 素材拾い直し | S2-05実装追加 | 自作SE | 確定 | `world/reforge_pickup.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 21 | 異物ノイズ・残響 | S2-05実装追加 | 自作SE | 確定 | `world/foreign_noise.ogg`・`world/foreign_echo.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 22 | 月齢移行 | S2-05実装追加 | 自作SE | 確定 | `world/moon_phase.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 23 | 没腐の根開閉 | S2-05実装追加 | 自作SE | 確定 | `world/moonroot_open.ogg`・`world/moonroot_close.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 24 | 遺留物歪み | S2-05実装追加 | 自作SE | 確定 | `world/remnant_warp.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 25 | 救出帰還 | S2-05実装追加 | 自作SE | 確定 | `event/rescue_return.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 26 | ノミ語り | S2-05実装追加 | 自作SE | 確定 | `mob/nomi_talk.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 27 | 獣唸り | S2-05実装追加 | 自作SE | 確定 | `mob/beast_growl.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 28 | 狼咆哮 | S2-05実装追加 | 自作SE | 確定 | `mob/wolf_howl.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 29 | 次元基盤楽曲 MU-AMB-00 | S2-05実装追加 | 自作楽曲 | 確定 | `music/amb_00.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 30 | 01章主題 MU-TH-01 | S2-05実装追加 | 自作楽曲 | 確定 | `music/theme_01.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 31 | 村主題 MU-TH-VIL | S2-05実装追加 | 自作楽曲 | 確定 | `music/village.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 32 | 月欠狼戦楽曲（loop stem） | S2-05実装追加・MUS-02でstem化 | 自作楽曲 | 確定 | `music/boss_01.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 33 | かすれたレコード「みのりのうた」 | S2-05実装追加 | 自作楽曲 | 確定 | `music_disc/harvest_song.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 34 | 命名の筆致 | S2-05実装追加 | 自作SE | 確定 | `ui/naming_write.ogg` / 2026-12-12 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 35 | 手紙：剥がれる | C2-05実装 / C2-09 mono化 | 自作SE | 確定 | `event/letter_peel.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 36 | 文字：舞う | C2-05実装 / C2-09 mono化 | 自作SE | 確定 | `mob/letters_swarm.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 37 | 帆：張る | C2-05実装 / C2-09 mono化 | 自作SE | 確定 | `mob/ship_sail.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 38 | 紙：舞う | C2-05実装 / C2-09 mono化 | 自作SE | 確定 | `mob/letter_storm.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 39 | 郵袋：飛ぶ | C2-05実装 / C2-09 mono化 | 自作SE | 確定 | `mob/mailbag_throw.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 40 | 手紙：届く | C2-05実装 / C2-09 mono化 | 自作SE | 確定 | `event/letter_final.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 41 | 環境床：02章港 | C2-09追加 | 自作環境床 | 確定 | `ambient/wave_harbor_bed.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 42 | 汽笛：遠くで鳴る | C2-09追加 | 自作SE | 確定 | `world/whistle_far.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 43 | 手紙：擦れる | C2-09追加 | 自作SE | 確定 | `world/paper_drift.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 44 | 02章主題 MU-TH-02 | C2-09追加 | 自作楽曲 | 確定 | `music/theme_02.ogg` / 2026-12-19 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 45 | 月欠狼戦楽曲 intro stem | MUS-02追加 | 自作楽曲 | 確定 | `music/boss_01_intro.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 46 | 月欠狼戦楽曲 outro stem | MUS-02追加 | 自作楽曲 | 確定 | `music/boss_01_outro.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 47 | 座礁船boss楽曲（loop stem） | MUS-03追加 | 自作楽曲 | 確定 | `music/boss_02.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 48 | 座礁船boss楽曲 intro stem | MUS-03追加 | 自作楽曲 | 確定 | `music/boss_02_intro.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 49 | 座礁船boss楽曲 outro stem | MUS-03追加 | 自作楽曲 | 確定 | `music/boss_02_outro.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 50 | 拍子：開幕の一音（01月音色） | MUS-04追加 | 自作SE | 確定 | `event/moon_cue_open.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 51 | 拍子：見得（01月音色） | MUS-04追加 | 自作SE | 確定 | `event/moon_cue_pose.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 52 | 拍子：開幕の一音（02波/帆音色） | MUS-04追加 | 自作SE | 確定 | `event/wave_cue_open.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 53 | 拍子：幕間を繋ぐ（02波/帆音色） | MUS-04追加 | 自作SE | 確定 | `event/wave_cue_bridge.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 54 | 拍子：見得（02波/帆音色） | MUS-04追加 | 自作SE | 確定 | `event/wave_cue_pose.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 55 | 絵本の読書BGM（reading overlay） | MUS-05追加 | 自作楽曲 | 確定 | `music/reading_ehon.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 56 | 書簡の読書BGM（reading overlay） | MUS-05追加 | 自作楽曲 | 確定 | `music/reading_shokan.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 57 | 演目の読書BGM（reading overlay） | MUS-05追加 | 自作楽曲 | 確定 | `music/reading_gikyoku.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 58 | 日誌の読書BGM（reading overlay） | MUS-05追加 | 自作楽曲 | 確定 | `music/reading_nisshi.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 59 | 詩系の読書BGM（reading overlay） | MUS-05追加 | 自作楽曲 | 確定 | `music/reading_aria.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |
| 60 | 設計書の読書BGM（reading overlay） | MUS-05追加 | 自作楽曲 | 確定 | `music/reading_sekkei.ogg` / 2026-12-26 `scripts/generate_audio_assets.py` によるプロジェクト内手続き合成（決定的seed・外部素材なし） | プロジェクト内自作（作者＝本プロジェクト） | Content ID非登録方針 |

※1〜17は docs/19 §7.4 の P0 最小音セット（10区分17素材）。18以降は S2-05 で第1章の実際の主導線へ接続した自作素材。35〜40はC2-05で実装しC2-09で正典monoへ揃えた素材、41以降はC2-09で第2章の最低限音と主題曲へ接続した自作素材。P0 以外の残素材（全体 120〜180 素材——docs/19 §7.1）は制作着手時に順次行を追加する。

## 4. 権利状態の定義

| 状態 | 意味 |
|---|---|
| 未制作 | 素材が存在しない（制作前） |
| 確認中 | 素材は存在するが権利確認（出所・ライセンス・加工自由）が未完了 |
| 確定 | 権利クリーン確認済み——自作（作者＝制作者本人）または CC0 / 条件付き生成 AI 受入の要件を満たす |
| 不採用 | 権利上の理由で差し替え——理由と再候補条件を docs/40 §7 形式で備考に記録 |
