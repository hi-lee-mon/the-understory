# Issue #434 x-high設計TODO参照guard 監査メモ

## 実施日

2026-12-19

## 対象

- PR #435

- Issue #434
- `work/todo/xhigh_music_infrastructure_399.md`
- `scripts/check_xhigh_design_todos.py`
- `scripts/run-verification-gate.sh`
- `work/scrum/review_checklist.md`
- `work/handoff/nodes/HG-0341-xhigh-design-todo-guard.md`

## チケットレビュー

### 第1回

指摘: 単に#399 TODOをmainへ置くだけでは、今後も索引だけ先行して本体が欠ける事故を防げない。
対応: fast gateで参照存在・索引漏れ・status・完了証拠を検査するlintをscopeへ入れた。

### 第2回

指摘: #399のTODOはdocs/80とADR-0012を読むが、それらはmainへ無くx-high設計ブランチ上の作業中資料である。mainへ置くTODOだけを見ると参照が欠けているように見える。
対応: TODOへ「設計本体は継続ブランチにある。まずブランチをfetch/checkoutする」注意を追加し、mainへ機械コピーしてx-high作業を横取りしない境界を明記した。

### 第3回

指摘: COMPLETEの判定がstatus文字だけだと、完了日や証拠が無いまま実装再開を許しうる。
対応: COMPLETE時は完了日と証拠を必須とし、selftestで両方の欠落を検出できるようにした。

残指摘: lintは運用形状だけを見る。設計内容の深さまでは保証しないが、これはlintの責務外なのでクリティカルではない。

## 実装レビュー

### 第1回

指摘: 初版selftestは証拠欠落だけを見て、完了日欠落を直接証明していなかった。
対応: `complete without completed date` fixtureを追加した。

### 第2回

指摘: checkのPASS表示が索引ファイル自身も件数へ数え、実際3件のTODOを4件と表示していた。
対応: 索引自身を除いた件数へ修正した。

### 第3回

指摘: D243をchecklistへ登録した際、本文が更新記録sectionの後ろへ入りsync lintが失敗した。
対応: 本文をD242直後のcheckbox本文側へ移し、`check_review_checklist_sync.py check/selftest` がPASSすることを確認した。この位置取り違え自体が、片側登録防止lintの有効性を確認する実例になった。

## review_checklist通過記録

- D236: D243を本文と更新記録の両方へ登録し、sync lintで確認した
- D243（新規）: 索引先がmainへ存在すること、索引漏れ、status、完了証拠をlint対象にした
- 既存音lintのCLIはpositional `check`/`selftest` を使うため、#399 TODO内の手順も修正した
- runtime game logic・save schema・content registryは変更しない

## 検証

```text
python3 scripts/check_xhigh_design_todos.py check: PASS（3 todo）
python3 scripts/check_xhigh_design_todos.py selftest: PASS
python3 scripts/check_review_checklist_sync.py check: PASS
python3 scripts/check_review_checklist_sync.py selftest: PASS
python3 scripts/handoff_graph.py generate/check/selftest: PASS（73 nodes / 0 warnings）
scripts/run-verification-gate.sh fast: PASS（x-high design todo catalog/selftestを含む）
```

runtime game logic・save schema・content registryを変更しないため、全件通常/再起動回帰は不要と判断する。

## 残リスク

- #399の設計本体は依然x-high設計ブランチで未完である。
- lintは設計内容ではなく運用形状だけを保証する。
