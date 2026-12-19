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
