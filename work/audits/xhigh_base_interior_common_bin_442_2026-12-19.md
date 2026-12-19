# Issue #442 実装レビュー監査 — x-high TODO整備（拠点内装・共同箱）

## 対象

- `work/todo/xhigh_base_interior_common_bin_171.md`
- `work/todo/xhigh_design_delegation.md`

## 実装レビュー第1回

### 指摘

1. TODO参照の `Vs35VillageStructureVerification.java` は実在しない。正しくは `Vs35StructureVillageVerification.java`。
2. 委譲索引が要求する「現在の決定案」が独立節としてなく、x-highが初期仮説を組み立てる負荷が残る。

### 対応

- VS-35参照を実在fileへ修正した。
- `## 2.5 現在の決定案` を追加し、配置lint・接触拾得維持・共同箱の読み物型/限定UI候補・帰還操作分離を反証可能な初期仮説として明示した。

## 実装レビュー第2回

### 指摘

1. 月見の小屋配置と共同箱UIはどちらもlayer・配置台帳・永続実体寿命へ触れるが、TODOの実装参照に `ContentPlacementService` / `ContentPlacementData` / `PersistentEntityLifecycleService` がなかった。
2. 共同捨て場の他人由来物は「宝物/由来」の正典と接続する必要があるのに、`docs/14_items_crafting.md` が読み順へなかった。
3. 構造template側を見ずにUI操作だけ決めると、雨避け・回収動線・帰還時の閉じ込めを見落とす。

### 対応

- `ContentPlacementService.java`・`ContentPlacementData.java`・`PersistentEntityLifecycleService.java`・`VillageContentService.java`・`TemplateStructureBuilder.java`・`docs/14_items_crafting.md` を読む順へ追加した。

## 実装レビュー第3回

### 指摘

1. TODOが「共同箱をcontainer化しない」方向へ強く寄りすぎると、x-highの選択肢比較が形骸化する。
2. #362村宛配達も共同箱を使うため、#171だけで操作を確定すると後続設計を先取りする。
3. 実装エージェントがTODOの存在だけを見て設計完了と誤認しうる。

### 対応

- 初期仮説は確定でなく反証・修正してよいことを明記した。
- #362の設計本体を横取りせず、共同箱操作の接続点だけを残す制約へ明確化した。
- 停止ゲートでは `COMPLETE`・完了日・証拠・Issue #171設計完了コメント・docs着地・実装Issue起票を要求し、TODOの存在だけでは完了にしないことを確認した。

## review checklist確認

- D243：x-high TODO参照のdanglingを防ぐ。TODO内repo参照を走査し missing 0件。
- D245：検証からcommitまで改行連結で誤commitしないよう、検証は `&&` で連結して実行した。
- D236：checklist本文/更新記録の双方向対象となる変更はしていない。

## 検証

- `python3 scripts/check_xhigh_design_todos.py check` PASS（5 TODO）
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS
- `python3 scripts/check_content_definitions.py check` PASS
- TODO内repo参照 missing 0件

## 残リスク

- TODOは設計を代行しない。Issue #171の配置数値・UI形態・権限分離はx-high完了まで未確定。
- #362もx-high未完のため、共同箱操作は将来どちらかの設計で調整が必要になる可能性がある。
