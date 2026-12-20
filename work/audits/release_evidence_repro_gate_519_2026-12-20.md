# release evidence workflow jar再現性接続 実装レビュー監査（Issue #519）

日付: 2026-12-20
対象: `.github/workflows/release-evidence.yml`、`scripts/check_release_evidence_workflow.py`、`docs/76_security_supply_chain.md`

## 実装レビュー1回目

### 確認したこと

- Issue #517で入れた `python3 scripts/check_reproducible_build.py verify-built-jar` はbuild-securityのstandard gateへ入っていたが、tag署名用 `.github/workflows/release-evidence.yml` にはなかった。
- release-evidence workflowは署名対象jarを実際に作る正本経路なので、build-security側だけの確認では証跡が繋がらない。

### 指摘と修正

- 指摘: workflowへstepを足し、required snippetへ入れるだけだと、stepが署名後やrelease package後へ移動してもlintが通る。
- 修正: `build → jar再現性 → release package → 署名evidence生成` の順序を静的に確認し、順序不正fixtureをselftestへ追加した。
- 確認: `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS。

## 実装レビュー2回目

### 確認したこと

- workflowをPyYAMLでparseし、実際のstep順を確認した。`Build release jar` が5番目、`Verify reproducible release jar` が6番目、`Validate release package` が7番目、`Create signed release evidence` が10番目であり、署名前に再現性確認が入る。
- 実行本体はIssue #517のdynamic scriptであり、compile全件を `--rerun-tasks` でやり直さない。tag CI追加時間はincrementalなjar再packだけなので数秒級の見込み。
- 今回はtag pushや外部公開操作をしない。workflow自体の実行確認は将来の初回tag/manual validationで行う。

### 判断

- manual validation（workflow_dispatch）でも同じstepを外さない。manual validationも公開物候補を検査する用途であり、追加コストが小さい。
- clean checkoutを2つ作る完全比較は今回のscope外。Issue #517と同じく、同一source・同一toolchainの決定的archiveを正本経路で確認する。

## 実装レビュー3回目

### review_context / checklist確認

対象分類は `core`、`verification-automation`。特に以下を確認した。

- D120: workflow変更の影響範囲はtag/manual validationのCIだけであり、runtime serverへ触れない。
- D137: GitHub Actionsのstep構造を想像で断定せず、PyYAML parseでstep順を確認した。
- D239: 完全なtoolchain差保証と偽らず、同一source・同一toolchain確認を正本経路へ接続する範囲へ限定した。
- E26/E27/E31: 正常fixtureだけでなく、step欠落とstep順不正の否定fixtureを確認した。
- E43: static lintだけで再現性を合格にせず、実行本体はdynamicな `verify-built-jar`。
- E44: 配布境界の判断をworkflow lintへ複写せず、jar内容と検証harness除外は既存 `check_release_package.py` へ残す。

### 残リスク

- workflow_dispatch/tag pushでの実走はまだない。初回実行時にCI環境差があれば、そのログで修正する。
- 完全なOS差・JDK差・Gradle cache差の再現buildは別判断。
- YAMLの静的lintはstep存在と順序を見るが、GitHub Actions runner上の環境差までは保証しない。

## Devin Review対応

- 指摘: 必須stepや順序判定がcomment内の文字列も拾い、commentのみのstepで誤pass、先頭commentで誤failしうる。
- 対応: `#` commentを除いたactive textで必須snippetと順序を判定するようにし、commentのみ・先頭comment・comment残置+署名後実行のfixtureを追加した。`python3 scripts/check_release_evidence_workflow.py check/selftest` PASS。
- 再発防止: D264「静的lintのcomment混入判定」を `work/scrum/review_checklist.md` へ追加した。

## 結論

実装レビュー3回とDevin Review対応後、クリティカルな未修正指摘は残っていない。署名対象jarを作る正本workflowで、署名前にjar再現性を確認できる。runtime game logic・save schema・content registry意味・measurement contractは変更していないため、全件通常/再起動回帰は不要と判断する。
