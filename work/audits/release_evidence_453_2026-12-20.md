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

## 最終確認

実装後に記録する。
