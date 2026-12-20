# release evidence workflow run記録 実装レビュー監査（Issue #527）

日付: 2026-12-20
対象: `.github/workflows/release-evidence.yml`、`scripts/release_evidence_common.py`、`scripts/create_release_evidence.py`、`scripts/check_release_evidence.py`、`scripts/check_release_evidence_workflow.py`、`scripts/create_publication_dry_run.py`、`scripts/check_publication_dry_run.py`、docs/43、docs/76

## 実装レビュー1回目

### 確認したこと

- Issue #524で公開gateコマンドはartifactへ入ったが、artifactがどのGitHub Actions runで作られたかは残っていた。
- GitHub Actions標準contextだけをartifactへ書き写すのでは、URLとrun id/attemptの不一致を後から検査しにくい。

### 指摘と修正

- 指摘: run URLをworkflow側で組み立てて渡すと、URL・run id・attemptがばらばらに改ざん/破損しても気付きにくい。
- 修正: server/repository/run id/attemptをenvで渡し、create script側で正規URLを組み立てる方式へした。checkerは `WORKFLOW_RUN.txt` 内のURLとid/attemptの一致を確認する。
- 指摘: local/dev evidenceまでrun必須にすると、cosignなしの予備確認を止めてしまう。
- 修正: local/devは `local-no-actions-run` を明示し、run必須はsigned evidenceだけへ限定した。

## 実装レビュー2回目

### 確認したこと

- `python3 scripts/create_release_evidence.py selftest` PASS。
- `python3 scripts/check_release_evidence.py selftest` PASS。
- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS。
- GitHub Actions run情報を模したenvで実生成し、`WORKFLOW_RUN.txt`・`verification.txt`・`release-evidence.md` が同じrun URLを持ち、`python3 scripts/check_release_evidence.py verify` PASS。
- envを付けないlocal生成では `local-no-actions-run` になり、同じくverify PASS。

### 指摘と修正

- 指摘: publication dry-runはrelease evidenceの消費先なのに、run情報を読まず「tag CI artifactか」を人手だけで確認していた。
- 修正: `create_publication_dry_run.py` が `WORKFLOW_RUN.txt` を読み、draftへrun URLまたはlocal-no-actions-runを出すようにした。欠落fixtureとGitHub Actions run URL fixtureを追加した。
- 指摘: env値へ改行や空白が混ざるとkey=value形式を壊しうる。
- 修正: run refの空白と主要値の改行をcreate/check両側でfailにした。

## 実装レビュー3回目

### review_context / checklist確認

対象分類は `core`、`verification-automation`。特に以下を確認した。

- D120: workflow envは6項目そろった場合だけGitHub Actions runとして扱い、一部だけならinvalid-incompleteにする。
- D137: GitHub Actions contextの存在を想像で使わず、workflow側で明示envへ写し、workflow lintが6項目の接続を確認する。
- D164: 新しい外部依存はない。stdlibと既存scriptだけ。
- D230: run env key一覧を `RELEASE_RUN_ENV_KEYS` へ集約し、create/workflow lintで共用する。
- D264: run記録alignment lintもcomment除去後のactive textを見て、commentのみfixtureを持つ。
- E5: artifactへURLを書くだけでなく、`check_release_evidence.py verify` がmachine-readable file・verification・mdの一致を見る。
- E26/E31: run行欠落・内部矛盾・incomplete・md欠落・signed run欠落を個別fixture化し、各悪例の前にfixture再生成する。
- E43: workflow lintだけで合格にせず、local/actions風envの実生成とverifyまで確認した。

### 残リスク

- run URLのonline実在確認はしない。offline verifyを優先し、URLの到達確認は公開実施時の確認欄に残す。
- GitHub Actions context自体が正しいことはworkflow実行基盤へ依存する。artifactはその値を改ざん後に検査できる形で記録するが、workflow実行環境の完全な保証ではない。
- manual validation workflowの実走はIssue #523でblockedのまま。今回のrun記録は次回実走で初めて実環境値を確認できる。

## PRレビュー追加対応

- 指摘: run URLの部分一致では `attempts/1` と `attempts/10` を区別できず、mdのSHA/refも未照合だった。
- 対応: `verification.txt` をkey/value厳密比較へ変え、mdはrun URL/id/attempt/SHA/refの行を個別照合するようにした。attempt前方一致とsha矛盾fixtureを追加し、D265として再発防止へ登録した。
- 指摘: run情報なしの署名要求では、不正なsigned evidenceを生成してから失敗していた。
- 対応: run metadataを署名前に検証し、GitHub Actions run情報がない署名要求ではcosignを実行せずunsigned evidenceへ留めるようにした。run情報ありの署名fixtureと静的lint接続も追加した。
- 追加指摘: `WORKFLOW_RUN.txt` の必須key欠落時にmd照合がKeyErrorで止まり、欠落項目を表示できなかった。
- 追加対応: 必須key欠落時はmd照合行を組み立てず、run_id欠落fixtureで欠落項目を返すことを確認した。

## 結論

実装レビュー3回でクリティカルな未修正指摘は残っていない。signed evidenceはrun URL・run id・attempt・commit SHA・refを持ち、local unsigned evidenceと区別できる。runtime game logic・save schema・content registry意味・measurement contractは変更していないため、全件通常/再起動回帰は不要と判断する。
