# 公開jar byte再現性 実装レビュー監査（Issue #517）

日付: 2026-12-20
対象: `mod/build.gradle`、`scripts/check_reproducible_build.py`、`scripts/run-verification-gate.sh`、`scripts/create_release_evidence.py`、`docs/76_security_supply_chain.md`

## 実装レビュー1回目

### 確認したこと

- 変更前は、同じworking treeで `gradlew jar` をやり直すだけでSHA-256が変わることを実測した。
  - 1回目 `7af05aaf44d22982ee7c3785d68055b3c104e3ffc246f8137f894319991b42f7`
  - 2回目 `f7fc1dbe2203a6f6ed185a4b14d3494583f47dff8b078ee5f3893ee1ce97fa4a`
- Gradleの `preserveFileTimestamps = false` と `reproducibleFileOrder = true` をarchive task全体へ入れた後は、2回連続で `bc545fd14ff6cab3bc1d71886cf4f6deed28ca61b321b2353b1e5130bc6bd481` になりbyte一致した。
- jar内部のtimestampは全entry `(1980, 2, 1, 0, 0, 0)` だけだった。entry順は厳密な辞書順ではないが、同じ入力で安定していればよい。目的は辞書順そのものではなくbyte再現である。

### 指摘と修正

- 指摘: 初版は「既にbuild済みのjar」を1回目の標本にしていた。script修正後などworking treeが変わったあとに直接実行すると、古いjarと現在のdirty marker付きjarを比べてしまい、source差による当然の不一致をreproducibility失敗と区別できない。
- 修正: `verify-built-jar` が最初に現在のworking treeで `gradlew jar` を実行してから比較するようにした。standard gateでも2回目以降はincrementalなので、実測では数秒程度しか増えない。
- 指摘: fixtureに `scripts/gradle-run.sh` がない場合、`FileNotFoundError` がselftestを落とし、timeout時もjarを復元しない例外経路があった。
- 修正: `OSError` と `TimeoutExpired` を捕捉し、失敗時はbackup jarを復元するようにした。

## 実装レビュー2回目

### 確認したこと

- `python3 scripts/check_reproducible_build.py check` PASS。
- `python3 scripts/check_reproducible_build.py selftest` PASS。archive設定欠落、standard gate接続欠落、release evidence手順欠落、jar/gradle-runner不在をfixtureで確認した。
- `python3 scripts/check_reproducible_build.py verify-built-jar` PASS。最終positive hashは `/tmp/repro517_positive.log` のとおり `237493938103267dae6e1028586c786f4390a710e3506828ce677cee5b1dc302`。
- 反例として `generateUnderstoryBuildMetadata` へ一時的に `System.currentTimeMillis()` を混ぜたところ、期待どおり `verify-built-jar` がhash不一致でfailした。ログは `/tmp/repro517_negative.log`。反例後は `mod/build.gradle` を復元し、positiveへ戻ることを確認した。
- `create_release_evidence.py selftest`、`check_release_evidence.py selftest`、`check_release_package.py check/selftest` はPASS。既存のrelease evidence検証を壊していない。

### 判断

- 今回の比較対象は同一source・同一toolchainである。別OS・別Gradle cacheまで完全に一致させるcontainer buildは範囲外とし、docs/76へ残件として明記した。
- 再buildに `--rerun-tasks` は使わない。compileや依存解決を毎回やり直す必要はなく、今回防ぐ主対象はzip timestamp/entry順と生成metadataである。`generateUnderstoryBuildMetadata` と `generateUnderstoryMeasurementMarker` は既に `outputs.upToDateWhen { false }` で毎回再生成されるため、jar再pack経路で内容変化を比較できる。
- zip entry順が厳密な辞書順でないことは問題としない。`reproducibleFileOrder` の目的は入力間で安定した順序であり、実際に2回buildの全bytesが一致している。

## 実装レビュー3回目

### review_context / checklist確認

対象分類は `core`、`gradle-build`、`verification-automation`。特に以下を確認した。

- D237: jarのhashはzip container全体ではなく最終配布物そのもののSHA-256を比較する。正規化形式を独自に作らない。
- D239: toolchain差を完全保証と偽らず、scopeを同一source・同一toolchainへ限定した。
- D134/D135/D136: 緑statusだけをレビュー証跡にしない。本監査とPR本文へ実施内容を書く。closeout専用PRは作らず同じPRへ入れる。handoffの固定3項目は短く保つ。
- E26/E27/E31: positiveだけでなく、static fixture欠落・jar不在・起動不能・時間依存反例のfail経路を確認した。反例は復元済み。
- E43: static lintだけで合格にせず、standard gateでは実際にjarを2回作る。
- E44: 公開jarの正典名と検証harness除外は既存 `check_release_package.py` が見る。今回のscriptはその判断を複写しない。

### 残リスク

- OS差・JDK差・Gradle cache差まで含めた完全な再現build環境は未対応。公開直前に必要かを判断する。
- Gradle/NeoForge plugin更新で非決定的な生成物が増える可能性はある。standard gateのhash不一致で検出する。
- `commit_sha` は意図的にdirty状態を含むため、dirty contentが変わればjar bytesも変わる。これは失敗ではなく、配布物がどのsource状態から作られたかを示す正しい差である。

## 結論

実装レビュー3回でクリティカルな未修正指摘は残っていない。fast側は設定と接続のlint/selftest、standard側は実際のjar再build比較を行う。runtime game logic・save schema・content registry意味・measurement contractは変更していないため、全件通常/再起動回帰は不要と判断する。
