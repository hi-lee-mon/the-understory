---
{
  "id": "HG-0201",
  "title": "S2-07書物/図鑑器設計の着地完了",
  "type": "workstream",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-27",
  "summary": "S2-07設計はx-highにより現行mainのdocs/75 §3.44へ着地済み。実装はHG-0420で追う",
  "priority": 150,
  "issues": [
    137,
    173,
    174,
  175
  ],
  "refs": [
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
    },
    {
      "rel": "references",
      "target": "HG-0420"
    }
  ]
}
---

# S2-07書物/図鑑器設計の着地完了

## 現在有効な前提
- S2-07設計はdocs/75 §3.44へ着地済みで、TODO `work/todo/xhigh_book_ui_patchouli_137.md` は `COMPLETE` である。
- 旧保存ブランチ `devin/1797134592-s207-design` は参照用のまま残り、mergeもrebaseもしない。
- Issue #137には設計完了コメントがあり、#173/#174/#175の本文は最新設計へ更新済みである。

## 残リスク
- 旧ブランチの§3.36は番号マスキング等の前提誤りを含む旧版のため、参照する場合は必ず現行の§3.44と照合する。

## 次の行動
- 完了済み。実装の追跡はHG-0420を参照する。

## 要点

2026-12-27のx-highセッションで、保存済みS2-07設計をPatchouli 1.21.1-93-NEOFORGEのソース実測と現行mainへ照合し、前提誤り3点（locked項の番号マスキング・環境別アイテム分岐・PlayerDiscards同期済み前提）を訂正してdocs/75 §3.44へ着地させた。review_checklistへD281/D282を追加。

## 詳細

設計の確定内容と旧設計からの差分はIssue #137の設計完了コメント（2026-12-27）と docs/75 §3.44 を参照。実装の初手は Issue #173。
