---
{
  "id": "HG-0201",
  "title": "S2-07書物/図鑑器の保留中設計",
  "type": "workstream",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "S2-07設計はブランチ保存済み。x-highが現行mainへ安全に着地するための自己完結TODOを整備済み",
  "priority": 150,
  "issues": [
    137,
    173,
    174,
    175
  ],
  "refs": [
    "branch:devin/1797134592-s207-design",
    "docs/75_vertical_slice_implementation_design.md",
    "work/todo/xhigh_book_ui_patchouli_137.md"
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

## 現在有効な前提
- S2-07設計は `devin/1797134592-s207-design` に保存済みで、Issue #137と実装チケット #173/#174/#175 は未完了である。
- x-high再開用TODOは `work/todo/xhigh_book_ui_patchouli_137.md` にあり、現時点では `INCOMPLETE` である。
- checklist修復だけはPR #178でmainへ分離済みである。

## 残リスク
- 保存ブランチには設計とchecklist修復が混在しているため、そのままmergeすると重複や意図しない差分が入る。
- 旧保存設計は第2章実装前のため、結末・返信・音演出との整合をx-highで再検証しないと実装Issueが古いまま進む。

## 次の行動
- x-highへ `work/todo/xhigh_book_ui_patchouli_137.md` を渡し、設計本体だけを現行mainへ安全に着地させる。
- `COMPLETE` になるまで #173/#174/#175 の実装へ着手しない。

## 要点

S2-07設計は `devin/1797134592-s207-design` へ保存済み。Issue #137は未完了、実装チケット #173/#174/#175 は未着手。checklist修復だけはPR #178で分離済み。

## 再開時の注意

- ブランチに設計とchecklist修復が混ざっていたため、設計本体だけを cherry-pick または手作業で分ける
- Patchouli locked entryの静的メタデータ漏洩とoptional dependency隔離は、修復済みchecklist C34/D36でレビューする
