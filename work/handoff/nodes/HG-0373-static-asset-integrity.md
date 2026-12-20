---
{
  "id": "HG-0373",
  "title": "全asset来歴分類と参照整合lint",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "生成対象外assetをstatic manifestへ分類し、全asset coverageとblockstates/model/font参照をfast gateで確認する",
  "priority": 2,
  "issues": [511],
  "prs": [512],
  "refs": [
    "work/assets/static_asset_manifest.json",
    "work/assets/vanilla_reference_allowlist.json",
    "scripts/check_static_asset_integrity.py",
    "scripts/run-verification-gate.sh",
    "work/audits/static_asset_integrity_511_2026-12-20.md",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0113"
    }
  ]
}
---

# 全asset来歴分類と参照整合lint

## 現在有効な前提

- generated assetの正本は従来どおり `work/assets/generated_asset_manifest.json`。生成対象外assetの正本は `work/assets/static_asset_manifest.json`。
- 現行243 assetは generated 139件・static 104件でcoverageされ、未分類は0件である。Issue #513で派生TTF 3件はgenerated manifest側へ移り、static側はOFL本文を含む104件である。
- vanilla参照はbuild前fast gateでも確認できるよう、実在確認済みの `work/assets/vanilla_reference_allowlist.json` だけを許可する。

## 残リスク

- font生成のbyte再現性はIssue #513/HG-0374で扱う。vanilla allowlistは全件catalogではなく現行使用111件の台帳。新しいvanilla参照追加時はclient-extra jarで実在確認してentryを足す。
- model texture変数の継承解釈は完全なvanilla互換ではない。同じmodel内で書いたface texture変数は同じmodel内で定義するprojectルールなので、parent定義へ依存する複雑な継承を導入する場合はlint設計を再確認する。

## 次の行動

- 完了済み。参照のみ。font deterministic regenerationはHG-0374を参照する。

## 要点

静的asset manifestは generated/static の重複と未coverageをfailにし、project-authoredとthird-party-bundledを分ける。binaryとlicense本文はsha256でpinし、Rounded M+ fontは単純同梱ではなくproject派生fontとして記録する。参照lintは `understory:` のrepo内参照とallowlist済み `minecraft:` 参照だけを許可し、音声参照は既存 `check_audio_assets.py` へ残す。

## 完了条件

- `mod/src/main/resources/assets` 全件が generated/static のどちらか1系統でcoverされる
- 静的asset lintとselftestがfast gateへ接続される
- vanilla参照の未登録・未使用entryを検出できる
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #511 closeが完了する

## 完了証跡

- `python3 scripts/check_static_asset_integrity.py check` PASS: `assets=243 generated=136 static=107 uncovered=0`
- `python3 scripts/check_static_asset_integrity.py selftest` PASS
- vanilla参照111件はclient-extra jarでmissing 0件（`/tmp/vanilla_verify_511.log`）
- handoff graph generate/check/selftest PASS（105node、warning 0件）
- standard gate PASS（asset再生成一致・build・公開package/evidence・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件、`/tmp/gate511_standard_after_review.log`）
- レビュー修正後fast gate PASS（`/tmp/gate511_fast_after_review.log`）
