---
{
  "id": "HG-0364",
  "title": "x-high設計queue/prompt整備",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "14件のx-high設計TODOをローカルx-highへ順に渡すため、推奨順・lane・コピー用prompt・queue lintを整備した",
  "priority": 2,
  "issues": [493],
  "prs": [494],
  "refs": [
    "work/todo/xhigh_queue.md",
    "work/todo/xhigh_design_delegation.md",
    "scripts/check_xhigh_design_todos.py",
    "work/audits/xhigh_queue_493_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0361"
    }
  ]
}
---

# x-high設計queue/prompt整備

## 現在有効な前提

- `work/todo/xhigh_queue.md` はx-highへ渡す順番とlaneを示す coordination 文書で、設計の中身は書かない。
- `python3 scripts/check_xhigh_design_todos.py queue-status` が推奨順のINCOMPLETE/COMPLETEを表示する。
- queueは原則1本ずつ回す。同じlane内は同時に進めず、独立laneでもhandoff/STATEの結合衝突に注意する。
- fast gateのx-high lintは、TODOとqueueの網羅・重複・連番・必須案内を確認する。

## 残リスク

- 推奨順は運用推奨で、x-high側が新しい依存関係を見つけた場合はそちらを優先する必要がある。
- x-high TODOが実際に完了するかはローカルx-high運用次第で、R-65はまだ発火状態である。
- 並列起動時のhandoff/STATE結合衝突はqueueだけでは防げない。

## 次の行動

- 完了済み。参照のみ。ローカルx-highへはqueueの最初のINCOMPLETEを1件ずつ渡し、完了後にだけ対象実装Issueへ進む。

## 要点

x-high TODOは14件とも自己完結だが、索引だけでは「次にどれを渡すか」が分かりにくかった。queueへ推奨順・コピー用prompt・並列時のlaneを置き、ユーザーが毎回14件を読み比べなくて済むようにした。

queueが古くなると逆に混乱するため、fast gateでTODOとの網羅・重複・連番・必須案内を確認する。`queue-status` は進行中のINCOMPLETEをエラー扱いせず、ファイル欠損やstatus不正だけを異常として返す。

## 完了条件

- 現行14件のx-high設計TODOをqueueが漏れなく1回ずつ案内する
- 推奨順、依存/衝突の注意、コピー用prompt、完了後の確認手順がある
- 個別TODO本文と設計判断を変更しない
- lintがqueueの網羅・重複・存在しないpath・必須案内欠落を検出する
- fast/standard gateがPASSする

## 完了証跡

- `python3 scripts/check_xhigh_design_todos.py check` PASS。
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS。
- `python3 scripts/check_xhigh_design_todos.py queue-status` が14件を推奨順で表示しexit 0。
- fast gate PASS（`/tmp/gate_fast_xhigh_queue.log`）。
- standard gate PASS（`/tmp/gate_standard_xhigh_queue.log`）。
- 詳細レビューは `work/audits/xhigh_queue_493_2026-12-20.md`。
