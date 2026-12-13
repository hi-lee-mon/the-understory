---
{
  "id": "HG-0112",
  "title": "配布・依存・公開パッケージ",
  "type": "release",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える",
  "priority": 120,
  "refs": [
    "docs/76_security_supply_chain.md",
    "docs/43_release_plan.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0111"
    },
    {
      "rel": "next",
      "target": "HG-0113"
    }
  ]
}
---

# 配布・依存・公開パッケージ

## 要点

監査問題16。公開前でよいが、第2章中に配布分離だけ先に済ませる。スパイク名残のmetadata、検証コードの同梱、依存配布、署名を整理する。

## 推奨方針

- dev-only検証と公開runtimeを分離する
- mod metadataを公開向けに整える
- LICENSES-AUDIOと第三者素材表示をjarへ含めるか決める
- Dependabot PR #62を依存更新の一環として再評価する
