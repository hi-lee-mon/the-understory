---
{
  "id": "HG-0346",
  "title": "宝箱戦利品設計のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #160の宝箱戦利品の正典枠構成と生成方式をx-highへ渡す自己完結TODOを整備する",
  "priority": 142,
  "issues": [
    160,
    448
  ],
  "prs": [
    449
  ],
  "refs": [
    "work/todo/xhigh_loot_chest_design_160.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_loot_chest_design_448_2026-12-20.md",
    "docs/14_items_crafting.md",
    "docs/38_numeric_tables/04_mobs_economy.md",
    "docs/42_risk_register.md",
    "mod/src/main/java/com/understory/village/LootChestService.java",
    "mod/src/main/java/com/understory/content/UnderstoryContentManager.java"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0205"
    }
  ]
}
---

# 宝箱戦利品設計のx-high TODO

## 現在有効な前提
- Issue #160は宝箱・loot table・経済収支・multiplayer開封状態・save schemaを跨ぐためx-highへ委譲する。
- `work/todo/xhigh_loot_chest_design_160.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでIssue #160の設計変更・schema拡張・宝箱UI実装・loot table意味変更へ着手しない。
- 現行 `LootChestService` と `validateLootTables` は数値構造の多くを既に実装/検査しているが、pool意味・per-player解釈・UI・経済収支は未確定である。
- R-53は未解消のrealized課題であり、TODO作成で解消扱いにしない。

## 残リスク
- TODOは設計を代行しない。現行実装を正典追認するか修正するかはx-high完了まで未確定である。
- 既存実装の明確なbug修正は別Issueで進められるが、意味変更との境界を誤ると設計競合が起きる。

## 次の行動
- 完了済み。参照のみ。x-highへは `work/todo/xhigh_loot_chest_design_160.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

Issue #160はグリーンフィールドではない。現行mainにはloot table schema・static validation・決定論seed・per-player開封記録がある。設計の中心は、これらを正典として追認するか、per-player開封・pool内容・直接付与/UI・経済収支のどこを修正するかである。

## 完了条件

- `work/todo/xhigh_loot_chest_design_160.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #160へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #448 close/risk受入が完了する（PR #449で完了）
