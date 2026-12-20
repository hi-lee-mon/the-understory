# release evidence公開前gate接続 実装レビュー監査（Issue #521）

日付: 2026-12-20
対象: `.github/workflows/release-evidence.yml`、`scripts/check_release_evidence_workflow.py`、`docs/76_security_supply_chain.md`

## 実装レビュー1回目

### 確認したこと

- standard gateでは `check_measurement_release_gate.py check` と `security-audit.py` が署名前の公開境界として走るが、tag署名用workflowにはなかった。
- release-evidence workflowはtag push/manual validationで独立に走り、署名対象jarを実際に作る正本経路である。

### 指摘と修正

- 指摘: measurement公開gateとOSV監査を足すだけでは、将来stepが署名後へ移動してもlintが通る。
- 対応: 必須snippetへ加え、`build → jar再現性 → release package → measurement gate → built jar smoke → OSV → 署名evidence生成` の順序確認へ組み込んだ。
- 確認: `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS。

## 実装レビュー2回目

### 確認したこと

- workflowをPyYAMLでparseし、measurement gateが8番目、built jar smokeが9番目、OSV監査が10番目、署名evidence生成が12番目であることを確認した。
- measurement gateはbuilt jar markerとmeasurement登録guardを見る実効確認であり、selftestではない。tag workflowでselftestまで再実行する必要はない。
- OSV監査はnetwork依存だが、公開tagは低頻度であり、未検査のまま署名するよりfail closedで止める方が安全である。

### 判断

- production dev smokeとstartup/restart regressionは今回追加しない。built jar startup smokeは既にあり、commit品質の長い回帰はmain standard gateが担う。今回は署名直前に必要な公開物固有の境界だけを足す。
- OSVで推移依存が警告として出るのはstandard gateと同じで、direct依存だけをfailにする既存方針を変えない。

## 実装レビュー3回目

### review_context / checklist確認

対象分類は `core`、`verification-automation`。特に以下を確認した。

- D120: tag/manual validationで実行するstep名とscript pathを実在fileへ照合した。
- D137: OSVの外部API挙動を新たに想像で書かず、既存 `security-audit.py` をそのまま呼ぶ。
- D164: workflow lintへ外部依存を追加せず、PyYAMLは監査時の人間確認だけに使い、checker本体はstdlibのまま。
- D230: measurement公開境界やOSV照合ロジックをworkflow lintへ複写せず、既存scriptを呼ぶ。
- E5/E26/E31: step存在だけでなく、measurement gate欠落・OSV欠落の否定fixtureをselftestへ入れた。
- E7: OSVは認証不要な公開APIであり、workflow permissionは増やしていない。
- E43: measurement gate自体はbuilt jar markerと登録guardを確認する既存の実効検査であり、workflow lintだけで公開境界を合格にしていない。

### 残リスク

- OSV API障害時はtag CIが止まる。fail closedを意図的に選ぶが、公開直前に再実行が必要になりうる。
- workflow_dispatch/tag pushでの実走はまだない。初回実行時にmeasurement gateとOSV stepのログを確認する。
- main CI後に推移依存へ重大な既知脆弱性が出ても、既定ではdirect依存だけがfailする。strict化は別判断。

## 結論

実装レビュー3回でクリティカルな未修正指摘は残っていない。署名対象jarを作る正本workflowで、measurement公開gateとOSV direct依存監査を署名前へ接続できた。runtime game logic・save schema・content registry意味・measurement contractは変更していないため、全件通常/再起動回帰は不要と判断する。
