# 監査メモ — Issue #462 装置記憶同一性x-high TODO整備

対象: Issue #239のx-high設計TODO `work/todo/xhigh_device_memory_identity_239.md`

## レビュー1回目（自己完結性）

- 指摘: `gh issue view 238 --comments` と書いていたが、#238はIssueではなくPRなので再開手順として誤りだった。
- 対応: `gh pr view 238 --comments` へ修正した。同型再発防止としてreview checklist D251へ登録する。
- 確認: TODO内repo参照欠落0件、HG-0106/HG-0205のhandoff path存在、`python3 scripts/check_xhigh_design_todos.py check` PASS、同selftest PASS、`python3 scripts/check_content_definitions.py check` PASS、`python3 scripts/check_save_schema.py check` PASS。

## レビュー2回目（正典と実装の分離）

- 指摘: 「個別記憶」が保存層の個別データに見える書き方だと、`OriginDeliveryData` が共有層台帳である事実と混ざる。gameplay意味の個体性と保存層を分ける必要があった。
- 指摘: 他人投入を正典が許す以上、装置共有容量を他人投入で圧迫し、先住者のactive memoryをdegradeできるかもしれない。容量リセット抜け道だけでなくグリーフィング側も比較が必要だった。
- 対応: 個別記憶の意味を明記し、他人投入と容量競合の未決論点を追加した。レビュー観点にもmultiplayer容量圧迫を追加した。

## レビュー3回目（migrationと起票運用）

- 指摘: ownerや箱個体IDを新しいdevice identityへ足す案では、既存recordに復元材料がない可能性がある。単に「migrationできるか」と書くだけでは不十分だった。
- 指摘: 実装Issue起票時のチケットレビュー回数が2回になっており、プロジェクトの3回運用とずれていた。
- 対応: legacy key維持・一度だけ位置/装置種で引き継ぐ・救済不能判断の比較を未決論点へ追加し、チケットレビュー最低3回へ修正した。

## 機械確認

```text
x-high design todo check passed: 11 todo(s)
x-high design todo selftest passed
content definitions check passed: 6 chapters, 5 preview definitions
save schema check passed: 20 SavedData, 10 attachments
TODO内repo参照欠落: 0件
```

## 判断

- 本IssueはTODO・索引・監査・引き継ぎだけを整備するpackagingであり、runtime game logic・保存schema・measurement contract・content registry形状を変更しない。
- 全件通常/再起動回帰は不要。fast gateで十分。
- Issue #239の本体結論はx-highでの設計とユーザー承認まで保留する。
- PR: #463
