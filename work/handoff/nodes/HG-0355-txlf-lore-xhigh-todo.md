---
{
  "id": "HG-0355",
  "title": "TX-LF実文着地のx-high TODO",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #179のTX-LF系実文着地をx-highへ渡す自己完結TODOを整備する",
  "priority": 180,
  "issues": [
    179,
    471
  ],
  "prs": [
    472
  ],
  "refs": [
    "work/todo/xhigh_txlf_lore_landing_179.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_txlf_lore_todo_471_2026-12-20.md",
    "docs/52_lore_fragments.md",
    "docs/64_research_lore_fragments.md",
    "docs/67_next_regions/README.md",
    "docs/67_next_regions/burning_landfill.md",
    "docs/67_next_regions/landfill_inhabitants.md",
    "docs/67_next_regions/lost_boundary.md",
    "docs/67_next_regions/l3_connection.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "implements",
      "target": "HG-0204"
    },
    {
      "rel": "references",
      "target": "HG-0200"
    }
  ]
}
---

# TX-LF実文着地のx-high TODO

## 現在有効な前提

- `work/todo/xhigh_txlf_lore_landing_179.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでTX-LF実文・採番・docs/52/docs/64追加を変えない。
- docs/52にはTX-LF実文行が0件で、`TX-LF-GRF01` は承認項の説明としてだけ出る。
- docs/52 §0.2は採番正本をdocs/64 §4と書くが、docs/64 §4は個別TX-ID台帳ではない。この矛盾はx-highの初回論点である。
- `TX-LF-GRF01`「流れは逆を向いている。」は承認済み確定文で改変しない。

## 残リスク

- TX-X系はdocs/67 READMEの手渡しに含まれるが、Issue #179の題名はTX-LF系なので範囲境界が未確定である。
- 実文はテストで正しさを判定できず、制作・レビュー・横断レビュー・独立検証を分けないと文体や正典矛盾を見落とす。
- 実文Issueだけを起票しても、文章設計をmain/通常エージェントへ移すだけになる。初回文案はx-highで確定する必要がある。

## 次の行動

- PR/CI/merge/Issue #471 close/risk受入を完了する。
- x-highへは `work/todo/xhigh_txlf_lore_landing_179.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

埋立て地の実文は、処理品として届いた人と物の怖さ・群像劇・ノミの正体伏線へ直結する。件数を埋めるのでなく、機構必須と探索報酬の必要十分な初回セットを正典整合つきで作る必要がある。

## 完了条件

- `work/todo/xhigh_txlf_lore_landing_179.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #179へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #471 close/risk受入が完了する
