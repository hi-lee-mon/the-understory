---
{
  "id": "HG-0308",
  "title": "VS回帰の並列化",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "VS回帰を並列化しjava直接起動で短縮。server startupはCPU-boundでworkers2が上限",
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
- mainのvs22は単件直列でpass=79 fail=0。引き継ぎ時のfailはmain破壊ではない。
- 並列workerは専用portを使い、負荷感受suiteは直列フェーズへ分ける。worker異常はresult欠損としてfail集計する。
- 既定launcherはjava直接起動。回帰ログはINFO以上へ絞り、集計後の使い捨てserverはTERM直後にKILLする。正常停止・保存はrestart回帰が担う。
- CI final commit `963838f` はPASS。startup smokeは従来153秒に対し134秒で、受入条件の「従来比短縮」は満たした。

## 残リスク
- 半減は未達。server startup自体が複数コアを使うCPU-bound処理で、worker追加では総CPU時間の下限を下げられない。
- CI時間はhosted runnerの個体差で揺れる。4CPU制限ローカルではworkers2が89秒、workers4が102秒でworkers2が最適だった。
- java直接起動はModDevGradleのdevlaunch arg file配置へ依存する。標準gateが毎回この経路を通るため、壊れると起動失敗として検出される。
- vs28保存停止とvs35 worldgen停止はIssue #356の既存問題で、Linux全件回帰では再現しなかったが間欠発生は残る。

## 次の行動
- 最終状態の全件通常/再起動回帰を確認し、PR #357・リスク票・Issue #339へCI実測と「半減は別設計が必要」を記録する。半減を追うかはユーザー判断。

## 要点

- ワーカー数は`UNDERSTORY_REGRESSION_WORKERS`（既定4・1で直列）。CIのstandard gateは4 vCPUに合わせて2を明示する。
- 通常回帰は25600+slot、再起動回帰は26600+slotを使う。
- `UNDERSTORY_LOAD_SENSITIVE_VS`はMSPT/tick計測や実体生成依存で並列負荷に弱いsuiteを直列化する。
- 4CPU制限startup smoke比較はGradle 117秒・direct 89秒。direct前後の広いローカル全件通常回帰は568.24秒→531.92秒（39件ALL PASS）。
- CI run `49889903302`（commit `963838f`）はstartup smoke 134秒・restart 55秒・standard gate PASS。suite別wallはvs15=48秒、vs02=48秒、vs03=62秒、vs04=49秒、vs05=35秒。
- 旧direct測定では全件再起動回帰3件130.02秒ALL PASS。直列モードはvs02でPASS、Gradle fallbackもvs02でPASS。
- VS-31のhook dropは`addFreshEntity`直後にentity lookupへ見えない場合があるため、lookupで確認できるまで検証開始を待つ形へ修正。加重並列でも2連続PASSしたため負荷感受分類から外した。
- fast gate PASS。handoff graphは最終push前にgenerate/check/selftestを通す。

## 詳細

詳細な受入条件と中断時の検証記録はIssue #339、保存/worldgen停止の切り分けはIssue #356を参照する。
