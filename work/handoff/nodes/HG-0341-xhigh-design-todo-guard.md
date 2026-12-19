---
{
  "id": "HG-0341",
  "title": "x-high設計TODO参照guard",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "#399 TODOをmainへ揃え、x-high設計TODOの索引・status・完了証拠をfast gateで検査する",
  "priority": 142,
  "issues": [
    434
  ],
  "prs": [
    435
  ],
  "refs": [
    "work/todo/xhigh_design_delegation.md",
    "work/todo/xhigh_music_infrastructure_399.md",
    "scripts/check_xhigh_design_todos.py",
    "scripts/run-verification-gate.sh",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0003"
    },
    {
      "rel": "references",
      "target": "HG-0339"
    },
    {
      "rel": "references",
      "target": "HG-0340"
    }
  ]
}
---

# x-high設計TODO参照guard

## 現在有効な前提

- `work/todo/xhigh_music_infrastructure_399.md` をmainへ揃え、委譲索引のdangling referenceを解消する。
- `scripts/check_xhigh_design_todos.py` が索引先の存在、TODO索引漏れ、status項目、COMPLETE時の完了日/証拠、停止ゲートを検査する。
- fast gateでcheck/selftestを実行する。

## 残リスク

- #399の設計本体docs/80とADR-0012はx-high設計ブランチ上の作業中資料で、mainへは着地していない。TODOはその旨を明示する。
- lintは運用形状を見るだけで、設計内容の正しさは保証しない。

## 次の行動

- PR/CI/merge/Issue #432とは別にIssue #434を完了処理する。
- 今後x-high TODOを追加したら索引とstatusを同時に更新する。

## 要点

ユーザーへ「TODO pathを渡せばx-highが動く」と約束した運用では、入口ファイルがmainに無いと再開できない。#399のTODOをmainへ抽出し、設計本体はx-highブランチへ残す境界を明記した。

D243として、案内索引だけが先行して本体がmerge targetへ無い型をchecklistへ登録した。

## 完了条件

- 委譲索引の全TODO参照がmainに存在する
- x-high TODOの索引漏れ・status欠落・COMPLETE証拠欠落をlintで検出できる
- fast gate PASS
- PR/CI/merge/Issue close/risk受入が完了する
