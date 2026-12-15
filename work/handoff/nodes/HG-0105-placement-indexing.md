---
{
  "id": "HG-0105",
  "title": "配置台帳の索引化",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "配置index化・検証配置分離・本番配置ID migrationを完了し、配置台帳の全件走査とID混在を解消した",
  "priority": 50,
  "issues": [214, 215, 216, 217],
  "prs": [218, 219, 221, 223],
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

## 現在有効な前提
- 配置index化・検証配置分離・本番配置ID migrationは完了済みである。

## 残リスク
- 旧ID互換はmigration/aliasで支えているため、新規実装へ旧IDを広めてはいけない。

## 次の行動
- 完了済み。新規配置は正規IDとindex経路を使い、検証専用配置は分離する。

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
- Issue #216 HG-0105b：検証配置の物理分離、test ID、suite単位有効化、配置lint——**完了（PR #221）**
- Issue #217 HG-0105c：本番ID migration、SavedData/attachment schema migration、entity/item/NPC alias、hardcoded参照更新——**完了（PR #223）**

## HG-0105aの実装結果（Issue #215 / PR #219）

静的anchor/position基準座標を持つimmutable `PlacementIndex` をreload時に `ContentData` と原子差し替えし、chunk/type/type+subject/半径AABBの問合せを本番走査へ適用した。動的配置台帳は順序付きkeyのprefix範囲検索へ移し、file schemaはv4のまま。`text_style` は配置schemaへ追加し、`_grf` substring判定を除去した。宝箱については台帳の実体化座標逆引きを追加し、datapack変更後に静的indexのchunk外へ残った既存宝箱でも報酬判定を維持する。

検証は VS-38（`pass=23 fail=0`）で1000件synthetic fixtureの件数境界・負座標chunk・subjectなし/空文字・codec roundtrip・逆索引を固定。通常回帰10件と再起動回帰 `vs35/vs37` はALL PASS。再発防止D67〜D70をchecklistへ追加済み。

## HG-0105bの実装結果（Issue #216 / PR #221）

検証専用9件を `understory_content/placements_test/test/<suite>/` へ移し、IDを `understory:test/<suite>/...` へ変更。`verification_id` を配置schemaへ追加し、`understory.testPlacementSuite` → `VERIFY` → 明示 `understory.testPlacements=true` → legacy `understory.vs16placements` の順でsuiteを選ぶ。複数VERIFYや空白suiteは黙って選ばずfailし、test rootはsuite指定時だけloaderへ入る。

loaderは本番/test rootのID衝突・逆混入・`verification_id` 欠落・suite不一致をvalidation failにし、materialize本体とdeferred retryもinactive test配置を拒否する。NPC/獣監査はsuite-awareな `isPlacementActive` を使う。`work/schema/placement_legacy_ids.txt` にlegacy本番ID137件を固定し、`scripts/check_placement_index.py` がanchor解決・root混入・ID衝突・legacy ID新規追加・null配置をCI検査する。VERIFYなし通常起動では `placements=137 testPlacements=0 testPlacementSuite=none` をsmoke確認する。

検証は build/save schema/handoff graph/placement lint/8種悪例selftest/本番起動smokeがPASS。通常回帰は `vs16 pass=23 fail=0`、`vs35 pass=90 fail=0`、`vs20 pass=37 fail=0`、`vs28 pass=69 fail=0`、`vs38 pass=37 fail=0`、追加で `vs22/vs23/vs24/vs32/vs33` もALL PASS。再起動回帰 `vs35/vs37` はALL PASS。レビューで検出したsuite化後の直接 `verificationOnly` 判定、重複property優先順、null配置lint見逃しを修正し、D67更新・D71追加をchecklistへ記録した。

## HG-0105cの実装結果（Issue #217 / PR #223）

本番配置137件を `chapter01/drift_beach/`・`chapter01/village/`・`chapter01/moon_forest/`・`chapter01/moonlit_islet/` へrenameし、legacy 137件→canonical 137件のexact mappingを `PlacementIdMigration` へ固定した。lookup aliasは作らず、SavedData/attachment/entity NBT/item component/NPC tagのdecodeだけで一度だけ読み替える。`ContentPlacementData` v5、`PlayerDiscards` v4、`PlayerChapter01State` v2、小遭遇2件 v2、`MolderEconomyData` v2を実装し、mergeではUUID union・状態OR・早いtaken_at保持・canonical優先warn・住人攻撃回数maxを行う。村NPC tagは `~` + hex escapeの可逆encodingへ移行した。

配置IDの `hashCode` を使う獣巡回と宝箱抽選は `deterministicGameplayKey` で旧ID seedへ安定化し、配置lookup aliasには使わない。VS-24はclear/re-materializeする対象を月光環境3型だけへ限定し、構造物・宝箱・拾得物を検証で再生成しないようにした。`s202*` 既存rowは履歴として残し、新規生成だけ `spirit_material:` / `resident_stilled:` へ移した。

検証は build/save schema/handoff graph/配置lint/8種悪例selftest/VERIFYなし本番起動smokeがPASS。通常回帰11件は VS-20 pass37・VS-22 pass67・VS-23 pass90・VS-24 pass42・VS-28 pass69・VS-29 pass46・VS-31 pass47・VS-32 pass38・VS-33 pass42・VS-35 pass90・VS-36 pass74でALL PASS。再起動回帰は VS-35 first pass90/restart pass67・VS-37 write pass4/verify pass28でfail=0・exit=0・全dimension保存ログあり。レビュー指摘をD72〜D76としてchecklistへ追加した。

HG-0105cはmigrationとrenameを同時に必要とするため1Issue/1PRのatomic migrationとし、commit単位でschema migration・rename・参照更新を分けた。

## レビュー結果

- 設計レビューr1：index粒度、AABB半径、test suite有効化、text_style、legacy alias境界を確定
- 設計レビューr2：宝箱key、小遭遇core ID、NPC/獣entity NBT、`MolderEconomyData`、nested ItemStack、動的remnant IDをmigration/対象整理へ追加
- チケットレビューr1/r2：依存順、world依存座標の責務、legacy allowlist正本、suite選択順、inactive test配置、merge規則、NPC tag可逆encodingを受入条件へ反映
