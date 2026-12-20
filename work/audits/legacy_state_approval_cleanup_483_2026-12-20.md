# Issue #483 旧STATE承認待ち棚卸し監査メモ

対象: HG-9001（2026-12-13時点のSTATE archive）の「未決事項（要ユーザー承認/回答）」。

## 方法

- HG-9001の未決欄だけを対象にした。
- 打ち消し線で完了済みと示された項目は再監査しない。
- 打ち消し線なしで残っている5系統を列挙し、現在のIssue状態・handoff node・正典docsへの接続を確認した。
- ユーザー承認を代行しない。明示承認の証拠がない項目を「承認済み」と書き換えない。

## 棚卸し結果

| 旧STATEの項目 | 現在の証拠 | 分類 | 現在の扱い |
|---|---|---|---|
| Blueprint/実機検証skillの更新提案 | HG-0206がblocked。blueprintと `minecraft-neoforge-client-testing` skill更新がDevin側承認待ちと記録されている | 現行有効 | HG-0206で追跡する。実機検証が必要になった時点で承認状態を確認し、未承認ならユーザーへ再提示する |
| GitHubセキュリティ設定の有効化 | HG-0207がblocked。dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionが所有者作業と記録されている | 現行有効 | HG-0207で追跡する。エージェントは設定を代行しない |
| Issue #1横断監査の判断2件（#38 close判断・#37残件の切り出し） | Issue #1/#37/#38は2026-12-13にclosed。HG-0300はTX-LF残件がIssue #179へ分離済みと記録する。Issue #179はopenで、x-high TODO `work/todo/xhigh_txlf_lore_landing_179.md` がある | 別Issue/nodeへ移行済み | 旧Issue #1の未決としては復活させない。TX-LFはIssue #179 / HG-0355で追跡する |
| Issue #39の要承認27件 | Issue #39はopen。HG-0202がblockedで、27件のユーザー承認待ちと記録されている | 現行有効 | HG-0202で追跡する。承認なしに正典確定や実装方針確定へ進めない |
| 再設計方向（docs/09）の承認待ち表記 | docs/09の方向は、後続の承認済み設計群とPhase 1実装の前提として広く消費されている。一方で、この棚卸しでは「再設計方向そのものを明示承認した」単独証拠は確認しなかった | 現行未決ではない（運用前提化した旧記録） | 「承認済み」とは書き換えない。旧STATEの承認待ちとしても復活させない。方向そのものを覆す場合は、新たな方向性変更としてユーザー判断が必要である |

## 実装レビュー1: 明示承認と運用前提の混同

初回整理では、再設計方向を「後続作業が進んだので承認済み」と書く案があった。これはユーザー承認権威を侵すため採用しない。明示承認の証拠がないまま承認済みへ書き換えず、「現行未決ではないが、方向変更には新たなユーザー判断が必要」とした。

## 実装レビュー2: Issue closeと残件移行の混同

Issue #37/#38がclosedであることだけでは、TX-LF残件が消えたことにならない。HG-0300でIssue #179へ分離済みであることを確認し、旧Issue #1の未決ではなく現行のIssue #179 / HG-0355で追跡する分類へ修正した。

## 実装レビュー3: 棚卸し結果の置き場所

監査ファイルだけへ書くと、次のエージェントが現行nodeへ辿れない。HG-0208を完了化し、現行有効な3系統についてHG-0202/HG-0206/HG-0207のrefsへ本監査ファイルを接続する必要がある。

## レビューチェックリスト通過結果

- C系: 正典を変更しない。再設計方向を明示承認なしに承認済みと扱わない。
- D系: 旧記録の現行前提化という誤り型を防ぐため、レビューchecklistへD255を追加する。
- E系: 検証はdocs/handoff/Issue状態の静的確認で足りる。runtime検証serverは不要。
- U系: 画面変更なし。

## 検証結果

- Issue状態確認: #1/#37/#38 closed、#39/#179 open
- `python3 scripts/handoff_graph.py validate` PASS（90 nodes / 0 warnings）
- fast gate PASS

## 全件回帰判断

runtime game logic・保存schema・measurement contract・content registryを変更しない。docs/workfileのみの変更なので、全件通常/再起動回帰は不要と判断する。

## 残件

- Blueprint/skill更新、GitHub security設定、Issue #39の27件は現行有効な外部/ユーザー判断待ちである。
- 再設計方向そのものを変更する判断が起きた場合は、この棚卸しで解決済み扱いにせず、新たな方向性決定としてユーザーへ提示する。
