# docs/78 client性能計測の手動手順

本書は HG-0111 / Issue #364 の手動計測手順。目的は、配信者のclientで FPS・frame time・描画実体数・VRAMを同じ条件で記録し、shader 3系統と Distant Horizons（DH）の未確認組合せを残さないこと。

**重要**：client実測はユーザーが都合のよい時に手動で行う。エージェントは自律実行しない（2026-12-16確定）。本書とscriptは計測を助けるだけで、自動で合否を決めない。

## 1. 何を測るか

| 値 | 取り方 | 出力 |
|---|---|---|
| FPS/frame time/描画実体数 | client内でF8を押し、`ClientPerfSampler` を動かす | `mod/run-client-a/perf_logs/perf_<timestamp>.csv` |
| VRAM | `scripts/watch_gpu_memory.py` が対象JavaプロセスのGPU memoryを読む。取れない環境ではOS/GPU工具で手動記録 | `work/shader_matrix/runs/<run_id>_gpu.csv` または空欄 |
| scene×shader×DHの網羅状況 | `work/shader_matrix/matrix.csv` | `work/shader_matrix/summary.md` |
| A-7遠望の画面証跡 | screenshotまたは短い録画 | `work/shader_matrix/visual/` |

server側のMSPTは既存measurement JSONLの `perf.mspt` が担う。本書はclient側の証跡を作る手順であり、T-6判定では両方を突合する。

`matrix.csv` の必須行は次の24行。

- T-6核心：boss・curtain・transfer・village × off/Complementary/BSL/Sildur × DH off = 16行
- A-7遠望：vista × off/Complementary/BSL/Sildur × DH off/on = 8行

DH onでのT-6常時負荷は `t6dh` の任意行として分ける。必須行を終える前に任意行へ時間を使わない。

## 2. 事前準備

### 2.1 clientを用意する

Windows例。macOS/Linuxでは `py` を `python3`、`\` を `/` に読み替える。

```powershell
cd <repo>\mod
.\gradlew.bat runClientA
```

client起動後のscript実行はrepo rootへ戻って行う。

```powershell
cd <repo>
```

最初の起動で `run-client-a` ができる。Iris/Sodium/Distant Horizonsを測るときは、Minecraft 1.21.1・NeoForge対応のjarを `mod/run-client-a/mods` へ置く。shader zipは `mod/run-client-a/shaderpacks` へ置く。フォルダが無ければ作る。配布元と実際のファイル名・versionは `matrix.csv` のnotesへ書く。

対象：

- Iris + Sodium
- Complementary-Reimagined
- BSL
- Sildur's Vibrant
- Distant Horizons

shader/DHの有無でclientが落ちる場合は、その組合せを測ったことにせず `blocked` として理由を残す。

### 2.2 測定条件を固定する

1回目の計測で決めた値を、以後すべての行で変えない。推奨の初期値：

- 解像度：1920x1080
- GUI scale：2
- render distance：12 chunks
- simulation distance：12 chunks
- graphics：Fancy
- VSync：off
- max framerate：unlimited
- 測定中は他のゲーム・動画編集・大きなブラウザ画面を閉じる

これは体験の正典値ではなく、比較のための固定条件。PCで無理な値なら変えてよいが、全行で同じにし、machine/notesへ書く。

### 2.3 ワールド状態を固定する

```text
/gamemode creative
/time set noon
```

村・遠望・転移では `/difficulty peaceful` でよい。boss行だけは `/difficulty normal` にする。測定はrender負荷の比較が目的なので、bossの勝敗や進行そのものはここでは扱わない。転移行で開発用 `/understory transfer` を使う場合は、cheatsありのworldか権限2の状態で開く。このコマンドはrunClientAのdev環境でのみ有効で、本番配布jarの前提操作ではない。

## 3. scene定義

scene teleport例は次で出る。

```bash
python3 scripts/client_perf_matrix.py scenes
```

| scene | やること | 時間 |
|---|---|---|
| boss | `/give @s understory:picking_basket` で対峙条件を持ち、`boss` の座標へ移動して自動生成される月欠狼へ近づき、実際の戦闘状態を開始する。`/summon` の複製は代用にしない。戦闘状態を作れなければ `blocked` | 30秒 |
| curtain | 実際のボス後の幕/救出シーケンスを通す。開始直前にF8を押し、暗転・色回帰をまたいで止める。代替UIで偽装しない。まだ進行を用意できなければ `blocked` | 20〜30秒 |
| transfer | 現実側で `/understory transfer` を実行するか、実物のデカいゴミ箱へ入る。次元転移の2秒前にF8を開始し、転移FXと国側着弾後20秒まで記録する。アイテムを共同箱へ入れる操作は次元転移ではないので代用にしない | 約22秒 |
| village | `village` へtpし、村の中央でゆっくり見回し、共同箱・掲示場・共同の捨て場が画面へ入るよう30秒歩く | 30秒 |
| vista | `vista`（見晴らしの岬）へtpし、環礁群の方向を向いて30秒静止する。A-7では「遠望が内容を見せすぎないか」の画面証跡も残す | 30秒 |
| chapter02_ship | Chapter 2補助行。座礁船の甲板へtpし、船体・装甲表示・貨物室方向をゆっくり見回す。server側VS-60の `chapter02_ship` sceneと同じanchorを使う。戦闘そのものの勝敗は測らない | 30秒 |
| chapter02_fog_max | Chapter 2補助行。集配所の返信棚付近へtpし、density3の未clear霧が画面へ入る向きで静止/小さく見回す。霧clear後のworldでは再現できないため `blocked` にする | 30秒 |
| chapter02_cargo_mountain | Chapter 2補助行。桟橋の貨物山へtpし、貨物・海面・港街が重なる方向へゆっくり見回す | 30秒 |

座標はanchorから自動で読む。手で写さず、helperの出力を使う。`transfer` のhelper座標は漂着浜の着弾点の目安であり、測定開始位置ではない。測定は現実側から実際の転移処理を通す。

### 測定worldのbackupと使い分け

計測は進行で変わるので、大切なworldでは行わない。client終了中に `run-client-a/saves/<world>` を丸ごとコピーし、masterへ直接戻り込まず、コピー側で測る。少なくとも次のtemplateを用意する。

| template | 使うscene | 状態 |
|---|---|---|
| pre-transfer | transfer | まだ国次元へ入っていないworld。初回転移と再転移は負荷が違うので、shaderごとに同じbackupからやり直す。再転移を測る場合はnotesへ `repeat transfer` と書き、初回行と混ぜない |
| pre-boss | boss | 月欠狼の戦闘開始前。戦闘状態・月齢・HPを揃えるため、shaderごとに同じbackupから始める |
| pre-curtain | curtain | 撃破確定直前またはboss戦開始前。幕/救出シーケンスは不可逆なので、shaderごとにbackupへ戻して実際の撃破後演出を再生する |
| post-rescue | village | 幕/救出後の村。住人や共同施設が無い空の村を測定済みにしない |
| generated vista | vista | 見晴らしの岬と環礁群のchunkが生成済みのworld。A-7画面証跡も同じ構図で撮る |
| chapter02 pre-clear | chapter02_ship / chapter02_fog_max / chapter02_cargo_mountain | Chapter 2 gate解放後で、集配所周辺の霧clearと座礁船戦完了へ進む前のworld。3 sceneとも不可逆進行前の同じbackupから始める |

backup作成が難しいsceneは、推測や空状態で埋めず `blocked` にする。不可逆演出をスキップしたり、後付けUIで代用したりしない。

## 4. 1行分の測り方

例：`t6_village_complementary_dh-off`

1. matrixの行を1つ選び、shader・DHをその条件へ切り替える
2. shader切替直後は負荷が跳ねるので、5秒待つ
3. sceneへ移動し、画面構図を決める
4. VRAMを測る場合は、Java PIDを調べる

```powershell
Get-Process java,javaw -ErrorAction SilentlyContinue | Select-Object Id,ProcessName,MainWindowTitle
```

5. 別terminalでGPU watcherを始める。`duration-sec` はscene時間より少し長くする

```powershell
py scripts\watch_gpu_memory.py --pid <PID> --out work/shader_matrix/runs/t6_village_complementary_dh-off_gpu.csv --duration-sec 40
```

6. clientへ戻り、F8を押して計測開始。低FPS環境ではF8を2〜3秒長押しする
7. sceneどおりに動く。終わったらF8で停止する。A-7 vista行では、同じ構図のscreenshotまたは短い録画も `work/shader_matrix/visual/<run_id>.png` などへ保存する
8. `mod/run-client-a/perf_logs/` にできた新しいCSVを、次の名前で `work/shader_matrix/runs/` へコピーする

```text
work/shader_matrix/runs/<run_id>_perf.csv
```

9. `work/shader_matrix/matrix.csv` の該当行へ記入する

| column | 書き方 |
|---|---|
| status | `measured`。失敗・導入不可は `blocked` |
| measured_on | `YYYY-MM-DD` |
| perf_csv | `work/shader_matrix/runs/<run_id>_perf.csv` |
| gpu_csv | 取れたら `work/shader_matrix/runs/<run_id>_gpu.csv`。取れなければ空欄 |
| visual_status | A-7行は画面証跡があれば `measured`、未実施は `unmeasured`、理由があるなら `blocked`。T-6行は `out_of_scope` |
| visual_evidence | A-7で `measured` のときだけ `work/shader_matrix/visual/<run_id>.png` など |
| machine | 例：`Windows11 RTX4070 32GB 1920x1080` |
| notes | shader/DH/mod version、解像度変更、異常な背景負荷 |

10. 集計とlintを回す。frame CSVは計測開始から全行を集計する。shader切替の過渡は、F8開始前の5秒待機で除外する

```bash
python3 scripts/client_perf_matrix.py generate-summary
python3 scripts/client_perf_matrix.py check
```

`matrix.csv`・`summary.md`・`runs/*.csv`・A-7の `visual/` 証跡を一緒にcommitする。screenshotや録画にアカウント名・chat・個人情報が写る場合は、commit前に写らない構図へ撮り直す。matrixだけ更新してCSVを置かない状態はlintで失敗する。

## 5. VRAMが取れないとき

`watch_gpu_memory.py` はWindowsでは性能カウンター `GPU Process Memory` の `Local Usage`/`Dedicated Usage`、Linuxでは `nvidia-smi` を使う。次の場合は失敗してよい。

- GPU vendor/OSが対応しない
- Java PIDの行が出ない
- 権限やdriverの都合でカウンターが読めない
- macOSで自動取得できない

失敗した値を推測で埋めない。`gpu_csv` は空欄にし、notesへ「VRAM取得不可」と書く。Windows表示言語によって性能カウンター名が解決できない場合も同じfallbackにする。手動で測る場合は、scene中の最大値をOS/GPU工具で見て `gpu_manual_mib` としてnotesへ残す。summaryのVRAM列はCSVがある行だけを機械集計する。

## 6. 結果の見方

- `frame ms mean/p95/max` は小さいほどよい。16.7msは60fps相当、33.3msは30fps相当の目安
- ただしclient側の合格線はまだ確定していない。初回実測は比較基準を作るための値であり、ここで勝手に合格/不合格へしない
- 閾値を新設・変更する場合はユーザー承認が必要（41-U4-Q3系の着地規則）
- 1行だけ悪い場合はscene固有、shaderだけ悪い場合はshader互換、DH onだけ悪い場合は遠距離描画の負荷として切り分ける
- 開発VMのソフトウェア描画の値は実機を代表しない。実機証跡と混ぜない

## 7. 未測定の扱い

`unmeasured` は失敗ではない。ただし公開前ゲートでは必須24行を未測定のまま完了扱いにしない。測れない組合せは、理由つきの `blocked` として残し、代替確認（shader off一次チャネルやDH off確認）を別途記録する。
