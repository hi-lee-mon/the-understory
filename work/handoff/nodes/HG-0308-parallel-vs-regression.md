---
{
  "id": "HG-0308",
  "title": "VS回帰の並列化",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "VS回帰をワーカー数指定で並列実行し、port分離・負荷感受suite直列化・Gradle build出力競合ガードを入れる",
  "priority": 4,
  "issues": [339, 356],
  "prs": [357],
  "refs": [
    "scripts/run-vs-regression.sh",
    "scripts/run-vs-restart-regression.sh",
    "scripts/parallel-scheduler.sh",
    "scripts/verification-sets.sh"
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
- 並列Gradleのbuild出力競合を避けるため、実行前提taskを直列preflightしworkerではprocessResourcesを除外する。
- ローカル検証は全件通常39件・再起動3件・fast/standard gateまでPASS済み。残る未証明はCI時間だけ。

## 残リスク
- vs28保存停止とvs35 worldgen停止はIssue #356の既存問題で、Linux全件回帰では再現しなかったが間欠発生は残る。
- 再起動回帰はvs28/vs35が計測系のため実質的な並列幅が小さい。計測分離は別課題。
- CI時間短縮と4 vCPUでの安定性はPR後のCI実測が必要。Gradle税を消すjava直接起動は効果測定後の改善候補。

## 次の行動
- PRを作りCI時間を従来比で確認し、結果をIssue #339へ記録する。CIで落ちた場合は負荷感受suite分類を再評価する。

## 要点

- ワーカー数は`UNDERSTORY_REGRESSION_WORKERS`（既定4・1で直列）。CIのstandard gateは実測で速かった2を明示する。
- 通常回帰は25600+slot、再起動回帰は26600+slotを使う。
- `UNDERSTORY_LOAD_SENSITIVE_VS`はMSPT/tick計測や実体生成依存で並列負荷に弱いsuiteを直列化する。
- startup smoke 5件はローカルworkers=4で81秒、CI workers=2で116秒（従来153秒）・CI workers=4では153秒。workers=1の直列モードもvs02で確認済み。
- 全件通常回帰39件はworkers=4で568秒（9分28秒）ALL PASS。並列フェーズ33件は全件fail=0、負荷感受6件も直列でfail=0。
- 再起動回帰3件は117秒ALL PASS。vs28/vs35ともfirst/restartでfail=0・全dimension保存ログあり。
- fast gate PASS、CI相当の`UNDERSTORY_REGRESSION_WORKERS=2 scripts/run-verification-gate.sh standard --skip-fast`はローカルで148秒・CIで200秒PASS。workers=4はCI実測で競合悪化したため不採用。

## 詳細

詳細な受入条件と中断時の検証記録はIssue #339、保存/worldgen停止の切り分けはIssue #356を参照する。
