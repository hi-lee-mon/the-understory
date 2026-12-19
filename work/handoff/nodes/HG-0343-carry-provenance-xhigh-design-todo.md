---
{
  "id": "HG-0343",
  "title": "携行証明設計のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "Issue #139の携行証明/復路フィルタ設計をx-highへ渡す自己完結TODOを整備する",
  "priority": 141,
  "issues": [
    139,
    439
  ],
  "prs": [
    440
  ],
  "refs": [
    "work/todo/xhigh_carry_provenance_139.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_carry_provenance_439_2026-12-19.md",
    "docs/32_system_specs.md",
    "docs/75_vertical_slice_implementation_design.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0205"
    },
    {
      "rel": "references",
      "target": "HG-0341"
    }
  ]
}
---

# 携行証明設計のx-high TODO

## 現在有効な前提

- Issue #139は正典解釈・save schema・component設計・multiplayer・UI説明責任を跨ぐため、mainで設計せずx-highへ委譲する。
- `work/todo/xhigh_carry_provenance_139.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでIssue #139および携行証明前提のIssue #138実装へ着手しない。
- 現行実装は汎用バニラ品へ携行証明を持たず、`ORIGIN`・`SALVAGE_OBJECT`・mod namespaceのない同種バニラ品は通常品として復路を通る。

## 残リスク

- TODOは設計を代行しない。x-highが比較と推奨を完了するまでS2-08/S2-09列は停止する。
- #138には携行品UIの非依存部分がありうるが、受入条件が容量/抜け道を含むため、証明前提の実装開始は止める。

## 次の行動

- 完了済み。参照のみ。x-highへは `work/todo/xhigh_carry_provenance_139.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

現実持込品と国側拾得品の区別は、stack component・台帳・ハイブリッドの比較だけでなく、分割/合併・block化・craft変換・エンダーチェスト・死亡/残置・multiplayer受け渡しまで決める必要がある。TODOはこれらの未決論点33件と、読む順・禁止事項・完了条件を持つ。

## 完了条件

- `work/todo/xhigh_carry_provenance_139.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #139へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #439 close/risk受入が完了する
