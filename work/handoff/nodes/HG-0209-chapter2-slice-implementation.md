---
{
  "id": "HG-0209",
  "title": "第2章垂直スライス実装列",
  "type": "workstream",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "C2-01地形基盤と#374のpersonal_instance修正は全件回帰まで完了。次は#373ゲート決定を経てC2-02構造生成へ進める",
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
- C2-01は実装済みで、地形feature、港biome/地表材、navigation route、月の林→港接続、VS-52、全件回帰まで揃った。
- #373の進行ゲートは地形生成と切り分け済みで、構造物やコンテンツ活性化へ入る前に決める。
- #374は完了し、`personal_instance`・`acquiredBy`正本・旧`taken_by` migrationがC2-03へ使える状態になった。

## 残リスク
- R-55のゲート未決とR-57の返信台帳保存寿命を残したまま量産すると正典と保存運用を壊す。R-56は#374で解消済み。
- 地形・構造物・開封・ボスを1Issueへ結合するとレビュー不能になるため、docs/79のC2分割を崩さない。

## 次の行動
- #373の推奨案をコンテンツ活性化前に固める。C2-02はその後に起票し、C2-03でHG-0314の`personal_instance`を使う。

## 要点

C2-01は地形・バイオーム・地表材・navigation route・環礁間接続の基盤。これがないと構造物・開封・ボス・結末の配置点を検証できない。C2-02以降はdocs/79の分割どおり、構造物、個別層/アフィニティ/配置、霧/開封/N-MOB-003、船ボス、結末/救出、返信、報酬、音/演出/マルチ/性能の順で進める。

## C2-01完了記録（2026-12-17）

- 地形feature `path` / `ellipse_flat` / `ellipse_rise` / `basin` を配置JSONへ追加し、Chapter 2はJavaの場所名分岐なしで生成する。
- `unread_harbor` biome、layout biome holder codec、港の地表材、navigation route 3件、月の林→港banked接続を実装した。
- 遠景はduplicateなdistant layoutを足さず、slice layout上の`view_landmark` anchorを正本にする。
- VS-52 pass=50 fail=0。全件通常回帰42件ALL PASS、全件再起動回帰3件ALL PASS、fast/standard gate PASS。
- 接続開始点はIssue例示の北東端より西へ寄せた。例示座標は摘み取りの丘の外周壁へ入り、中心線が70付近まで登って歩行不能になるため。arenaを壊さない西側土手を採用した。

## #374完了記録（2026-12-17）

- `personal_instance`を導入し、Chapter 1 END01〜04を未取得者全員が拾える個別取得へ修正した。
- 取得の正本は`ContentPlacementData.acquiredBy`で、旧`taken_by`はlazy migrationし、既存entity/componentもcanonical configureで昇格する。
- VS-16 pass=36 fail=0、VS-37 verify pass=48 fail=0、全件通常回帰42件・再起動回帰3件ALL PASS、fast/standard gate PASS。
- 詳細はHG-0314とPR #377を参照する。
