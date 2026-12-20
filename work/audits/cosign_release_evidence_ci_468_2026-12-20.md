# 監査メモ — Issue #468 release evidence cosign keyless CI

## 実装レビュー1回目（workflow静的検査）

- 指摘: 初期のpermissions検査はtop-level permissionsをjob permissionsと取り違え、コメント行で`id-token`を落としていた。公開物へ触れるworkflowの権限lintが誤検知では使えない。
- 対応: `signed-release-evidence` job配下だけを読む境界へ直し、コメント行をpermissions項目と混同しないようにした。
- 確認: positive/negative fixtureで、権限余分・major pin・署名必須欠落・upload欠落・公開操作混入を検出できることを確認した。

## 実装レビュー2回目（配布証跡としての実効性）

- 指摘: workflowがjar buildとpackage lintだけでは、built jarが公開内容を起動できるかをtag CIで見ない。main CI通過済みでも、tagが別commitや古いversionへ切られる余地がある。
- 対応: `scripts/check-production-jar-startup.sh` をtag CIへ追加した。
- 指摘: cosign-installer v3.9.1とupload-artifact v4を初期pinしていたが、現行安定系はcosign-installer v4.1.4・upload-artifact v7.0.2だった。commit SHA pinでも古いreleaseを固定すれば保守切れへ寄る。
- 対応: 公式tag一覧で現行安定版を確認してpinし直し、D252をレビューチェックリストへ追加した。

## 実装レビュー3回目（署名と公開操作の混同防止）

- 指摘: `.sigstore.json` の構造検査だけでは、cosign署名が本当にGitHub Actions OIDCで検証できるか分からない。
- 対応: tag CIで `cosign verify-blob` を実行し、issuer=`https://token.actions.githubusercontent.com`、workflow identity正規表現付きで検証するようにした。利用者向け検証コマンドも `verification.txt` / `release-evidence.md` へ出す。
- 指摘: `workflow_dispatch` とtag pushで同名artifactを出すと、手動検証artifactを公開tagの証跡と誤用しうる。
- 対応: artifact名をtag=`release-evidence-*`、手動=`manual-validation-release-evidence-*`へ分け、`release_channel`/`release_ref`をevidenceへ記録するようにした。
- 打切り判断: 実際のtag pushによるSigstore端到端疎通は、試験tagを公開操作と混同させないため本Issueでは行わない。workflow構文・tag/version照合・signed必須化・verify手順・artifact分離までを機械検査し、初回tag実行確認は公開実施票側の残件とする。

## 機械確認

```text
python3 scripts/check_release_tag.py selftest PASS
python3 scripts/create_release_evidence.py selftest PASS
python3 scripts/check_release_evidence.py selftest PASS
python3 scripts/check_release_evidence_workflow.py selftest PASS
python3 scripts/check_release_evidence_workflow.py check PASS
python3 scripts/check_review_checklist_sync.py check PASS
scripts/run-verification-gate.sh fast PASS
```

scripts/run-verification-gate.sh standard --skip-fast PASS（asset再生成一致・Gradle build・release package/evidence・measurement gate・production/built jar smoke・startup smoke・VS-37再起動・OSV auditまで）。

## 判断

- runtime game logic・保存schema・measurement contract・content registry形状は変更しない。
- 全件通常/再起動回帰は不要。workflowとrelease evidence script変更なのでstandard gateは実施する。
- GitHub Release作成、tag push、Modrinth/CurseForge投稿はしない。
- PR: #469
