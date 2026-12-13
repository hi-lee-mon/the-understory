---
{
  "id": "HG-0201",
  "title": "S2-07書物/図鑑器の保留中設計",
  "type": "workstream",
  "status": "pending",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-13",
  "summary": "S2-07設計はブランチ保存済み。監査フォロー後に、checklist以外の設計本体を安全に分解して戻る",
  "priority": 150,
  "issues": [
    137,
    173,
    174,
    175
  ],
  "refs": [
    "devin/1797134592-s207-design",
    "docs/75_vertical_slice_implementation_design.md"
  ],
  "links": [
    {
      "rel": "depends_on",
      "target": "HG-0101"
    },
    {
      "rel": "references",
      "target": "HG-0003"
    }
  ]
}
---

# S2-07書物/図鑑器の保留中設計

## 要点

S2-07設計は `devin/1797134592-s207-design` へ保存済み。Issue #137は未完了、実装チケット #173/#174/#175 は未着手。checklist修復だけはPR #178で分離済み。

## 再開時の注意

- ブランチに設計とchecklist修復が混ざっていたため、設計本体だけを cherry-pick または手作業で分ける
- Patchouli locked entryの静的メタデータ漏洩とoptional dependency隔離は、修復済みchecklist C34/D36でレビューする
