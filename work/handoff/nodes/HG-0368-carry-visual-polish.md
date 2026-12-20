---
{
  "id": "HG-0368",
  "title": "名付けの台モデルと携行品アイコン仕上げ",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "名付けの台を低い祭壇の独自model/当たり/選択形へし、携行品4種を形で分かれる専用textureへした",
  "priority": 2,
  "issues": [501],
  "prs": [502],
  "refs": [
    "mod/src/main/resources/assets/understory/models/block/naming_stand.json",
    "mod/src/main/java/com/understory/crafting/NamingStandBlock.java",
    "scripts/generate_item_textures.py",
    "scripts/generate_block_textures.py",
    "work/audits/carry_visual_polish_501_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0359"
    }
  ]
}
---

# 名付けの台モデルと携行品アイコン仕上げ

## 現在有効な前提

- 名付けの台はvanilla anvilではなく、低い祭壇・開いた頁・名札で読める独自block modelを持つ。
- 名付けの台の当たり判定は低い祭壇だけだが、操作outlineは頁・名札まで含む。見えている部分を押して開けることを優先する。
- `picking_basket`・`salvage_pouch`・`salvage_pouch_large`・`salvage_pouch_expanded` はvanilla bundle textureを参照しない。
- 新しいblock/item textureは外部素材なしのprocedural生成へ載せ、manifestと再生成一致lintで固定する。

## 残リスク

- 実clientでの距離別・shader ON/OFFの見え方は未確認。公開前の章統合プレイテストで確認する。
- 村配置は回転を持たないため、将来向き違いの部屋へ置く場合は向き設計が必要。

## 次の行動

- 完了済み。参照のみ。block textureで破れや欠けを透明pixelへ頼る場合はD258を確認し、solid render layerなら不透明な色で描くかcutout登録まで行う。

## 要点

名付けの台は命名UIを開く前の世界内認知でも「修理/改名の金床」に見えないことが重要だった。低い祭壇と頁・名札で意味を持たせ、当たりだけでなく押せる範囲まで見た目へ揃えた。携行品はアイコン色違いではなく、用途と成長段階が編み目・袋口・補強帯・継ぎ目で分かる形にした。

## 完了条件

- `naming_stand.json` がvanilla anvil parentを持たない
- 当たり判定が低い祭壇で、操作outlineが頁・名札まで届く
- 携行品4種がvanilla bundleを参照せず、形で区別できる
- 生成textureがmanifest/再生成一致lintへ登録される
- VS-22/31/34とfast/standard gateがPASSする
- PR/CI/merge/Issue #501 close/risk受入が完了する

## 完了証跡

- VS-22 `pass=111 fail=0`、VS-31 `pass=48 fail=0`、VS-34 `pass=58 fail=0`。
- asset provenance check/verify-regeneration/selftest PASS。
- review checklist sync/selftest、review_context selftest PASS。
- fast gate PASS（`/tmp/gate_fast_visual501.log`）、standard gate PASS（`/tmp/gate_standard_visual501_final.log`）。
- 詳細レビューは `work/audits/carry_visual_polish_501_2026-12-20.md`。
