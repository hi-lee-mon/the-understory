---
{
  "id": "HG-0308",
  "title": "VS回帰の並列化",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "VS回帰をワーカー数指定で並列実行し、java直接起動・port分離・負荷感受suite直列化を入れる",
  "priority": 4,
  "issues": [339, 356],
  "prs": [357],
  "refs": [
    "scripts/run-vs-regression.sh",
    "scripts/run-vs-restart-regression.sh",
    "scripts/run-server-direct.sh",
    "scripts/parallel-scheduler.sh",
    "scripts/verification-sets.sh",
    "mod/build.gradle"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0307"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---

# VS回帰の並列化

## 現在有効な前提
- mainのvs22は単件直列でpass=79 fail=0。引き継ぎ時のfailはmain破壊ではなく環境劣化または並列負荷側と切り分けた。
- 並列workerは専用portを使い、負荷感受suiteは直列フェーズへ分ける。worker異常はresult欠損としてfail集計する。
- 既定launcherはjava直接起動。`writeServerDirectLaunch`がrunServerの解決済みclasspath/modFoldersを1回書き出し、各suiteはGradleを介さず起動する。`UNDERSTORY_REGRESSION_LAUNCHER=gradle`で従来経路を再現できる。
- ローカルでは全件通常39件・全件再起動3件・fast/standard gateまでPASS済み。残る未証明は最終CI時間だけ。

## 残リスク
- vs28保存停止とvs35 worldgen停止はIssue #356の既存問題で、Linux全件回帰では再現しなかったが間欠発生は残る。
- java直接起動はModDevGradleのdevlaunch arg file配置へ依存する。標準gateが毎回この経路を通るため、plugin更新で壊れた場合は静かな劣化ではなく起動失敗として検出される。
- CI時間短縮の最終値はdirect launcher版のPR CI実測を待つ。4 vCPUではserver startup自体がピーク約2コアを使うためworkers=2を維持する。

## 次の行動
- direct launcherとVS-31 flake fixをcommitしてPR #357へpushし、CI時間を従来比で確認してIssue #339へ記録する。CIで落ちた場合は負荷感受suite分類かdirect launcher差分を再評価する。

## 要点

- ワーカー数は`UNDERSTORY_REGRESSION_WORKERS`（既定4・1で直列）。CIのstandard gateは4 vCPUに合わせて2を明示する。
- 通常回帰は25600+slot、再起動回帰は26600+slotを使う。
- `UNDERSTORY_LOAD_SENSITIVE_VS`はMSPT/tick計測や実体生成依存で並列負荷に弱いsuiteを直列化する。
- startup smoke 5件はdirect launcher・ローカルworkers=4で64.82秒ALL PASS（direct前は81.30秒）。
- 全件通常回帰39件はdirect launcher・workers=4で531.92秒（8分52秒）ALL PASS。direct前は568.24秒。
- 全件再起動回帰3件はdirect launcherで130.02秒ALL PASS。vs28/vs35ともfirst/restartでfail=0・全dimension保存ログあり。
- 直列モードは`UNDERSTORY_REGRESSION_WORKERS=1`のvs02で22.63秒PASS。Gradle fallbackは`UNDERSTORY_REGRESSION_LAUNCHER=gradle`のvs02で22.06秒PASS。
- VS-31のhook dropは`addFreshEntity`直後にentity lookupへ見えない場合があるため、lookupで確認できるまで検証開始を待つ形へ修正。修正後はserial 3連続PASSに加え、重いsuiteとのworkers=4並列でも2連続PASSしたため負荷感受分類から外した。
- fast gate PASS。CI相当の`UNDERSTORY_REGRESSION_WORKERS=2 scripts/run-verification-gate.sh standard --skip-fast`はdirect後ローカルで136.32秒PASS。

## 詳細

詳細な受入条件と中断時の検証記録はIssue #339、保存/worldgen停止の切り分けはIssue #356を参照する。
