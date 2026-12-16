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
  "prs": [],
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

## 残リスク
- vs28保存停止とvs35 worldgen停止はIssue #356の既存問題で、全件回帰を間欠的に落としうる。
- 再起動回帰はvs28/vs35が計測系のため実質的な並列幅が小さい。計測分離は別課題。
- CI時間短縮と全件回帰の安定性はPR後のCI実測が必要。

## 次の行動
- 全件回帰とstandard gateを実行し、PR作成後にCI時間を従来比で確認する。結果はIssue #339へ記録する。

## 要点

- ワーカー数は`UNDERSTORY_REGRESSION_WORKERS`（既定4・1で直列）。CIのstandard gateは4 vCPU競合を避けて2を明示する。
- 通常回帰は25600+slot、再起動回帰は26600+slotを使う。
- `UNDERSTORY_LOAD_SENSITIVE_VS`はMSPT/tick計測や実体生成依存で並列負荷に弱いsuiteを直列化する。
- startup smoke 5件はworkers=4で全件PASS。workers=1の直列モードもvs02で確認済み。

## 詳細

詳細な受入条件と中断時の検証記録はIssue #339、保存/worldgen停止の切り分けはIssue #356を参照する。
