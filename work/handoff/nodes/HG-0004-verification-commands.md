---
{
  "id": "HG-0004",
  "title": "検証コマンド入口",
  "type": "verification",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "共通検証は scripts/run-verification-gate.sh fast/standard/full。個別調査は VERIFY=vsXX や run-vs-regression.sh を使う",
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

## 要点

- 共通検証は `scripts/run-verification-gate.sh fast|standard|full` を使う。fastは静的gate、standardはPR/CI相当、fullは構造変更やマイルストーンの長時間回帰。
- Gradle実行は `scripts/gradle-run.sh <task>` を使う。Java 21が必要。
- 個別調査では単一検証 `VERIFY=vsXX scripts/gradle-run.sh runServer`、複数回帰 `scripts/run-vs-regression.sh [vsXX ...]` を使ってよい。
- 検証サーバー実行中にソースやスクリプトを編集しない。実行中編集は過去に検証汚染を起こした。gateも既存server検出時は副作用前に中断する。

## 注意

実機検証が必要なUI/音/描画は起動時検証だけで完了扱いにしない。クライアント描画・shader・Distant Horizonsの不足は監査問題15を参照。
