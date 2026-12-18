---
{
  "id": "HG-0200",
  "title": "第2章設計ゲート",
  "type": "workstream",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "Issue #140の第2章垂直スライス設計はdocs/79へ着地し、C2実装列はHG-0209へ移った",
  "priority": 140,
  "issues": [
    140,
    317,
    372,
    373,
    374
  ],
  "refs": [
    "docs/79_chapter02_slice_implementation_plan.md",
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
    },
    {
      "rel": "depends_on",
      "target": "HG-0114"
    },
    {
      "rel": "next",
      "target": "HG-0209"
    }
  ]
}
---

# 第2章設計ゲート

## 現在有効な前提
- #317と章量産基盤の依存は解消し、Issue #140の設計はdocs/79へ着地した。
- 第2章は物語・構造・ロア・ボス数値の正典が揃っているが、量産基盤側の地形/biome/個別層/開封/霧が不足している。

## 残リスク
- 第2〜4章同時解放ゲート、結末の欠片の個別層化、返信台帳の保存寿命はR-55〜R-57で監視する。

## 次の行動
- 完了済み。実装列はHG-0209を参照する。

## 要点

第2章「読まれなかった港」の垂直スライス設計は docs/79 が正本。端到端合格ライン、含める/含めない範囲、C2-01〜C2-09の分割、最初の実装Issue #372が定義された。第1章クリア後の到達制御はIssue #373、結末の欠片の既存不整合はIssue #374へ分離した。
