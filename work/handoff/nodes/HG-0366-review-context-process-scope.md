---
{
  "id": "HG-0366",
  "title": "review_contextのprocess境界修正",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "work/todo・work/audits・work/design・docs/42をprocess-handoff reviewへ届く境界へ揃えた",
  "priority": 2,
  "issues": [497],
  "prs": [498],
  "refs": [
    "scripts/review_context.py",
    "work/scrum/review_checklist.md",
    "work/audits/review_context_process_scope_497_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0365"
    }
  ]
}
---

# review_contextのprocess境界修正

## 現在有効な前提

- `work/todo/`・`work/audits/`・`work/design/`・`docs/42_risk_register.md` はprocess contextとしてproduct triggerから外し、process-handoff checklistを選択する。
- measurement・canon・chestなどの語を含むx-high TODO pathでも、product用D227/C7/C6ではなくprocess項目を出す。
- 再発型としてD256があり、process contextとprocess triggerを両方へ揃えることを要求する。

## 残リスク

- path heuristicは完全な意味分類ではない。新しい工程dirを追加するときは両定義へ入れる必要がある。
- `work/todo/` の内容は設計へ触れるが、product挙動を変えない変更はprocess review扱いである。

## 次の行動

- 完了済み。参照のみ。今後 `review_context.py` へ工程pathを足すときは、D256どおりprocess contextとtriggerの両方へ揃える。

## 要点

工程変更のPRでcore項目だけしか出ず、D123/D134/D136/E31などがレビューへ届かない構造を直した。修正はselectorの境界整理とselftest固定で、runtime game logicへ触れていない。

## 完了条件

- `work/todo/xhigh_queue.md` と `docs/42_risk_register.md` がprocess-handoff checklistを選択する
- `work/audits/`・`work/design/` も同じprocess境界へ揃う
- product語を含むtodo pathでproduct checklistを誤選択しない
- runtime pathへprocess-only項目を出さない
- selftest、checklist sync、fast/standard gateがPASSする

## 完了証跡

- `python3 scripts/review_context.py --selftest` PASS。
- `python3 scripts/check_review_checklist_sync.py` PASS。
- `python3 scripts/check_review_checklist_sync.py selftest` PASS。
- fast gate PASS（`/tmp/gate_fast_process_context.log`）。
- standard gate PASS（`/tmp/gate_standard_process_context.log`）。
- 詳細レビューは `work/audits/review_context_process_scope_497_2026-12-20.md`。
