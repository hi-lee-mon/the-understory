---
{
  "id": "HG-0367",
  "title": "x-high継続ブランチのmain追従",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "継続ブランチ指定TODOでは設計前にそのブランチへmainを取り込む手順をqueueとlintへ固定した",
  "priority": 2,
  "issues": [499],
  "prs": [500],
  "refs": [
    "work/todo/xhigh_queue.md",
    "scripts/check_xhigh_design_todos.py",
    "work/scrum/review_checklist.md",
    "work/audits/xhigh_branch_freshness_499_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0366"
    }
  ]
}
---

# x-high継続ブランチのmain追従

## 現在有効な前提

- x-highはqueue実行前にmainを最新化し、継続ブランチ指定TODOを選んだら設計前にそのブランチへmainを取り込む。
- merge衝突が設計判断を必要とする場合は、最初の設計論点として記録して解消する。解消できない場合は `COMPLETE` にせず停止する。
- 再発型はD257として登録済みで、queue lintは継続ブランチ追従手順の欠落を検出する。

## 残リスク

- lintは手順の存在を固定できるが、x-highが実際にbranch freshnessを確認したかは実行証拠へ依存する。
- merge衝突のうち設計判断が必要なものは自動化できない。

## 次の行動

- 完了済み。参照のみ。継続ブランチ指定TODOをx-highが選んだら、設計前にブランチ freshness を確認する。

## 要点

#399継続ブランチはmainより351コミット遅れていた。運用整理としてmainをmerge済みだが、同じ状態が再発しないようqueue手順とlintへ固定した。設計内容そのものは変更していない。

## 完了条件

- queue起動手順へmain追従確認がある
- merge衝突の設計判断扱いが明記されている
- lint/selftestが手順欠落を検出する
- D257がchecklist本文・更新記録・triggerへ揃っている
- fast/standard gateがPASSする

## 完了証跡

- `python3 scripts/check_xhigh_design_todos.py check` PASS。
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS。
- `python3 scripts/check_xhigh_design_todos.py queue-status` PASS（INCOMPLETE 14 / COMPLETE 0 / INVALID 0）。
- `python3 scripts/review_context.py --selftest` PASS。
- `python3 scripts/check_review_checklist_sync.py` / `selftest` PASS。
- fast gate PASS（`/tmp/gate_fast_xhigh_branch_freshness.log`）。
- standard gate PASS（`/tmp/gate_standard_xhigh_branch_freshness.log`）。
- 詳細レビューは `work/audits/xhigh_branch_freshness_499_2026-12-20.md`。
