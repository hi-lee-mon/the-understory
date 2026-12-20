---
{
  "id": "HG-0345",
  "title": "拾得鍛錬台製作設計のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "Issue #157の拾得鍛錬台の正典製作手続をx-highへ渡す自己完結TODOを整備する",
  "priority": 143,
  "issues": [
    157,
    445
  ],
  "prs": [
    446
  ],
  "refs": [
    "work/todo/xhigh_salvage_forge_crafting_157.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_salvage_forge_crafting_445_2026-12-19.md",
    "docs/14_items_crafting.md",
    "docs/38_numeric_tables/02_gear_devices.md",
    "docs/75_vertical_slice_implementation_design.md",
    "docs/42_risk_register.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0205"
    },
    {
      "rel": "references",
      "target": "HG-0343"
    }
  ]
}
---

# 拾得鍛錬台製作設計のx-high TODO

## 現在有効な前提
- Issue #157は正典コスト・制作体系・素材供給章・JEI案内・save/schemaを跨ぐためx-highへ委譲する。
- `work/todo/xhigh_salvage_forge_crafting_157.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでIssue #157実装へ着手しない。
- R-52は未解消のrealized課題であり、TODO作成で解消扱いにしない。

## 残リスク
- TODOは設計を代行しない。制作手続・供給章・JEI案内・save/schemaはx-high完了まで未確定である。
- #139携行証明が材料の登録/由来消費へ影響しうるため、両設計の完了後に境界確認が必要である。

## 次の行動
- 完了済み。参照のみ。x-highへは `work/todo/xhigh_salvage_forge_crafting_157.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

正典コストは没の板材×6＋没の鉄材×3＋没の歯車×1で、総材料10個はバニラ3x3へ正確に乗らない。現行の拾得鍛錬recipeも個数を持たないIngredientなので、制作手続だけでなくデータ表現まで比較する必要がある。

## 完了条件

- `work/todo/xhigh_salvage_forge_crafting_157.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #157へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #445 close/risk受入が完了する（PR #446・main 345f4dfで完了）
