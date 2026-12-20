# Issue #453 署名・配布証跡整備の監査（2026-12-20）

## 対象

- `scripts/create_release_evidence.py`（新規）
- `scripts/check_release_evidence.py`（新規）
- `scripts/release_evidence_common.py`（新規）
- `scripts/run-verification-gate.sh`
- `docs/76_security_supply_chain.md`
- `docs/43_release_plan.md`
- `work/handoff/nodes/HG-0112-release-security-package.md`

## 初期棚卸し

- 公開jarの命名・権利表記・検証harness除外は `scripts/check_release_package.py` で既に検査されている。
- docs/43 §3.4は3系統同一バイナリのSHA-256一致を要求するが、公開前に確認対象を作る仕組みはない。
- docs/76は署名・公開手順が未整備としている。GitHub側security設定は所有者操作で、本Issueのrepo内機械化とは分ける。
- `mod/.gitignore` は `build/` を除外しているため、`mod/build/release-evidence/` は生成物置き場に使える。

## 実装レビュー記録

### 第1回（実装前レビュー）

指摘: release evidenceにjarコピーを入れるとbuild成果物が二重化するが、GitHub Releasesへ添付する単位を1 directoryへ揃える利点がある。ただしchecksumがコピーではなく元jarと一致することを検証しないと、コピー時の取り違えを見逃す。検証scriptは元jarとevidence jarの両方のSHA-256一致を確認する必要がある。

### 第2回（実装前レビュー）

指摘: 署名を任意化すると「署名したつもりだが未署名」になりうる。`SIGNATURE_STATUS.txt` と `release-evidence.md` で未署名を明示し、署名ファイルがある時だけsignedと書く。cosign失敗を黙って成功扱いにしないよう、署名要求時の失敗は証跡へ残し、検証scriptはstatusと実ファイルの矛盾をfailにする。

### 第3回（実装前レビュー）

指摘: fast gateで生成物の内容を要求すると、未build環境でstatic gateが常に落ちる。fast gateはscript/docs/gitignore/tracked混入の静的検査に留め、生成物の実在とhash一致はstandard gateで確認する。

### 第4回（実装レビュー）

指摘: cosign署名をsig/crt前提で実装しかけたが、Sigstore公式docsでは `cosign sign-blob <file> --bundle bundle.sigstore.json` のsigstore bundleが推奨形式だった。公式docsに合わせて `.sigstore.json` へ変更し、legacy sig/crtが混ざる場合はlintでfailするようにした。参照: https://docs.sigstore.dev/cosign/signing/signing_with_blobs/

指摘: 署名失敗をunsigned生成の成功として返すと、利用者が署名できたと誤認する。cosign未導入だけは明示的なunsigned fallbackとし、cosign実行失敗・timeoutはerrorにした。

指摘: SHA256SUMSを寛容なparseで見ると、余計な行や形式不正を通す。1行だけ・`sha256  jar名`の厳密形式へ固定し、形式不正fixtureを追加した。

### 第5回（実装レビュー）

指摘: sigstore bundleの存在だけを見ると空JSONや検証materialのない偽物を通す。`mediaType`・`verificationMaterial`・署名contentの最低形を確認し、signed fixtureでは実際にpassすることを確認した。

指摘: `release-evidence.md` がjarだけを添付対象に書き、`SHA256SUMS.txt` と署名bundleの公開用途が曖昧だった。jarとchecksumを添付し、署名がある時はbundleも添付する手順へ修正した。

## 最終確認

- `python3 scripts/create_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence.py check` PASS
- 実jarに対する `python3 scripts/create_release_evidence.py` / `python3 scripts/check_release_evidence.py verify` PASS
- fast gate PASS（2026-12-20、初回実装後）
- `scripts/run-verification-gate.sh standard --skip-fast` PASS（asset再生成一致・Gradle build・release package/evidence artifact・measurement release gate・production smoke・built jar smoke・startup smoke 5件・VS-37再起動・OSV audit）
- closeout差分も含む最終fast gate PASS
- PR #454はCI/Devin Review PASS後にmain `6a72319`へmerge済み

## review checklist反映

- D247 外部security toolの形式/失敗の曖昧化を追加した。
