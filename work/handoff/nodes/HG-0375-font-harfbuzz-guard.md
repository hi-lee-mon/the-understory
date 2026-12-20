---
{
  "id": "HG-0375",
  "title": "font HarfBuzz guard",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "font生成のoptional HarfBuzz差分をfast/standard検証で固定する",
  "priority": 2,
  "issues": [515],
  "prs": [516],
  "refs": [
    "scripts/check_asset_provenance.py",
    "scripts/generate_understory_fonts.py",
    "work/audits/font_harfbuzz_guard_515_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0113"
    },
    {
      "rel": "references",
      "target": "HG-0374"
    }
  ]
}
---

# font HarfBuzz guard

## 現在有効な前提

- font生成は `font.cfg[USE_HARFBUZZ_REPACKER] = False` でoptional HarfBuzz repackerを無効化する。
- fontToolsを使うfont generatorはcanonical importとguardを持つ。欠落はfast gateのasset provenance checkでfailする。
- standard gateのverify-regenerationはfake `uharfbuzz` をPYTHONPATHへ入れ、optional serializerが呼ばれたらsentinelとbyte不一致でfailする。

## 残リスク

- fake `uharfbuzz` は実出力再現ではなく、optional serializer利用を決定的に検出する罠である。fontTools内部API変更時は同じPRで更新する。

## 次の行動

- 完了済み。参照のみ。font生成やfontTools版を変えるときは、このnodeと監査のfake `uharfbuzz` 前提を先に確認する。

## 要点

Issue #513の修正は1行のguardへ依存する。fast側ではcanonical guardの存在を確認し、standard側ではfake `uharfbuzz` を注入して「uharfbuzzがある環境」を再現する。これにより、guard削除と `opts.harfbuzz_repacker=False` のような効かない指定の両方を防ぐ。

## 完了条件

- guard付きfont fixtureがpassし、guard欠落fixtureがfailする
- fake `uharfbuzz` 注入下のverify-regenerationが現行productionとbyte一致する
- 実効だけ壊した反例がsentinelまたはbyte不一致でfailする
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #515 closeが完了する

## 完了証跡

- `python3 scripts/check_asset_provenance.py check/selftest` PASS
- `python3 scripts/check_asset_provenance.py verify-regeneration` PASS（`/tmp/font_verify_fakehb_final2.log`）
- guard削除反例はstatic fail（`/tmp/font_verify_fakehb_negative.log`）
- 実効破損反例はfake serializer sentinelとcipher mismatchでfail（`/tmp/font_verify_fakehb_dynamic_negative.log`）
- handoff graph generate/check/selftest PASS（107node、warning 0件）
- closeout後fast gate PASS（`/tmp/gate515_fast_final.log`）
- standard gate PASS（asset再生成一致・build・公開package/evidence・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件、`/tmp/gate515_standard.log`）
