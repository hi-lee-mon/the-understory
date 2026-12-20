---
{
  "id": "HG-0365",
  "title": "x-high queueの自律起動",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "x-high queueをpath 1つで渡せる起動文書へ強化し、先頭INCOMPLETEを1件だけ選ばせる運用をlintで固定した",
  "priority": 2,
  "issues": [495],
  "prs": [496],
  "refs": [
    "work/todo/xhigh_queue.md",
    "work/todo/xhigh_design_delegation.md",
    "scripts/check_xhigh_design_todos.py",
    "work/audits/xhigh_queue_bootstrap_495_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0364"
    }
  ]
}
---

# x-high queueの自律起動

## 現在有効な前提

- ユーザーは `work/todo/xhigh_queue.md` 内のコピー用promptをそのままローカルx-highへ渡せる。pathの差し替えは不要。
- x-highはmainをfast-forward最新化できたことを確認してから `queue-status` を使い、推奨順の最初のINCOMPLETEを1件だけ選ぶ。選んだTODOの読む順番・禁止事項・停止ゲート・完了条件へ従う。
- x-highは実装せず、1件の設計完了または中断報告をしたら停止する。次のTODOへ自動で進まない。
- `queue-status` はqueue契約（網羅・重複・番号順・起動手順・prompt本文）を検査してから状態を出す。

## 残リスク

- queueは手順を書けるが、x-highセッションの遵守を物理的には強制できない。完了証拠とlintで事後検出する。
- #399のように継続ブランチを持つTODOでは、個別TODOのブランチ指示が必要である。
- x-high TODO完了がまだ0件なので、R-65はまだ発火状態である。

## 次の行動

- 完了済み。参照のみ。ローカルx-highへはqueue内のpromptをそのまま渡し、1件終わるごとに結果を確認して次を回す。

## 要点

従来のqueueは人間が個別TODO pathをpromptへ埋め込む形だった。pathの写し間違いと順序取り違えを減らすため、queue自体がx-high向けの起動文書を持ち、先頭INCOMPLETEを1件だけ選ぶ手順へ変えた。

運用が壊れたまま回らないよう、fast gateのlintに加えて `queue-status` 自体もqueue契約を検査する。番号順乱れ・起動手順欠落・prompt本文欠落はselftestの悪例で検出できる。

## 完了条件

- x-highがqueueファイルを渡された場合の起動手順がある
- 先頭INCOMPLETEを1件だけ選び、複数TODOを同時に進めないことが明記されている
- 実装せず、個別TODOの読む順番・禁止事項・停止ゲート・完了条件へ従うことが明記されている
- 実装Issueが必要な場合と実装不要でcloseする場合の両方が明記されている
- ユーザー向けコピー用promptがqueue pathをそのまま渡す形になっている
- lint/selftest、fast/standard gateがPASSする

## 完了証跡

- `python3 scripts/check_xhigh_design_todos.py check` PASS。
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS。
- `python3 scripts/check_xhigh_design_todos.py queue-status` が14件を推奨順で表示しexit 0。
- 起動手順欠落の悪例で `queue-status` がexit 1を返すことを確認。
- fast gate PASS（最終 `/tmp/gate_fast_xhigh_queue_bootstrap_final2.log`）。
- standard gate PASS（最終 `/tmp/gate_standard_xhigh_queue_bootstrap_final2.log`）。
- 詳細レビューは `work/audits/xhigh_queue_bootstrap_495_2026-12-20.md`。
