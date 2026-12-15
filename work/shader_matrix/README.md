# shader検証行列・性能観測台帳 — HG-0109d

shader構成×シナリオの確認状況を可視化し、章追加ごとに同じ観測点で測れるようにする台帳。
一次チャネル保証（shader OFFで全部門が成立する）は正典の不変条件——shader ONは増補確認。

## 観測点の構成

| 観測点 | 仕組み | 出力 |
| --- | --- | --- |
| FPS/frame time/描画実体数 | `ClientPerfSampler`——dev環境限定（`!FMLEnvironment.production` または `-Dunderstory.debugCommands=true`）。F8キーで開始/停止 | `run-client-*/perf_logs/perf_<timestamp>.csv`（wall_ms, frame_nanos, fps, entities） |
| CSV分析 | `python3 scripts/analyze_perf_log.py <csv> --label <シナリオ名> [--skip-head-ms 2000]` | frame ms mean/p95/p99/max・fps mean/min・実体数max＋台帳転記行 |
| 音の発火/到達照合 | server: `se.server_fired`（PlayLevelSoundEvent経由・計測session中のみ） / client到達: `se.fired`（SoundEventListener echo、HG-0107g） | 両方ともmeasurement JSONLへwall時刻つきで入る |
| 照合分析 | `python3 scripts/align_sound_events.py <measurement.jsonl>` | sound種別ごとのペア数・遅延統計 |
| spark（任意の深掘り） | dev-onlyのdrop-in jarとして導入可能（run-client-*/modsへ置くだけ。配布jarへ混入しない——本modのartifactとは別物）。 profilerが必要な深掘り時だけ使う。常設はしない | sparkのレポート |

### 音遅延の解釈（重要）

`se.server_fired` と `se.fired` はどちらもserver wall時計で記録される（echoはserver受信時刻）。
差分には server→client の音パケット到達・clientのengine処理・client→server のecho返信が全部含まれる。
つまり片道latencyではなく**往復相当の健全性指標**——絶対値より、章追加・環境変化で大きく悪化しないことを見る。
またclientローカル発生の音（UI音等）にはserver fireがない——照合で unmatched client echo として数えられ、異常ではない。

## 測定手順（章追加ごとにも同じ手順で測る）

1. 開発serverを起動し、クライアントを `guiScale:2`・`pauseOnLostFocus:false` で起動して入る
2. `/gamemode creative`、`/difficulty peaceful`、`/time set noon` で環境を固定する（見本台と同じ理由——mobに殺されると測定が流れる）
3. shader条件を固定する（`k`キーでirisのON/OFF切替。パック切替は `o` キーの選択画面）
4. F8で計測開始 → シナリオを30〜60秒演じる → F8で停止。過渡を除くため分析時は `--skip-head-ms 2000` を推奨
5. `scripts/analyze_perf_log.py` で統計を出し、下行の台帳へ転記する。測定日・clientスペック変化（解像度等）があれば備考へ書く

### シナリオ定義（固定）

| シナリオID | 内容 |
| --- | --- |
| explore | 環礁の陸上を歩き回る（画面内に実体・植生が入る状態） |
| book | `/understory specimen_book` で手記を開いた静止状態 |
| ending | `/understory specimen_ending` で結末綴じを開いた静止状態 |
| combat | `/summon understory:moon_wolf` した獣と戦う（creativeでも殴り合い動作を入れる） |
| ending_blackout | 結末の暗転演出（S2-05残件。実結末進行が必要——fixture経路ができ次第更新） |
| telegraph | 攻撃予備動作の光（S2-05残件。実ボス戦が必要） |
| record_subtitle | レコード字幕（S2-05残件。実再生が必要） |
| beast_animation | 獣の実戦闘アニメーション（S2-05残件） |

## shader検証行列

確認状況: ✅=確認済（日付入り） / ⬜=未確認 / —=対象外（shader無関係）
Distant Horizonsはdev環境へ未導入——導入可否は公開前ゲートのスコープ。

| シナリオ | OFF（一次チャネル） | ComplementaryUnbound | BSL | Sildur | +Distant Horizons |
| --- | --- | --- | --- | --- | --- |
| explore | ✅ 2026-12-16 | （定量計測後に記入） | ⬜ | ⬜ | ⬜ |
| book | ✅ 2026-12-16 | （定量計測後に記入） | ⬜ | ⬜ | — |
| ending | ✅ 2026-12-16 | （定量計測後に記入） | ⬜ | ⬜ | — |
| combat | ✅ 2026-12-16 | （定量計測後に記入） | ⬜ | ⬜ | ⬜ |
| ending_blackout | ⬜ | ⬜ | ⬜ | ⬜ | — |
| telegraph | ⬜ | ⬜ | ⬜ | ⬜ | — |
| record_subtitle | ⬜ | ⬜ | ⬜ | ⬜ | — |
| beast_animation | ⬜ | ⬜ | ⬜ | ⬜ | ⬜ |

## 定量計測の記録

| 日付 | シナリオ | shader | fps mean/min | frame ms mean/p95/max | entities max | 備考 |
| --- | --- | --- | --- | --- | --- | --- |
| （測定後に記入） | | | | | | |

## 更新ルール

- 画面・演出を変えるPRでは、関係するシナリオを同じ手順で測り直し、悪化があればPRで議論する
- 章追加ごとに、新章の主要場面を少なくとも explore/combat 相当で測り台帳へ追記する
- 未確認マスを無理に埋めない——公開前ゲートで一括確認する。ここは「測れる仕組み」と「進捗の可視化」が目的
