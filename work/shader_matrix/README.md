# shader検証行列・性能観測台帳

shader構成×sceneの確認状況と、FPS/frame time/描画実体数/VRAMの証跡を管理する台帳。
一次チャネル保証（shader OFFで全部門が成立する）は正典の不変条件。shader ONとDistant Horizonsは互換・負荷の確認対象。

## 正本と使い方

| 対象 | 場所 | 役割 |
| --- | --- | --- |
| 手動計測手順 | `docs/78_client_performance_measurement.md` | ユーザーが実clientで一周するときの正本 |
| 検証matrix | `work/shader_matrix/matrix.csv` | scene×shader×DHの必須/任意行、証跡CSV参照、測定状態 |
| 集計ビュー | `work/shader_matrix/summary.md` | matrixとCSVから生成する。直接編集しない |
| 証跡CSV | `work/shader_matrix/runs/` | F8 samplerのframe CSVとGPU memory CSV |
| 画面証跡 | `work/shader_matrix/visual/` | A-7遠望のscreenshot/短い録画 |

基本コマンド：

```bash
python3 scripts/client_perf_matrix.py scenes
python3 scripts/client_perf_matrix.py generate-summary
python3 scripts/client_perf_matrix.py check
python3 scripts/client_perf_matrix.py selftest
```

## 観測点の構成

| 観測点 | 仕組み | 出力 |
| --- | --- | --- |
| FPS/frame time/描画実体数 | `ClientPerfSampler`——dev環境限定（`!FMLEnvironment.production` または `-Dunderstory.debugCommands=true`）。F8キーで開始/停止 | `run-client-*/perf_logs/perf_<timestamp>.csv`（wall_ms, frame_nanos, fps, entities） |
| VRAM | `scripts/watch_gpu_memory.py`——Windows性能カウンターまたはLinux nvidia-smi。対象外環境では手動fallback | `work/shader_matrix/runs/<run_id>_gpu.csv` |
| 単発CSV分析 | `python3 scripts/analyze_perf_log.py <csv> --label <シナリオ名> [--skip-head-ms 2000]` | frame ms mean/p95/p99/max・fps mean/min・実体数max |
| matrix集計 | `python3 scripts/client_perf_matrix.py generate-summary` | `summary.md`へfps/frame/entities/VRAM/visual状態の表を生成 |
| 音の発火/到達照合 | server: `se.server_fired` / client到達: `se.fired` | measurement JSONLへwall時刻つきで入る |
| 音照合分析 | `python3 scripts/align_sound_events.py <measurement.jsonl>` | sound種別ごとのペア数・遅延統計 |
| spark（任意の深掘り） | dev-onlyのdrop-in jarとして導入可能。常設しない | sparkのレポート |

## 計測matrixの考え方

必須24行：

- T-6核心：boss・curtain・transfer・village × off/Complementary/BSL/Sildur × DH off（16行）
- A-7遠望：vista × off/Complementary/BSL/Sildur × DH off/on（8行）。この8行は性能値だけでなく画面証跡も必須

`t6dh` はDH on時の常時負荷を深掘りする任意行。未確認マスを埋めたことにせず、`unmeasured`/`measured`/`blocked` を正確に保つ。
sceneの操作・設定・CSVの置き方は docs/78 を正本とする。

## 測定環境の注記

開発VMはGPUなしのソフトウェア描画で、Complementary適用時は0.3〜0.7fps程度まで落ちる。
この環境の定量値は**実機の体験を表さない**。実機相当の数値は、docs/78の手順でGPU環境により測る。
低fps環境ではclient tickがframeに追従するためF8は2〜3秒長押しにする（短押しはtick間に落ちて検出されない——初回測定で発覚）。

### 音遅延の解釈（重要）

`se.server_fired` と `se.fired` はどちらもserver wall時計で記録される（echoはserver受信時刻）。
差分には server→client の音パケット到達・clientのengine処理・client→server のecho返信が全部含まれる。
つまり片道latencyではなく**往復相当の健全性指標**。絶対値より、章追加・環境変化で大きく悪化しないことを見る。
clientローカル発生の音（UI音等）にはserver fireがないため、照合では unmatched client echo として数えられ、異常ではない。

## 旧観測メモ（2026-12-16——実機代表値ではない）

以下はGPUなし開発VMでの初期観測。matrixの実機証跡へは転記しない。観測点が動くことの証明と、同一環境での相対比較用メモとして残す。

| 日付 | シナリオ | shader | fps mean/min | frame ms mean/p95/max | entities max | 備考 |
| --- | --- | --- | --- | --- | --- | --- |
| 2026-12-16 | explore | ComplementaryUnbound r5.10.1 | 0-1fps | 1489.2/1827.1/1833.8 | 82 | 測定VMはGPUなしソフトウェア描画。絶対値は実機を表さない |
| 2026-12-16 | book | ComplementaryUnbound r5.10.1 | 0fps | 2066.5/2791.8/2791.8 | 79 | 同上。exploreより遅い——画面blurがソフトウェア描画で重い可能性 |
| 2026-12-16 | ending | ComplementaryUnbound r5.10.1 | 0-1fps | 1946.6/2542.2/2542.2 | 83 | 同上 |
| 2026-12-16 | combat | ComplementaryUnbound r5.10.1 | 0-1fps | 1907.4/2535.5/2535.5 | 80 | 同上。moon_wolfを`summon`して戦闘動作を入れた状態 |

旧観測時には8シナリオ（explore/book/ending/combat/ending_blackout/telegraph/record_subtitle/beast_animation）を使っていた。
今後の性能matrixは docs/78 のT-6/A-7 sceneを正本とし、S2-05系の演出確認は機能確認matrixへ分ける。

## 更新ルール

- 画面・演出を変えるPRでは、関係するsceneをdocs/78の手順で測り直し、悪化があればPRで議論する
- 章追加ごとに、新章の主要場面を少なくともboss/village/transfer相当で測り台帳へ追記する
- 未確認マスを無理に埋めない。公開前ゲートで必須行を確認する。ここは「測れる仕組み」と「進捗の可視化」が目的
