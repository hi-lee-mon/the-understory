# 監査: handoff生成物のmerge conflict自動解消 (Issue #579)

## 熟考3問

1. **なぜやらないといけないか**——STATE.md/INDEX.mdはnodes/から再生成される完全な派生ファイルで、merge時の正解は一意に定まる。にも関わらず並行PRで毎回textual conflictし（#561/#562で発生）、手作業でcheckout+再生成していた。派生ファイルのconflict解消は本質的に機械的手続きであり、人手は純粋な摩擦。さらに深刻な問題として、textual mergeが**成功してしまう**場合にentries重複などの構造破損を黙って混入しうることを今回の検証で実際に再現した（INDEX.mdにHG-0394がpriority 3と4の両方で重複登場）。checkがfast gateで検出するにしても、破損した派生ファイルを直す手間は同じ。
2. **面白さへの寄与**——直接は寄与しない。並行開発の摩擦を消してプレイテスト発見→修正→closeoutの循环を速める工程基盤。
3. **どこで使われるか**——すべてのローカルmerge（PRのmain追従・並行PR解消）。blueprint initializeで新規cloneへ自動登録。

## 3案比較（Issue記載通り）

- **案A（採用）: merge driver + post-merge hook**——driver（再生成）でconflict自体を消し、hookで正しい内容へ修正する。
- 案B: CI自動解消bot——個人リポに過剰。却下。
- 案C: 生成物のgitignore化——session bootstrapが壊れる。却下。

## 実機検証で判明した設計制約（重要）

1. **ortはin-memoryでmergeする**——driver実行時点のworking treeのnodes/はmerge前の状態。driverによる再生成はconflictの無い清浄な内容だが**古い内容になりうる**ことを実機で確定（driverが見たHG-0394のpriorityは3、merge後の実際は4）。したがってdriverだけでは正解へ届かず、merge完了後にpost-merge hookで再生成する二段構成が必須。
2. **post-merge hook内でamendは不可能**——MERGE_HEADが残っており `fatal: You are in the middle of a merge -- cannot amend`。amendではなく小さなfollow-up commitを載せる方式へ修正。
3. **それでもdriverはtextual mergeより厳密に安全**——textual mergeはentries重複の構造破損を黙って混入しうる（実機で再現）が、再生成は常にnodes/の一意の写像で、重複は原理的に入らない。

## 検証結果（/tmp/hgtest3での再現テスト——全件PASS）

- TEST1: 並行branch（別node変更）のmergeで、post-merge check が "generated files are up to date"——正しい内容へ自動で到達
- TEST2: INDEX.mdのentries重複なし（HG-0394が1件——textual mergeでは2件へ破損したことを対照確認済み）
- TEST3: working tree清浄——merge後に未commit残骸なし
- TEST4: 再生成commit「handoff生成物をmerge後のnodesから再生成」がhookにより自動作成
- driver未登録cloneではdefault textual mergeへ倒れるだけで従来挙動と同じ（graceful degradation——退化なし）
- ff mergeではmerge commitが無くhookは何もしない設計（pulled commitを書き換えない）

## チケットレビュー（3回）・実装レビュー

- チケットレビュー1: 案Aの登録コスト（cloneごとのconfig）を懸念——blueprint initializeでの自動登録と未登録時のgraceful degradationで相殺と判断
- チケットレビュー2: driver単独ではort in-memory制約で正解へ届かない可能性を指摘——実機検証で確定し二段構成へ設計修正
- チケットレビュー3: hookのamend方式を懸念——実機検証でgitが拒否することを確定しfollow-up commit方式へ修正
- 実装レビュー1: driver失敗時は非0で通常conflictへ倒す安全側倒れを確認
- 実装レビュー2: ff merge時にpulled commitを書き換えないガード（親2以上のmerge commitのみ）を確認
- 実装レビュー3: hookの再生成失敗時はexit 0で静かに諦める（merge自体を壊さない）ことを確認

## Devin Review対応（1回目——bug 3件・security 1件）

- SEC（hookが取り込んだPRのコードを実行する）→ 却下。個人リポで信頼できないPRをlocal mergeする運用がなく、仮にあっても直後のfast gate/buildで同じrepo scriptを権限実行するため追加攻撃面は実質ゼロ
- BUG（nodes以外conflict時にviewがstale）→ 却下。fast gateのcheckが確実に検出する設計上のbackstopで、手動解消運用はREADME記載済み
- BUG（未commit node編集が混入）→ 修正。nodes/のunstaged/staged差分があるときhookは自動commitせずcheckへ任せるガードを追加
- BUG（squash merge誤爆）→ 修正。MERGE_HEADの有無で真のmerge完了を判定し、squash/ff mergeでは発火しないよう変更。happy pathとsquash非発火を実機再検証済み

## 残リスク

- nodes/自体がconflictするmergeではhookが走らない（mergeが止まる）——この場合は従来通り手動解消後にgenerate。SCHEMA.md運用でカバー。
- blueprint initializeへの登録は次回snapshot buildから有効。既存session VMは手動で `bash scripts/setup_handoff_merge.sh` を1回実行する必要がある（本session VMは登録済み）。
