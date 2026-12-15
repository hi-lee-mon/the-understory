---
{
  "id": "HG-0200",
  "title": "第2章設計ゲート",
  "type": "workstream",
  "status": "blocked",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-15",
  "summary": "Issue #140の第2章設計は、章量産基盤ができるまで開始しない",
  "priority": 140,
  "issues": [
    140
  ],
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0108"
    }
  ]
}
---

# 第2章設計ゲート

## 現在有効な前提
- 第2章「読まれなかった港」の設計は重要だが、章量産基盤ができるまで開始しない決定である。

## 残リスク
- 基盤前に設計を進めると、schemaで表現できない前提を設計へ埋め込む。

## 次の行動
- HG-0108完了後にblockedを解き、Issue #140の設計再開条件を確認する。

## 要点

第2章「読まれなかった港」の設計は重要だが、章量産基盤がないまま進めると個別実装が増える。共通章状態・章schema v2・lintができてから戻る。
