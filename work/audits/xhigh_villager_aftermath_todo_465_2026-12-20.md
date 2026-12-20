# 監査メモ — Issue #465 TX-VIL後続住人x-high TODO整備

対象: Issue #354のx-high設計TODO `work/todo/xhigh_villager_aftermath_spawn_354.md`

## レビュー1回目（自己完結性）

- 指摘: `mod/src/main/java/com/understory/verify/Vs22VillageSectionVerification.java` は存在せず、再開手順が自己完結しなかった。
- 対応: 実在する `Vs22VillageCoreVerification.java` へ修正した。
- 確認: `python3 scripts/check_canon_traceability.py check` は実際に実行でき、known gapを出しつつPASSすることを確認した。

## レビュー2回目（起票時症状と現在mainの分離）

- 指摘: canon traceability lintの実態を書かないと、x-highが正典本文自体の欠落と誤認する可能性があった。実際にはSER05〜07は「将来章スコープ」、SER11は「原案の守の村出現スポーン未実装」としてknown gap登録済みである。
- 指摘: 村actorが共有1人なら、binder/witnessだけでなく、綴っていない者・offlineだった者・後発加入者へ初回説明をどう出すかが残る。
- 対応: lintのknown gap実態と、後発加入者を含むmultiplayer説明の未決論点を追加した。

## レビュー3回目（既存effectの実装境界）

- 指摘: 既存 `rescuer_move` はchapter JSONに`rescuer`/`destination` configがあるように見えるが、handler本体は月見翁と農園へhardcodeされ、effect idも固定だった。SER05〜07へそのまま再利用できると読ませるのは誤りだった。
- 指摘: `lighthouse_keeper_move` はhidden entityを強制的にENTITY_TICKINGまで読み込む。SER11で同じ方法を取るかは、性能と保存意味の両面で比較が必要だった。
- 対応: hardcode境界・config駆動化・migration/挙動保存・強制読込の比較をTODOへ追加した。

## 機械確認

```text
x-high design todo check passed: 12 todo(s)
x-high design todo selftest passed
content definitions check passed: 6 chapters, 5 preview definitions
content definitions selftest passed: 51 bad examples failed as expected
canon traceability lint passed: canon=104 lore=43/42 placements=56/56
save schema check passed: 20 SavedData, 10 attachments
TODO内repo参照欠落: 0件
```

## 判断

- 本IssueはTODO・索引・監査・引き継ぎだけを整備するpackagingであり、runtime game logic・保存schema・measurement contract・content registry形状を変更しない。
- 全件通常/再起動回帰は不要。fast gateで十分。
- Issue #354の本体結論はx-highでの設計まで保留する。K5の村同行は承認済みなので再審議せず、実装設計だけを詰める。
- PR: #466
