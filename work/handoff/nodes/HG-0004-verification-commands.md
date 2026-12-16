---
{
  "id": "HG-0004",
  "title": "検証コマンド入口",
  "type": "verification",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "共通検証は scripts/run-verification-gate.sh fast/standard/full。ローカル要件はbash 5+とJava 21。プロセス停止はprocess-utils.shを使う",
  "standing": true,
  "priority": 4,
  "refs": [
    "scripts/run-verification-gate.sh",
    "scripts/verification-sets.sh",
    "scripts/gradle-run.sh",
    "scripts/run-vs-regression.sh"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0003"
    }
  ]
}
---
# 検証コマンド入口

## 現在有効な前提
- 共通検証はfast/standard/full gateへ集約済みで、CIは変更分類に応じてfast-onlyまたはstandardを実行する。
- fastはserverもGradle buildも起動しない静的gateである。
- ローカル実行の環境要件はbash 5以上とJava 21である。macOS同梱のbash 3.2では動かない（詳細は要点）

## 残リスク
- standardだけでは広い通常回帰やmeasurement runtime fixtureを網羅しない。
- 検証server実行中に編集すると、検証結果とソース状態がずれる。

## 次の行動
- 通常PRでは変更分類に応じてfast/standardを使い、保存・worldgen・measurement emitter・章量産基盤など構造変更ではfullまたは対象VSを追加する。
- 使い捨てserverの停止・検出は`scripts/process-utils.sh`の`understory_kill_by_cwd`を使う。`/proc`を直接読むコードを新規に書かない（macOSに`/proc`は存在しない）。

## 要点

- 共通検証は `scripts/run-verification-gate.sh fast|standard|full` を使う。fastは静的gate、standardはmod/scripts/workflow/schema等を含むPR/CI相当、fullは構造変更やマイルストーンの長時間回帰。
- Gradle実行は `scripts/gradle-run.sh <task>` を使う。Java 21が必要。JAVA_HOME未設定ならmise（`~/.local/share/mise/installs/java/latest`）またはmacOSの`/usr/libexec/java_home`から自動検出する。
- macOSでローカル検証を動かすにはbash 5以上が必要である。同梱のbash 3.2では`local -A`/`local -n`が動かずfast gateすら起動しない。`brew install bash`のうえPATHで`/opt/homebrew/bin`（Apple Silicon）を優先させる。Intel Macは`/usr/local/bin`。
- 検証サーバーやhelperプロセスの停止・検出は`scripts/process-utils.sh`をsourceして`understory_kill_by_cwd`等を使う。`/proc`を直接読む実装はLinuxでしか動かない。
- 個別調査では単一検証 `VERIFY=vsXX scripts/gradle-run.sh runServer`、複数回帰 `scripts/run-vs-regression.sh [vsXX ...]` を使ってよい。
- 通常/再起動回帰は既定4ワーカーで並列実行される（Issue #339）。ワーカー数は `UNDERSTORY_REGRESSION_WORKERS` で変更し、1で直列（診断再現用）。スロットごとに専用port（通常25600+・再起動26600+）を使い、負荷感受が実証されたsuite（MSPT計測系・実体生成依存系）はUNDERSTORY_LOAD_SENSITIVE_VSで直列フェーズへ分離される。並列実行前にGradleのserver実行前提を直列で最新化し、各runServerではprocessResourcesを除外する——並列gradleがbuild/resourcesを書き換え合う事故を防ぐガード。CIのstandard gateは2ワーカー指定（4ワーカーはGitHub hosted runnerの4 vCPUで競合し、startup smokeが153秒へ悪化。2ワーカーは116秒）。並列負荷下ではtick負荷p95計測が汚染されうる点に注意——性能計測の信頼が要るときは直列かmeasurement runnerで確認する。
- 検証サーバー実行中にソースやスクリプトを編集しない。実行中編集は過去に検証汚染を起こした。gateも既存server検出時は副作用前に中断する。

## 注意

実機検証が必要なUI/音/描画は起動時検証だけで完了扱いにしない。クライアント描画・shader・Distant Horizonsの不足は監査問題15を参照。
