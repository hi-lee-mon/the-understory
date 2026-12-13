---
{
  "id": "HG-0107",
  "title": "行動・性能・イベント計測ロガー",
  "type": "implementation",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "迷子・拾得・転移・戦闘・性能をJSONLで記録し、プレイテストと性能判断を証拠化する",
  "priority": 70,
  "refs": [
    "docs/41_playtest_plan.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0106"
    },
    {
      "rel": "next",
      "target": "HG-0108"
    }
  ]
}
---

# 行動・性能・イベント計測ロガー

## 要点

監査問題06。docs/41で承認済みのイベント計測が実装へ落ちていない。面白さ・迷子・性能を勘で直さないための土台。

## 推奨する最初のPR分割

1. JSONL writerと出力先・無効化設定
2. 最小イベント集合（session/transfer/pickup/lost/chapter/performance）
3. プレイテスト用集計script
4. 公開ビルドでの無効化確認
