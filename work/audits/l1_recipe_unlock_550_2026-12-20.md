# 監査: L1ゴミ箱 recipe unlock advancement (Issue #550)

## 対象
- `mod/src/main/resources/data/understory/advancement/recipes/misc/l1_trash_bin.json`（新規・dataのみ）

## 実装レビュー記録（内部往復・最大3回）
- 第1回指摘: tag指定 `"items": "#minecraft:planks"` が1.21.1のitem predicate形式と合うか → vanilla `oak_planks.json` のadvancementと同型であることをclient jar内データで確認。解決
- 第2回指摘: `requirements` がOR（`has_planks` / `has_the_recipe`）で、vanillaと同じく both-accept 型か → vanilla同一構造（OR列挙）を確認。has_the_recipeは既unlock済みの冪等用でvanilla標準。解決
- 第3回指摘: 他recipe（pouch/hook/結晶等）も同じ問題を持つのでは → 正典上の教示経路（村/命名台/NPC教示）が未確認の器があるため、本IssueはL1のみとし残りは改善メモで監査送り。範囲限定で解決

## 実機検証で発覚した修正（第1サイクル）
- 初版はtag指定を配列 `["#minecraft:planks"]` としていたが、testing agentの実機検証で解禁が発火しないことを確認。vanilla `stick.json` では文字列形式 `"#minecraft:planks"`。配列内tagはitem predicateとして評価されない
- 文字列形式へ修正後の再検証で、板材入手→解禁toast→`recipeBook.recipes` 登録→クラフト台レシピ本へ新規マーカー枠付き表示まで確認（証跡スクリーンショット4点）。3x3レシピはinventory 2x2本へは出ずクラフト台側が確認面（vanilla仕様）
- 監査の「vanilla同一構造」確認がネスト深さの差を見落としていた反省から、再発防止D271をreview_checklistへ追加

## 検証
- JSON構文: python json.load PASS
- vanilla形式一致: `data/minecraft/advancement/recipes/building_blocks/oak_planks.json` と同一構造（parent/criteria/requirements/rewards）
- fast gate PASS（別途log）、standard gate: 実施結果をPR本文へ記載
- 実機client確認: testing agentによる板材入手→解禁toast→クラフト台レシピ本表示（新規マーカー付き）をPASS確認。初版の配列tag形式での不発も実機で検出し修正済み

## 残リスク
- 低: advancementはunlockのみで表示の押し出しはvanilla任せ。recipe bookの「新規」badge表示までは保証しない
- 低: 他のcrafting recipe全般に同様のunlock欠落がある（JEI依存）。改善メモへ監査送りを記録

## リスク受入
docs/42 §3.2 P1-P5: 新規リスクなし（data追加のみ・runtime意味変更なし）。受入票 RV-2026-12-20-43 を追加
