# x-high queue自律起動監査 — Issue #495 / 2026-12-20

対象: R-65の追加緩和。queue本体をローカルx-highへpath 1つで渡せる起動文書へ強化した。

## 設計判断

- queueは coordination の正本のままにし、設計内容は個別TODOへ残す。x-high向け起動手順は「どのTODOを選び、どこへ従うか」だけを書く。
- x-highは先頭INCOMPLETEを1件だけ完了して停止する。14件連続実行や並列実行を許可すると、コンテキスト肥大・handoff/STATE衝突・途中失敗時の再開点不明瞭が大きいためである。
- ローカルx-highの自動起動scriptは作らない。セッション起動・課金・ユーザー確認をrepo scriptへ持ち込まない。
- コピー用promptはpath差し替え不要にし、`work/todo/xhigh_queue.md` をそのまま渡す形にする。個別TODO pathの写し間違いを減らすためである。

## 実装レビュー記録

- 1回目：queue行が番号順でないと、Markdown sourceと`queue-status`の「先頭」がずれうる点を修正した。番号順乱れをlintで検出し、status表示も番号順へ揃えた。
- 2回目：番号順乱れのselftestが同時に重複違反を起こし、別理由で検出しても通りうる点を修正した。悪例は単独故障へ絞った。
- 3回目：`queue-status`がparseだけを見て、起動手順やprompt欠落のあるqueueでも正常終了しうる点を修正した。queue契約全体を検査してから状態を出すようにした。
- 追加確認：委譲索引はqueueを「見る」だけの説明で、path 1つで渡せることが分からなかった。コピー用promptをそのまま渡せることを明記した。
- checklist照合：C4（正の経路）・D120（入力validate）・D230（判定複写防止）・E5（自明な検査化防止）・E26（否定系fixture）を確認した。新しい繰り返し型はなく、checklist追記は不要と判断した。
- Devin Review指摘2件を確認し、実害があるため修正した。#399のような別ブランチ指定TODOでは、完了後に同じ作業場所からqueueを再開できず、merge前に同じTODOを再選択しうる。未commit変更がない場合はmainへ戻す手順と、merge前はqueue上未完了である旨を追加した。さらに、GitHub側で設計PRをmergeしても手元mainが古いままだと完了済みTODOを再選択するため、queue実行前にmainをfast-forward最新化し、できなければ停止する手順を追加した。

## 検証

- `python3 scripts/check_xhigh_design_todos.py check` PASS。14件が索引・queue双方で一致
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS。起動手順欠落・prompt本文欠落・番号順乱れ・重複・連番欠落を検出
- `python3 scripts/check_xhigh_design_todos.py queue-status` PASS。14件を推奨順で表示しexit 0
- 起動手順を一時的に消した悪例で `queue-status` がexit 1・`x-high queueのx-high向け起動手順が欠けています` を出すことを確認し、直後に復元した
- fast gate: PASS（最終 `/tmp/gate_fast_xhigh_queue_bootstrap_final2.log`）
- standard gate: PASS（最終 `/tmp/gate_standard_xhigh_queue_bootstrap_final2.log`）
- runtime game logic・保存schema・measurement contract・content registryを変更しないため、全件通常回帰・再起動回帰は不要と判断した

## 残リスク

- queueは強い手順を書けるが、x-highセッションの遵守を物理的には強制できない。完了証拠とlintで事後検出する。
- #399のように継続ブランチを持つTODOでは、個別TODOのブランチ指示が必要である。queueはその判断を代行しない。
- x-high TODO完了がまだ0件なので、R-65はまだ発火状態である。

## 結論

Issue #495の受入条件を満たす。ユーザーはqueue内のpromptをそのままローカルx-highへ渡せば、先頭INCOMPLETEを1件だけ選ばせられる。R-65の確率低下は最初のTODO完了が出てから判断する。

## PR

- PR #496: x-high queueをpath 1つで実行開始できるようにする
