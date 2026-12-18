---
{
  "id": "HG-0314",
  "title": "結末の欠片personal_instance",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "personal_instance layerを導入し、Chapter 1 END01〜04を未取得者全員が拾える個別取得へ修正。全件回帰まで完了",
  "priority": 2,
  "issues": [374, 140],
  "prs": [377],
  "refs": [
    "mod/src/main/java/com/understory/salvage/SalvageObjectEntity.java",
    "mod/src/main/java/com/understory/salvage/SalvagePickupService.java",
    "mod/src/main/java/com/understory/salvage/ContentPlacementService.java",
    "mod/src/main/java/com/understory/salvage/ContentPlacementData.java",
    "mod/src/main/java/com/understory/verify/Vs16SalvageObjectVerification.java",
    "mod/src/main/java/com/understory/verify/Vs37RestartPersistenceVerification.java",
    "docs/79_chapter02_slice_implementation_plan.md",
    "docs/32_system_specs.md",
    "docs/38_numeric_tables/04_mobs_economy.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    },
    {
      "rel": "references",
      "target": "HG-0108"
    }
  ]
}
---

# 結末の欠片personal_instance

## 現在有効な前提
- `personal_instance`は配置1件・表示実体1つで、未取得者全員へ見え、取得者へだけ見えない。
- 取得の正本はentityでなく`ContentPlacementData.acquiredBy`。拾得しても表示実体は消さない。
- 現在のdatapack配置layerを正本にし、旧layerで保存されたentity NBTと表示品componentはcanonical materializeで昇格する。

## 残リスク
- 実client 2人での描画確認は未実施。server権威のbroadcast可否、tracking再評価、再起動永続性は自動検証済み。
- VS-37 fixtureは配置台帳全体を作り替えるため、END行はfixture注入で検証する。runtime serializationはVS-16のNBT往復が担う。

## 次の行動
- 完了済み。C2-03でChapter 2の結末欠片・定点ロア・個別素材へ同じlayerを使う。`shared_origin`とboss共有資源へは適用しない。

## 要点

- Chapter 1 END01〜04は`world_unique`から`personal_instance`へ移した。docs/16の古い共有層表記もN-ECO-802へ揃えた。
- 旧セーブの`taken_by`は取得証拠としてlazy migrationし、`acquiredBy`へ写したうえでterminal状態を消す。未取得者は再取得できる。
- 拾得直後は接続済みplayerだけchunk trackingを再評価し、静止ItemDisplayが本人clientへ残らないようにする。
- canonical採用した既存実体は無条件で再configureし、entity NBTだけ新しくcomponentが古い半端状態を残さない。
- 状態だけで変わる可視性のtracking再評価はD151、stale fixtureの恒真化防止はD152へ再発防止として追加した。

## 検証

- VS-16 pass=36 fail=0：2人取得、本人不可視、後参加者可視、満杯失敗、NBT往復、重複畳み込み、旧layer昇格。
- VS-37 verify pass=48 fail=0：`acquiredBy`再起動保持と旧`taken_by` lazy migration。
- 全件通常回帰42件ALL PASS、全件再起動回帰3件ALL PASS、fast/standard gate PASS。

## 詳細

受入条件・設計理由はIssue #374、レビューと回帰証跡はPR #377を参照する。リスク受入はdocs/42 R-56とRV-2026-12-17-10を参照する。
