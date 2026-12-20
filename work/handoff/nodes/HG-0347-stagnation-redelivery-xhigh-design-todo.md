---
{
  "id": "HG-0347",
  "title": "淀み再配達設計のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #350の届かなかった物が淀みの窪地へ戻る一般規則をx-highへ渡す自己完結TODOを整備する",
  "priority": 143,
  "issues": [
    350,
    451
  ],
  "prs": [
    452
  ],
  "refs": [
    "work/todo/xhigh_stagnation_redelivery_350.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_stagnation_redelivery_451_2026-12-20.md",
    "docs/23_discard_grammar.md",
    "docs/38_numeric_tables/04_mobs_economy.md",
    "docs/42_risk_register.md",
    "mod/src/main/java/com/understory/discard/OriginDeliveryService.java",
    "mod/src/main/java/com/understory/discard/ChapterAffinityService.java",
    "mod/src/main/java/com/understory/trashbin/L1TrashBinService.java"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0319"
    },
    {
      "rel": "references",
      "target": "HG-0324"
    }
  ]
}
---

# 淀み再配達設計のx-high TODO

## 現在有効な前提
- Issue #350は配達法則・正典解釈・章アフィニティ・save schema・multiplayer層を跨ぐためx-highへ委譲する。
- `work/todo/xhigh_stagnation_redelivery_350.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでIssue #350の実装・save/schema・配達意味変更へ着手しない。
- Issue本文の現状認識は起票時点のものとして扱い、x-highは現行mainの7品ごとの実着弾先を再棚卸しする。
- `worn_farm_tool` は窪地の一品と通常素材でitem idを共有するため、item id列挙だけで淀み判定へ使えない。

## 残リスク
- 2〜3%のランダム着弾失敗はdocs/38/04で採用済みとされつつ条件文があり、正典解釈が未確定である。
- 記録上のchapterAffinityと実着弾先の二層構造を誤って統合すると、第2章配達や通常浜/座配達を壊す。

## 次の行動
- 完了済み。参照のみ。x-highへは `work/todo/xhigh_stagnation_redelivery_350.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

Issue #350は窪地7品の単純な復活配置ではない。正典が失敗に含めない不可分類・没素材・ゴミ箱・特大物と、構造的に届かない物を分ける必要がある。C2-03の章アフィニティrulesとS1の簡易 `destinationFor` が併存しているため、現行実装の再棚卸しが設計の入口である。

## 完了条件

- `work/todo/xhigh_stagnation_redelivery_350.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #350へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #451 close/risk受入が完了する（PR #452で進行中）
