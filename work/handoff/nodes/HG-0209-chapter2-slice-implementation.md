---
{
  "id": "HG-0209",
  "title": "第2章垂直スライス実装列",
  "type": "workstream",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "docs/79を正本にC2-01地形基盤から第2章実装へ進める。ゲートと結末欠片bugは別Issueで潰す",
  "priority": 120,
  "issues": [
    372,
    373,
    374,
    140
  ],
  "refs": [
    "docs/79_chapter02_slice_implementation_plan.md",
    "docs/34_chapter_plots/02_unread_harbor.md",
    "docs/16_structures_dungeons.md",
    "docs/38_numeric_tables/03_bosses.md",
    "docs/38_numeric_tables/04_mobs_economy.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "depends_on",
      "target": "HG-0108"
    },
    {
      "rel": "implements",
      "target": "HG-0200"
    }
  ]
}
---

# 第2章垂直スライス実装列

## 現在有効な前提
- docs/79が第2章垂直スライスの設計正本で、最初の実装Issueは#372のC2-01地形/biome/導線基盤である。
- #373の進行ゲートは地形生成と切り分け、コンテンツ活性化前に決める。
- #374はChapter 1 END配置の既存bugで、C2-03の`personal_instance`基盤と同じ修正系に乗る。

## 残リスク
- R-55のゲート未決、R-56の結末欠片world_unique、R-57の返信台帳保存寿命を残したまま量産すると正典と保存運用を壊す。
- 地形・構造物・開封・ボスを1Issueへ結合するとレビュー不能になるため、docs/79のC2分割を崩さない。

## 次の行動
- Issue #140のPRを完了させた後、#372を実装する。並行優先度は#33で更新する。

## 要点

C2-01は地形・バイオーム・地表材・navigation route・環礁間接続の基盤。これがないと構造物・開封・ボス・結末の配置点を検証できない。C2-02以降はdocs/79の分割どおり、構造物、個別層/アフィニティ/配置、霧/開封/N-MOB-003、船ボス、結末/救出、返信、報酬、音/演出/マルチ/性能の順で進める。
