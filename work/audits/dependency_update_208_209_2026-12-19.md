# Dependabot PR #208/#209 依存更新の事前検証（2026-12-19）

対象：Issue #419。ModDev `2.0.149 -> 2.0.150`、Gradle wrapper `9.2.1 -> 9.9.4`。

## 失敗していたCIの読み直し

- PR #208 build job `151176609084`：`net.neoforged.moddev.gradle.plugin-2.0.150.pom` のdependency verification不足でfail。
- PR #209 build job `151176687133`：`checker-qual-3.12.0.module`、`error_prone_annotations-2.11.0.pom`、`error_prone_parent-2.11.0.pom`、`j2objc-annotations-1.3.pom` のdependency verification不足に加え、`CreateMinecraftArtifacts.artifactManifestEntries` のconfiguration cache serialization errorが出ていた。
- 両PRは古いmainベースであり、現在のmetadata/CI修正を含まない。

## 公式変更内容

- ModDev `2.0.150` changelog：`Update generated Minecraft versions list to v26.4`。MC 1.21.1向けの大きい挙動変更は確認できなかった。
- Gradle `9.9.4` release notes：Kotlin DSL performance、non-method JUnit Platform test filtering、wrapper settings preserved on upgrade、Problems API group。

## 互換性実験

実験場所： `/tmp/understory-deps-test` のdetached worktree。採用前の切り分けなので `--dependency-verification=off` を使用。採用PRではoffを使わない。

| 組合せ | 結果 |
|---|---|
| Gradle 9.9.4 + ModDev 2.0.150 | `BUILD SUCCESSFUL`、configuration cache entry stored |
| Gradle 9.9.4 + ModDev 2.0.149 | `BUILD SUCCESSFUL`、configuration cache entry stored |

読み取り：serialization errorだけを根拠にGradle 9.9.4を不採用とはしない。まずdependency verification metadataを直し、通常verification有効で確認する。

## wrapper provenance

実験worktreeで公式Gradle 9.9.4の `wrapper` taskから生成したファイルと、Dependabot PR #209の同名ファイルのSHA-256を比較した。

| file | SHA-256 | Dependabot一致 |
|---|---|---|
| `mod/gradle/wrapper/gradle-wrapper.jar` | `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8` | yes |
| `mod/gradlew` | `a5a5c199ba02189ae8c46a334223371a20599d9c298ef65e7540ede4a3f72d59` | yes |
| `mod/gradlew.bat` | `f17917f8dbe61182b149273ee78090fec1197442c3f38276af907bfa5190db16` | yes |

Dependabot版のwrapper propertiesは `retries` / `retryBackOffMs` を足さない最小差分なので、採用PRでもその最小形を使う。ただしGradle本体downloadのintegrityを固定するため、公式 `gradle-9.9.4-bin.zip.sha256` の値 `b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b` を `distributionSha256Sum` へ追加する。jar/scriptのprovenance確認には Dependabot 差分を使い、propertiesだけ意図的に1行足す。Dependabotは既存の `distributionSha256Sum` をwrapper更新へ追従できる（dependabot-core #12891/#15336）。

## 冷却期間

Dependabot PR #208/#209はどちらも `2026-12-13T18:04Z` に作られている。2026-12-19時点で3日冷却期間は経過済み。

## metadata更新で見つかった問題

最初は通常の `GRADLE_USER_HOME` で `scripts/update-verification-metadata.sh` を実行したところ、通常buildは通ったが、clean `GRADLE_USER_HOME` では `junit-bom-5.9.0.module` 不足で失敗した。さらに、失敗した同じhomeでwrite modeを再実行しても、失敗artifactがcacheへ残っているためmodule checksumはmetadataへ載らなかった。毎回新規な一時 `GRADLE_USER_HOME` で再実行したところ、`junit-bom-5.9.0.module` / `.pom` の両方が載った。

このため `scripts/update-verification-metadata.sh` は、毎回新規な一時 `GRADLE_USER_HOME` を使う形へ修正する。script実行後に一時homeが残らないことも確認した。

最終metadata差分をcomponent/artifact単位でXML比較した結果、既存220 componentから削除・hash変更はなく、追加は12 componentだけだった。追加対象はModDev 2.0.150本体/plugin markerと、Gradle 9.9.4依存解決で必要なpom/module metadata（error_prone、j2objc、apache parent、log4j 2.19系、checker-qual 3.12、junit-bom 5.9）である。XML上の大きい差分の多くはLWJGL artifactの並べ替えで、意味差分ではない。

## 採用方針

推奨：両方を1つの保守PRで取り込む。理由は、両方ともdependency verification metadataの更新が必要で、Gradle 9.9.4側の失敗もmetadata不足と同時に出ていたため。metadata差分が大きく荒れるか、通常verification有効で失敗した場合はModDevだけへ分割する。

## 採用PR側の実装修正

- Gradle 9.9.4の `--warning-mode all` で見えたbuild script deprecation 2件を修正した。GeckoLib依存を `implementation('group:name')` + `strictly` へ寄せ、publishing repositoryの `url` をGroovy推奨代入へ寄せた。最終build出力から `Deprecated Gradle features` warningは消えた。
- GeckoLib記法を変えた後も、生成jarへ `META-INF/jarjar/geckolib-neoforge-1.21.1-4.9.6.jar` が入ることを確認した。
- 公式 `gradlew.bat` はCRLFなので、fast gateのgit whitespace checkは `core.whitespace=cr-at-eol` を使う。CRLF fileを通し、行末空白はfailするselftestを追加した。
- `if "$@"` 経由のshell checkerでは `set -e` が効かず、途中失敗を後続commandのstatusで隠しうる。git whitespace checkerだけでなくshell syntax checkerも `failed` 集約へ修正し、positive/negative fixtureでfail伝播を確認した。
- CIだけでwhitespace fixtureがfailした原因は、selftestの一時git repoへouterの `UNDERSTORY_DIFF_BASE` が漏れ、存在しないrefを見ていたことだった。fixture内でenvをunsetし、`UNDERSTORY_DIFF_BASE=deadbeef` をouterへ立てた再現でもselftestが通ることを確認した。D241へ再発防止を登録した。

## 最終検証

| 検証 | 結果 |
|---|---|
| clean `GRADLE_USER_HOME` のdependency verification有効 `clean build` | PASS。verification offなし、JUnit 12件PASS、configuration cache entry stored |
| 通常 `clean build` 2連続 | PASS。configuration cache stored/reused |
| `distributionSha256Sum` つきfresh wrapper download | PASS。Gradle 9.9.4が起動 |
| `scripts/update-verification-metadata.sh` | PASS。終了後に一時 `GRADLE_USER_HOME` が残らない |
| `scripts/run-verification-gate.sh selftest` | PASS。CRLF/行末空白/shell構文errorのpositive/negative fixture込み |
| fast gate | PASS |
| standard gate | PASS。asset再生成一致、Gradle build、公開package artifact、公開build gate、production startup smoke、production jar startup smoke、startup smoke 5件、VS-37再起動、OSV auditまで確認 |
| VS-37再起動 | `pass=50 fail=0` / exit=0 / 全dimension保存ログあり |
| OSV audit | direct既知脆弱性0件、推移依存を含む既知脆弱性30件はNeoForge/Minecraft側依存の警告のまま |

全件通常/再起動回帰は実施しない。runtime game logic、save schema、content registry、measurement contractを変更しないbuild tool/依存metadata更新であり、standard gateに含まれるJUnit・production smoke・built jar smoke・startup smoke・VS-37再起動で確認する範囲と判断した。
