# release evidence tag CI公開gate記録 実装レビュー監査（Issue #524）

日付: 2026-12-20
対象: `scripts/release_evidence_common.py`、`scripts/create_release_evidence.py`、`scripts/check_release_evidence.py`、`scripts/check_release_evidence_workflow.py`、`docs/76_security_supply_chain.md`

## 実装レビュー1回目

### 確認したこと

- `verification.txt` はevidence確認・checksum・jar再現性・sigstore確認を持つが、asset再生成一致・release package・measurement公開gate・built jar startup smoke・OSV監査を持たなかった。
- tag CIではこれらがevidence生成前に成功しないと次へ進まないため、artifactへ記録する価値がある。

### 指摘と修正

- 指摘: gate一覧をcreate scriptとworkflow checkerへ個別複写すると、片側更新が残る。
- 修正: `TAG_CI_RELEASE_GATES` を `release_evidence_common.py` へ置き、生成・artifact検証・workflow alignment lintが同じ正本を見るようにした。
- 指摘: 生成sourceの構造lintもcommentアウトされたgeneratorを拾うと、D264と同じ誤passになる。
- 修正: alignment lintもcomment除去後のactive textを見るようにし、commentのみfixtureを追加した。

## 実装レビュー2回目

### 確認したこと

- `python3 scripts/create_release_evidence.py` を実実行し、`verification.txt` に `tag_ci_asset_regeneration`・`tag_ci_release_package`・`tag_ci_measurement_release_gate`・`tag_ci_built_jar_startup`・`tag_ci_osv_audit` が出ることを確認した。
- `release-evidence.md` に `tag CI公開gate` 節が出ること、local/dev evidenceをtag CI実施済み証明と読まない注意文があることを確認した。
- `python3 scripts/check_release_evidence.py verify` PASS。

### 判断

- jar byte再現性は既に `verify_reproducible_build` として `verification.txt` にあるが、mdの公開gate節にも明示した。二重正本にはせず、mdでは同じコマンドを説明文として示す。
- GitHub Actions run URLは今回入れない。local evidenceではURLを持たず、生成時に自分のrun URLを安定取得する仕組みが別途必要になるため。

## 実装レビュー3回目

### review_context / checklist確認

対象分類は `core`、`verification-automation`。特に以下を確認した。

- D120: 追加したscript pathはrepo内に実在するものだけ。
- D164: checker/generatorへ外部依存を追加していない。stdlibだけ。
- D230: gate一覧を `TAG_CI_RELEASE_GATES` へ集約し、create/checker/artifact検証の二次複写を避けた。
- D264: commentアウトされたgeneratorをalignment lintが誤passしないことをfixture化した。
- E5: artifactへ書くだけでなく、`check_release_evidence.py verify` が実物を検査する。
- E26/E31: 5種のtag CI gate欠落を個別fixture化し、各悪例の前にfixtureを再生成してから次を検査する。
- E43: workflow lintだけで合格にせず、生成済みevidenceへのverifyまで確認した。

### 残リスク

- `verification.txt` はtag CIで実施される確認コマンドを示すが、GitHub Actions run URLそのものは持たない。実run紐付けは将来の拡張。
- local unsigned evidenceにも同じ公開gate節が出る。署名statusと注意文で区別するが、完全なrun証明ではない。
- workflow lintのalignment確認はsource構造を見る静的確認であり、最終的な生成物確認はstandard gateのcreate/verifyが担う。

## 結論

実装レビュー3回でクリティカルな未修正指摘は残っていない。署名済みartifact単体から、tag CIが署名前に通す公開gate範囲を追える。runtime game logic・save schema・content registry意味・measurement contractは変更していないため、全件通常/再起動回帰は不要と判断する。
