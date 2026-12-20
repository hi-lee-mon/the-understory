# Issue #448 実装レビュー監査 — x-high TODO整備（宝箱戦利品）

## 対象

- `work/todo/xhigh_loot_chest_design_160.md`
- `work/todo/xhigh_design_delegation.md`

## 実装レビュー第1回

### 指摘

1. per-player開封とmultiplayer/save schemaが本件の中心なのに、ADR 0007/0008が読む順へなかった。
2. locked章の宝箱抑制を判断するには `ChapterGateService` の参照が必要だった。

### 対応

- `docs/30_adr/0007_save_state_sync.md`、`docs/30_adr/0008_multiplayer.md`、`ChapterGateService.java` を追加した。

## 実装レビュー第2回

### 指摘

1. TODOが現行実装を「構造を持つ程度」にしか書いておらず、`UnderstoryContentManager.validateLootTables` が固定枠3〜4・ガラクタ枠1〜2・レア率15/30・tier比50/35/15・結末の欠片禁止・owner一致・寄り道30%を既にload failで担保している事実を落としていた。
2. この事実がないと、x-highが「枠構造を新設する」方向へ誤読し、残る論点がpool意味・per-player解釈・UI・経済収支であることを見落とす。

### 対応

- 確定済み前提へ現行load validationの範囲を明記し、未決論点28を「pool品目の正典性と経済収支が未証明」へ修正した。

## 実装レビュー第3回

### 指摘

1. 既存実装が進んでいるため、停止ゲートが強すぎると明確なbug修正や検証flake修正まで止まる。
2. 逆に、現行実装があるだけでIssue #160をcloseすると、R-53が指摘した設計判断の未記録を残す。

### 対応

- 停止ゲートへ「設計意味を変えないbug修正は別Issue可」を明記した。
- 完了条件へ「close可能なら根拠を明示する」「R-53の扱いを決める」を入れた。

## review checklist確認

- D243：x-high TODO参照のdanglingを防ぐ。TODO内repo参照を走査し missing 0件。
- D245：検証からcommitまで改行連結で誤commitしないよう、検証は条件付きで連結して実行した。
- D236：checklist本文/更新記録の双方向対象となる変更はしていない。

## 検証

- `python3 scripts/check_xhigh_design_todos.py check` PASS（7 TODO）
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS
- `python3 scripts/check_content_definitions.py check` PASS
- TODO内repo参照 missing 0件

## 残リスク

- TODOは設計を代行しない。per-player開封の正典解釈、pool品目の意味、直接付与と将来UI、経済収支はx-high完了まで未確定。
- R-53は依然realized。現行実装が数値構造を満たしても、設計正本化と経済/pool監査が済むまで解消扱いにしない。
- 既存Chapter 1/2 loot tableが正典として追認されるか、一部修正されるかは未決。
