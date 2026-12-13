---
{
  "id": "HG-0105",
  "title": "配置台帳の索引化",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "配置146件の棚卸しと設計を完了。索引化→検証分離→ID正規化の3段階で実装し、次はHG-0105aの配置index",
  "priority": 50,
  "issues": [214, 215, 216, 217],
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

- Issue #215 HG-0105a：静的配置index、本番走査移行、動的台帳prefix検索、`text_style`、index負荷検証——**次の推奨着手**
- Issue #216 HG-0105b：検証配置の物理分離、test ID、suite単位有効化、配置lint
- Issue #217 HG-0105c：本番ID migration、SavedData/attachment schema migration、entity/item/NPC alias、hardcoded参照更新

HG-0105cはmigrationとrenameを同時に必要とするため1Issue/1PRのatomic migrationとし、commit単位でschema migration・rename・参照更新を分ける。

## レビュー結果

- 設計レビューr1：index粒度、AABB半径、test suite有効化、text_style、legacy alias境界を確定
- 設計レビューr2：宝箱key、小遭遇core ID、NPC/獣entity NBT、`MolderEconomyData`、nested ItemStack、動的remnant IDをmigration/対象整理へ追加
- チケットレビューr1/r2：依存順、world依存座標の責務、legacy allowlist正本、suite選択順、inactive test配置、merge規則、NPC tag可逆encodingを受入条件へ反映
