---
{
  "id": "HG-0337",
  "title": "startup smoke CPU削減",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "startup smokeだけcontrolled flat worldとC1限定JITで実行し、workers=2比較でCPU 70.3%削減を確認した",
  "priority": 4,
  "issues": [358, 421],
  "prs": [422, 423],
  "refs": [
    "work/audits/startup_cpu_358_2026-12-19.md",
    "work/audits/startup_cpu_421_implementation_2026-12-19.md",
    "work/audits/startup_cpu_421/",
    "work/verification/startup_smoke_controlled_flat.properties",
    "scripts/run-vs-regression.sh",
    "scripts/run-verification-gate.sh",
    "scripts/measure-startup-smoke-batch.py",
    "scripts/check_startup_smoke_profile.py"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0308"
    },
    {
      "rel": "references",
      "target": "HG-0303"
    }
  ]
}
---

# startup smoke CPU削減

## 現在有効な前提

- standard gateのstartup smoke 5件だけcontrolled flat worldとC1限定JITで実行する。
- `run-vs-regression.sh` のdefaultはnatural world・通常JITで、通常/再起動/measurement/production smokeは変えない。
- controlled flatはbedrock/dirt/grass_blockの最小地表で、bedrock onlyのvoidflatではない。
- full gateのnormal regressionはstartup smokeと重なってもnatural/default JITで全件実行する。
- world/server共有はしていないため、使い捨てworld原則は変わらない。

## 残リスク

- 計測は同一VMの暖機済みcache中心で、CI hosted runnerとは絶対値がずれる。PR #423最終build jobは4分30秒で成功した。
- C1限定JITはタイミング依存flakeを増やしうる。増えた場合はJIT profileだけdefaultへ戻しcontrolled flat単独へ退く。
- controlled flatはstandard startup smokeでのoverworld自然地形暴露を減らす。naturalカバレッジはfull/normal regressionが担う。

## 次の行動

- 完了済み。参照のみ。flakeが出た場合はJIT profileだけdefaultへ戻す rollback を検討する。

## 要点

fresh VS-15ではJIT compilerがCPUの約半分、worldgen関係が約3割を占めた。startup smokeは集計後にserverを切断するためsaveは支配因ではなく、loggingも小さい。pristine world copyはtemplate生成costが削減分を相殺するため不採用。統合実行やprewarmは独立性証明が重く、採用していない。

実装では `UNDERSTORY_REGRESSION_WORLD_PROFILE` と `UNDERSTORY_REGRESSION_JIT_PROFILE` を追加し、standard gateのstartup smoke呼び出しだけcontrolled-flat/C1を明示する。controlled flat propertiesは単一正本へ置き、shell/Pythonの両方が読む。`--startup-vs` は中央登録のstartup smoke subsetだけへ制限し、load-sensitive/measurement系への漏れを防ぐ。

## 完了証跡

- 最終同一script workers=2対照：natural/default 68.133秒・406.47 CPU秒、controlled-flat/C1 42.009秒・120.66 CPU秒。両方98 pass/0 fail
- 削減率：wall 38.3%、CPU 70.3%。5件のpass数はすべて一致し、VS-03は `pass=15 fail=0`
- standard gateと同じharness呼び出しでworkers=2の2回連続ALL PASS（49秒・48秒）
- fast gate PASS、standard gate PASS。standard gate内startup smokeも5件fail=0、VS-37再起動はwrite/verifyともfail=0
- 詳細は `work/audits/startup_cpu_421_implementation_2026-12-19.md` と `work/audits/startup_cpu_421/` を参照
