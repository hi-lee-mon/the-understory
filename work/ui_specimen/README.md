# 画面見本台（ui specimen bench）— HG-0109c

書物・命名・鍛錬・結末の主要画面を**同じ条件**で撮り、基準画像として置く台。
画面系PRのレビュー（checklist U節）で基準画像との差分を確認するために使う。

## 置き場の裁定（容量考慮——チケットレビュー確定事項）

- 基準画像は `work/ui_specimen/baseline/` へPNGでcommitする。対象は4画面×1条件（GUI scale 2・shader OFF）の最小セットとし、1280px幅へ縮小した上で1枚あたり400〜600KB程度・合計2MB前後に抑える（実測: 2560px原寸では1枚2MB超になるため半解像度へ落とす）。個人リポジトリでLFSは使わない
- 条件違い（GUI scale 1/4・shader ON等）は必要なときだけ撮り、PRへ一時添付する——baselineには置かない（容量膨張を防ぐ）
- 画面の見た目を変えるPRでは baseline を撮り直して更新し、差分をPR本文へ添付する（checklist U8）

## 撮影条件（統一）

| 条件 | 値 |
| --- | --- |
| クライアント | `./gradlew runClientA`（開発client。`pauseOnLostFocus:false`） |
| 画面サイズ | フルスクリーンまたは1024x768相当のウィンドウ——同じサイズで撮り直すこと |
| GUI scale | 2（`options.txt` の `guiScale:2`） |
| shader | OFF（素のバニラ表現——一次チャネル保証の確認条件） |
| ワールド | 検証用フラット/環礁——背景が画面の邪魔をしない場所。明るい時間帯 |
| fixture | 下記のdevコマンドで開く固定fixtureを使う（手順で手に入る物はその手順どおり） |

## 撮影手順

1. サーバーを起動する（検証profileでない通常の開発serverでよい）。**プレイヤーはop権限レベル2以上が必要**——`run/ops.json` はserver起動時にしか読まれないため、op登録を変えたらserverを再起動すること
2. クライアントを起動し、ダイレクト接続 `127.0.0.1` でワールドへ入る（LAN経由の自動検出エントリは接続に失敗することがある）
3. 撮影環境を整える——`/gamemode creative`、`/difficulty peaceful`、`/time set noon`（夜間のmobに殺されると撮影台が流れる。HG-0109c初回撮影で2回殺害された実績あり）
4. shaderがONになっていたら `k` キー（irisトグル）でOFFにする——`config/iris.properties` の `enableShaders=false` を確認
5. 以下の画面を1枚ずつ撮る。撮影はMinecraft内F2（`run-client-a/screenshots/`へ保存される）
   - **書物（手記）画面**：`/understory specimen_book` を実行——fixture 3頁の手記が開く。1頁目を撮る
   - **結末綴じ画面**：`/understory specimen_ending` を実行——fixture payload（欠片3/4・2択）で開く。選択は押さずESCで閉じること
   - **命名台画面**：以下の3コマンドで足場と命名台を目の前へ用意し、右クリックで開いて撮る（v1基準は空状態——候補帯は空でも出る）
     - `/execute at @s run fill ~-2 ~-1 ~-2 ~2 ~-1 ~4 minecraft:stone`
     - `/execute at @s run tp @s ~ ~ ~ 0 0`
     - `/execute at @s run setblock ~ ~1 ~2 understory:naming_stand`
   - **鍛錬画面**：同じ位置で `/execute at @s run setblock ~ ~1 ~2 understory:salvage_forge` と置き換え、右クリックで開いて撮る（v1基準は空状態）
6. ファイル名は `<screen>_guiscale2_shader-off.png` とし `baseline/` へ置く。**F2原寸は2560px級で1枚2MB超になるため、1280x898へ縮小（PIL等・LANCZOS）してからcommitする**
7. 撮り直したら差分を確認し、意図しない変化がないかレビューする

### 自動化メモ（xdotool）

GUI操作の自動化では、Minecraft内チャットは xdotool で直接タイプするのが安定（`xclip`+ctrl+v はclipbaord供給が切れて失敗することがある）。`xdotool key t` でチャットを開き `xdotool type --delay 12 "/command"` → `xdotool key Return`。右クリックは `xdotool mousedown 3` / `mouseup 3`。死亡画面のボタン等のクリックはxdotoolの生座標とツール座標がずれるため注意

## 基準画像の更新ルール

- 意図したデザイン変更のPRでのみ更新する。見た目を変えないPR（リファクタリング・トークン集約等）でbaselineが変わっていたら描画差分バグなので修正する
- HG-0109c（トークン集約）は見た目を変えない非目標——初回baselineはこのPRで撮り、以後の不変性の証明に使う
