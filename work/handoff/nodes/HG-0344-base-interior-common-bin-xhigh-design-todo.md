---
{
  "id": "HG-0344",
  "title": "拠点内装と共同箱設計のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "Issue #171の拠点内装/個別発見/共同箱・共同捨て場UI設計をx-highへ渡す自己完結TODOを整備済み",
  "priority": 142,
  "issues": [
    171,
    442
  ],
  "prs": [
    443
  ],
  "refs": [
    "work/todo/xhigh_base_interior_common_bin_171.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_base_interior_common_bin_442_2026-12-19.md",
    "docs/34_chapter_plots/01_moon_forest.md",
    "docs/52_lore_fragments.md",
    "docs/16_structures_dungeons.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0205"
    },
    {
      "rel": "references",
      "target": "HG-0310"
    },
    {
      "rel": "references",
      "target": "HG-0340"
    }
  ]
}
---

# 拠点内装と共同箱設計のx-high TODO

## 現在有効な前提
- Issue #171は正典解釈・内装配置・接触拾得・multiplayer権限・save/永続実体を跨ぐためx-highへ委譲する。
- `work/todo/xhigh_base_interior_common_bin_171.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでIssue #171実装へ着手しない。
- 共同箱は帰還フォールバックであり、UI化で素手右クリックの安全網を壊してはいけない。

## 残リスク
- TODOは設計を代行しない。配置数値・UI形態・権限分離はx-high完了まで未確定である。
- Issue #362の村宛配達も共同箱へ接続するため、操作設計は将来の調整点になりうる。

## 次の行動
- 完了済み。参照のみ。x-highへは `work/todo/xhigh_base_interior_common_bin_171.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

月見の小屋では頁・結末の欠片・摘み籠・草稿群・最新の手紙が近接配置されており、接触拾得で個別発見が崩れうる。共同箱は帰還・公共投入・将来の村宛配達が重なるため、UI化はcontainer化ありきで進めず、正典の共有施設意味と権限分離から決める必要がある。

## 完了条件

- `work/todo/xhigh_base_interior_common_bin_171.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #171へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #442 close/risk受入が完了する
