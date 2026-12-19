# Issue #445 実装レビュー監査 — x-high TODO整備（拾得鍛錬台製作）

## 対象

- `work/todo/xhigh_salvage_forge_crafting_157.md`
- `work/todo/xhigh_design_delegation.md`

## 実装レビュー第1回

### 指摘

1. 材料消費と登録状態・由来の扱いを詰める設計なのに、`SalvageRegistryService` / `CarrySchema` / `NamingCandidates` が読む順へなかった。
2. 携行証明のx-high設計が材料の個別由来へ影響しうるのに、HG-0343へのbriefがなかった。

### 対応

- 3ファイルと `python3 scripts/handoff_graph.py brief HG-0343` を追加した。

## 実装レビュー第2回

### 指摘

1. R-52がこの設計の対象課題なのに、TODOがrisk rowを参照していなかった。
2. 「3x3で表せない」理由が曖昧で、同種材料の複数スロット要求はできるが総材料10個は9スロットへ乗らないという制約が読み手へ伝わらない。

### 対応

- `docs/42_risk_register.md` R-52を読む順へ追加し、設計完了ではなく実装完了後に扱う課題だと明記した。
- 3x3制約を初期仮説へ具体的に書いた。

## 実装レビュー第3回

### 指摘

1. 現行 `SalvageForgeRecipe` はtemplate/base/additionとも個数を持たない `Ingredient` であり、制作手続だけでなく鍛錬recipe schema自体も個数消費を表せない。この事実がないと、中間束アイテム案とrecipe拡張案の実装差分を比較できない。

### 対応

- 確定済み前提へ、現行recipeが個数を持たないことを明記した。

## review checklist確認

- D243：x-high TODO参照のdanglingを防ぐ。TODO内repo参照を走査し missing 0件。
- D245：検証からcommitまで改行連結で誤commitしないよう、検証は `&&` で連結して実行した。
- D236：checklist本文/更新記録の双方向対象となる変更はしていない。

## 検証

- `python3 scripts/check_xhigh_design_todos.py check` PASS（6 TODO）
- `python3 scripts/check_xhigh_design_todos.py selftest` PASS
- `python3 scripts/check_content_definitions.py check` PASS
- TODO内repo参照 missing 0件

## 残リスク

- TODOは設計を代行しない。正確な制作手続、素材供給章、JEI案内、save/schemaはx-high完了まで未確定。
- R-52は依然realized。設計TODOの作成で解消したことにしない。
- #139携行証明が材料の登録/由来消費へ影響しうるため、両方の設計完了後に境界を再確認する必要がある。
