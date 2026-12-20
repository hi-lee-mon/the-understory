---
{
  "id": "HG-0204",
  "title": "TX-LF実文着地の残件",
  "type": "workstream",
  "status": "pending",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる",
  "priority": 180,
  "issues": [
    179,
    471
  ],
  "refs": [
    "work/todo/xhigh_txlf_lore_landing_179.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0200"
    },
    {
      "rel": "references",
      "target": "HG-0355"
    }
  ]
}
---

# TX-LF実文着地の残件

## 現在有効な前提
- Issue #37から分離したTX-LF系実文はIssue #179で追跡し、docs/52への着地が残っている。
- `work/todo/xhigh_txlf_lore_landing_179.md` がx-high向け停止ゲートである。COMPLETEになるまでmainでは実文・採番を変えない。

## 残リスク
- ロア実装前に着地させないと、実文が設計だけに残りゲーム内体験へ落ちない。
- docs/52 §0.2とdocs/64 §4の採番正本の解釈が未整合で、x-highで先に解消する必要がある。

## 次の行動
- x-highへ `work/todo/xhigh_txlf_lore_landing_179.md` を渡し、次コンテンツ領域または該当ロアを実装する前にIssue #179を完了させる。

## 要点

Issue #37の設計は完了したが、docs/52へ渡すTX-LF実文だけ残っていたためIssue #179へ分離した。第2章量産の直前ではなく、次コンテンツ領域や該当ロアを実装する前に対応する。
