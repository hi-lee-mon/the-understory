---
{
  "id": "HG-0337",
  "title": "startup smoke CPU削減",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "startup smokeだけcontrolled flat worldとC1限定JITへ切り替える設計を確定し、実装はIssue #421で行う",
  "priority": 4,
  "issues": [358, 421],
  "prs": [422],
  "refs": [
    "work/audits/startup_cpu_358_2026-12-19.md",
    "work/audits/startup_cpu_358/",
    "scripts/run-vs-regression.sh",
    "scripts/run-verification-gate.sh"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0308"
    }
  ]
}
---

# startup smoke CPU削減

## 現在有効な前提

- startup smoke 5件のworkers=2 batchはfresh/通常JITで92.031秒・527.36 CPU秒だった。
- controlled flat/C1限定JITは2回平均47.918秒・140.70 CPU秒で、10/10 suite runがfail=0だった。
- bedrock onlyのvoidflatはVS-03の共有スポーン帰還を壊す。bedrock/dirt/grassの最小地表が必要。
- 推奨はstartup smokeだけcontrolled flat+C1へ限定し、通常回帰・再起動回帰・measurement・production smokeは従来どおりにする。
- world/server共有はしないため、使い捨てworld原則の変更とユーザー承認論点はない。

## 残リスク

- 計測は同一VMの暖機済みcache中心で、CI hosted runnerとは絶対値がずれる。実装PRでCI時間も確認する。
- C1限定JITはタイミング依存flakeを増やしうる。増えた場合はJIT profileだけdefaultへ戻しcontrolled flat単独へ退く。
- controlled flatはoverworld自然地形への暴露を減らす。通常回帰ではnatural worldを残す必要がある。

## 次の行動

- Issue #421でworld/JIT profileとstartup smoke限定適用を実装し、2回連続ALL PASSとCPU半減を確認する。

## 要点

fresh VS-15ではJIT compilerがCPUの約半分、worldgen関係が約3割を占めた。startup smokeは集計後にserverを切断するためsaveは支配因ではなく、loggingも小さい。pristine world copyはtemplate生成costが削減分を相殺するため不採用。統合実行やprewarmは独立性証明が重く、今回の推奨へ入れない。

controlled flatはoverworldだけをbedrock/dirt/grassの最小地表へ変え、custom dimensionは変えない。startup smoke 5件は固定座標のsystem smokeで、natural world側は通常回帰へ残る。C1限定JITは単独ではwall悪化の既知問題があるが、controlled flatとworkers=2 batchではcompiler競合を減らす効果の方が大きかった。

## 完了証跡

- fresh/通常JIT batch：92.031秒・527.36 CPU秒、5件fail=0
- controlled flat/通常JIT batch：54.302秒・302.95 CPU秒、5件fail=0
- controlled flat/C1限定JIT batch：50.662秒・146.53 CPU秒、45.174秒・134.86 CPU秒。両方とも5件fail=0
- 既存harness baseline：100.73秒・594.11 CPU秒（Gradle preflight込み、5件ALL PASS）
- fast gate PASS。詳細は `work/audits/startup_cpu_358_2026-12-19.md` と同ディレクトリのJSON/prototypeを参照
