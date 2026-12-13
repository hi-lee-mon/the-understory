---
{
  "id": "HG-0105",
  "title": "配置台帳の索引化",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "HG-0105aの配置indexと本番走査移行は完了。次はHG-0105bの検証配置物理分離",
  "priority": 50,
  "issues": [214, 215, 216, 217],
  "prs": [218, 219],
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
      "target": "HG-0104"
    },
    {
      "rel": "next",
      "target": "HG-0106"
    }
  ]
}
---

# 配置台帳の索引化

## 要点

監査問題05。配置146件（本番137・検証専用9）を棚卸しし、chunk読込・tick・接触判定が全件走査へ依存していることを確認した。第2章量産前に、索引化・検証分離・ID正規化を別Issueで実装する。

## 設計結果（Issue #214）

推奨案は案B「索引化→検証分離→ID正規化」の3段階。正典変更は不要。主要契約は次のとおり。

1. reload時にimmutableな `PlacementIndex` を作り、`(dimension,chunk)` / `(dimension,type)` / `(dimension,type,subject)` / 半径AABBのchunk集合で引く
2. indexへ入れる座標は静的anchor/positionの基準座標。環境看板や構造物のworld依存補正はruntimeへ残す
3. 動的配置台帳は順序付きkeyでprefix範囲検索へ寄せ、初版ではSavedData file schemaを変えない
4. 検証配置は `placements_test/test/<suite>/` へ物理分離し、`verification_id` とsuite一致時だけmaterializeする。test IDはsave alias対象外
5. `_grf` のようなID substringへ表示意味を残さず、`text_style` をJSON schemaへ出す
6. 本番IDは `vs*`/`s206*` から `chapter01/<area>/...` へ移し、SavedData/attachment/entity NBT/item component/NPC tagまでmigrationする
7. `s202*` remnant既存terminal行は履歴として残し、新規生成だけ `ContentPlacementIds` 経由へ集約する

## 実装Issue分割

- Issue #215 HG-0105a：静的配置index、本番走査移行、動的台帳prefix検索、`text_style`、index負荷検証——**完了（PR #219）**
- Issue #216 HG-0105b：検証配置の物理分離、test ID、suite単位有効化、配置lint——**次の推奨着手**
- Issue #217 HG-0105c：本番ID migration、SavedData/attachment schema migration、entity/item/NPC alias、hardcoded参照更新

## HG-0105aの実装結果（Issue #215 / PR #219）

静的anchor/position基準座標を持つimmutable `PlacementIndex` をreload時に `ContentData` と原子差し替えし、chunk/type/type+subject/半径AABBの問合せを本番走査へ適用した。動的配置台帳は順序付きkeyのprefix範囲検索へ移し、file schemaはv4のまま。`text_style` は配置schemaへ追加し、`_grf` substring判定を除去した。宝箱については台帳の実体化座標逆引きを追加し、datapack変更後に静的indexのchunk外へ残った既存宝箱でも報酬判定を維持する。

検証は VS-38（`pass=23 fail=0`）で1000件synthetic fixtureの件数境界・負座標chunk・subjectなし/空文字・codec roundtrip・逆索引を固定。通常回帰10件と再起動回帰 `vs35/vs37` はALL PASS。再発防止D67〜D70をchecklistへ追加済み。

HG-0105cはmigrationとrenameを同時に必要とするため1Issue/1PRのatomic migrationとし、commit単位でschema migration・rename・参照更新を分ける。

## レビュー結果

- 設計レビューr1：index粒度、AABB半径、test suite有効化、text_style、legacy alias境界を確定
- 設計レビューr2：宝箱key、小遭遇core ID、NPC/獣entity NBT、`MolderEconomyData`、nested ItemStack、動的remnant IDをmigration/対象整理へ追加
- チケットレビューr1/r2：依存順、world依存座標の責務、legacy allowlist正本、suite選択順、inactive test配置、merge規則、NPC tag可逆encodingを受入条件へ反映
