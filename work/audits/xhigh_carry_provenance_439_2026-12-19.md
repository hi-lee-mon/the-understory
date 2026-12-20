# Issue #439 x-high TODO整備 監査メモ（2026-12-19）

## 対象

- Issue #439: 携行証明設計をx-highへ渡すTODOを整備
- Issue #139: S2-09 携行証明と復路フィルタの由来判定
- 成果物: `work/todo/xhigh_carry_provenance_139.md` と索引更新

## 実装レビュー記録

### 第1回

- 指摘: TODOは現行実装の事実関係を曖昧にすると、x-highが「現行は完全な静的禁止」と誤解する。
- 対応: `ORIGIN`・`SALVAGE_OBJECT`・mod namespaceを持たない同種バニラ品は通常品として復路を通る現行境界を明記した。
- 指摘: 死亡/没腐をまたぐ論点があるのに `DeathLossCalculator` が読み順へ無かった。
- 対応: 現行実装の読み順へ追加した。

### 第2回

- 指摘: docs/23 §9の節名が「帰属原則」だけでは不正確だった。
- 対応: multiplayer仕様/帰属原則へ修正した。
- 指摘: Issue #138受入条件がVS-05/23/28を挙げるのにVS-23が読み順へ無かった。
- 対応: `Vs23MoonForestVerification` と携行品同期実装を読み順へ追加した。
- 指摘: 「携行資材を戻せるか」というdocs/75 §3.9の未決項が目的へ直接出ていなかった。
- 対応: 目的へ明示した。

### 第3回

- 指摘: 「静的禁止維持」という語が、現行の混合実装と正典の静的不可区分を混同させる。
- 対応: 選択肢を「静的不可区分の厳密維持」へ修正し、中間案も比較対象へ入れた。
- 指摘: block化による証明喪失、save/network/tooltip costが論点として不足していた。
- 対応: 未決論点へ追加した。
- 残指摘: #138の携行品UIのうち証明非依存部分まで停止するかは運用判断が残る。今回は#138自体が容量/抜け道を受入条件に持つため、証明前提部分を含む実装開始は停止でよいと判断した。

## checklist確認

- D243（案内索引のdangling reference）: 索引とTODO本体の両方を同じPRへ入れ、参照fileの存在を確認した。
- D245（検証失敗後もcommitへ進む改行連結）: 検証からcommitまで `&&` で繋いだ。
- 新規の反復指摘型は今回追加しない。TODO整備固有の「現行実装を正確に書く」観点は、この監査の設計レビュー記録として残す。

## 機械確認

- `python3 scripts/check_xhigh_design_todos.py check`: PASS（4 todos）
- `python3 scripts/check_xhigh_design_todos.py selftest`: PASS
- TODO内のbacktick引用file参照: 欠落0件
- `python3 scripts/check_content_definitions.py check`: PASS
- handoff brief参照: HG-0205/HG-0110/HG-0104/HG-0342 すべて読めることを確認

## 残リスク

- TODOは設計を代行しない。x-highが選択肢比較と推奨案を作るまではIssue #139/#138へ着手できない。
- 参照Issue数が多く、x-high側のコンテキスト負荷は高い。ただし正典解釈・UI・multiplayer・saveを跨ぐため必要な範囲と判断した。
