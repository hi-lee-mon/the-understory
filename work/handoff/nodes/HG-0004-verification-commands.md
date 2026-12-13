---
{
  "id": "HG-0004",
  "title": "検証コマンド入口",
  "type": "verification",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "GradleはJava 21で scripts/gradle-run.sh を使い、VERIFY=vsXXと run-vs-regression.sh で検証する",
  "standing": true,
  "priority": 4,
  "refs": [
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

- Gradle実行は `scripts/gradle-run.sh <task>` を使う。Java 21が必要。
- 単一検証は `VERIFY=vsXX scripts/gradle-run.sh runServer`。
- 複数回帰は `scripts/run-vs-regression.sh [vsXX ...]`。disposable run directoryを使う。
- 検証サーバー実行中にソースやスクリプトを編集しない。実行中編集は過去に検証汚染を起こした。

## 注意

実機検証が必要なUI/音/描画は起動時検証だけで完了扱いにしない。クライアント描画・shader・Distant Horizonsの不足は監査問題15を参照。
