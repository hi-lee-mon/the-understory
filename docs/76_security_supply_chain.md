# 76. セキュリティ・サプライチェーン運用

> **位置づけ**：MOD 本体・ビルド・依存更新のセキュリティ運用を1箇所にまとめる。2026-12-09 の初回レビュー結果と、以後の更新手順を記録する。

## 1. 初回レビュー結果（2026-12-09）

### 対応済み

| 領域 | 対応 |
|---|---|
| 開発コマンド公開 | `/understory` 系の検証コマンドを製品環境では登録しない。開発環境でも権限レベル2以上を要求。検証コマンドは世界改変・転移・アイテム生成を行うため、公開サーバーへ残さない |
| 依存の古さ | JEI を `19.76.1.484`、GeckoLib を `4.9.6` へ更新。公開から3日以上経過した版を採用 |
| 依存固定 | GeckoLib を厳密版固定へ変更。依存解決が意図せず浮かないようにする |
| 更新自動化 | Dependabot を Gradle / GitHub Actions に設定。通常更新は公開後3日の冷却期間付き。GitHub 仕様上、既知脆弱性の security update には冷却期間が適用されないため、脆弱性解消は冷却を待たずに扱う |
| 依存検証 | `mod/gradle/verification-metadata.xml` で解決成果物の SHA-256 を固定。依存更新時は `scripts/update-verification-metadata.sh` で再生成する。LWJGL 実行成果物は OS ごとに分かれるため、Linux 用だけでなく Windows / macOS / ARM 系の SHA-256 も登録し、別OSでの初回ビルドが検証失敗で止まらないようにする |
| CI | `.github/workflows/build-security.yml` でfast gateを常に実行し、mod/scripts/workflow/schema等を含むstandard変更では Gradle wrapper 検証・ビルド・VS-15 起動時検証・OSV 監査を実行する。docs/work/handoff等だけのfast-only変更ではstandard gateをskipし、schedule/dispatchでは常にstandardを実行する。push/PR に加え週1回実行し、コード変更がなくても新規 CVE を検出する。外部 Action はコミット SHA 固定、GitHub token は読み取り専用かつ checkout 後の git 設定へ残さない |
| 実行成果物の混入 | `mod/run-client-*` を git 管理から除外。ログ・サーバー接続情報・起動設定を今後コミットしない |

### スキャン結果

`scripts/security-audit.py` の直接依存スキャンは **0件**。CI では直接依存に既知脆弱性が出た場合だけ失敗させる。

推移的依存では 30件の OSV ヒットがある。いずれも MOD が直接選んだ依存ではなく、NeoForge/Minecraft/Gradle 実行系から来る上流依存である。

| 依存 | 現在 | 件数 | 主な修正版 |
|---|---:|---:|---|
| io.netty:netty-handler | 4.1.97.Final | 6 | 4.1.137.Final 系 |
| io.netty:netty-codec | 4.1.97.Final | 3 | 4.1.136.Final 系 |
| io.netty:netty-common | 4.1.97.Final | 2 | 4.1.118.Final 系 |
| io.netty:netty-transport-native-epoll | 4.1.97.Final | 1 | 4.1.135.Final 系 |
| org.lz4:lz4-java | 1.8.0 | 8 | 1.8.1 |
| org.apache.logging.log4j:log4j-core | 2.22.1 | 5 | 2.25.4 系 |
| org.apache.logging.log4j:log4j-api | 2.22.1 | 1 | 2.26.1 系 |
| com.google.guava:guava | 32.1.2-jre | 1 | 33.7.2 系 |
| org.apache.commons:commons-lang3 | 3.14.0 | 1 | 3.18.0 |
| org.codehaus.plexus:plexus-utils | 3.3.0 | 1 | 3.6.1 / 4.0.3 |
| org.jline:jline-reader | 3.20.0 | 1 | 3.30.15 / 4.3.1 |

これらの多くは、公開サーバーで悪用できるかどうかが NeoForge/Minecraft 側の使い方に依存する。MOD 側で勝手に Netty や Log4j を差し替えると、NeoForge 本体や他MODとの互換性を壊す恐れがある。そのため既定監査では警告扱いとし、上流の NeoForge 更新を追う。詳細調査や厳格運用が必要な場合は `scripts/security-audit.py --strict` を使う。

## 2. 依存更新手順

1. Dependabot の PR または手動で依存を更新する。
2. 通常更新は公開から3日以上経った版だけ採用する。脆弱性修正は被害の大きさを見て冷却期間より安全側を優先する。
3. 変更内容と互換性を確認し、`scripts/update-verification-metadata.sh` を実行する。このscriptはlocal cache済みartifactの見落としを防ぐため、毎回新規な一時 `GRADLE_USER_HOME` で依存解決する。
4. `scripts/gradle-run.sh build`・`VERIFY=vs15 scripts/gradle-run.sh runServer`・`scripts/security-audit.py` を通す。
5. `mod/gradle/verification-metadata.xml` の差分が、今回更新した依存と必要な推移的依存だけに収まっているか確認する。Gradleの生成順が変わっただけの並べ替えと、component/artifactの追加・削除・hash変更は分けて読む。

Dependabot PRでdependency verification不足とconfiguration cache serialization errorが同時に出た場合、serialization errorだけで新Gradle不適合と断定しない。破棄できるworktreeで `--dependency-verification=off` の互換性実験をしてよいが、採用PRではoffを使わず、metadata更新後の通常buildで確認する。wrapper更新PRでは、Dependabot差分のjar/scriptと公式Gradleが生成した同名ファイルのSHA-256一致を確認すると、binary差分を読まずに provenance を追いやすい。`distributionSha256Sum` は Dependabot が更新できるため、Gradle本体のdownload integrityもpropertiesへ固定する。

Maven Central からの取得が一時的に rate limit されることがある。不明なミラーは依存差し替えの入口になるため追加しない。プラグイン解決では、既にビルド基盤として信頼している NeoForged 公式リポジトリを plugin portal の手前に置きつつ、`com.google.code.gson:gson` だけに content filter で限定して Central 経由の一時的な rate limit を回避する。それ以外の第三者ミラーは利用する場合に正規性と運用を別途決める。

## 3. 運用ルール

- 検証ハーネスや `understory.debugCommands=true` を公開サーバーで有効化しない。開発・検証専用とする。
- `mod/run-*`・ログ・`servers.dat`・ローカル設定はコミットしない。
- 秘密情報はリポジトリへ入れない。GitHub Actions の権限は必要最小限に保つ。
- Gradle wrapper は CI の wrapper validation で検証する。手動で wrapper jar が差し替わった PR は通常依存更新より慎重に見る。
- 上流推移的依存の既知脆弱性は、NeoForge/Minecraft の修正版が出たら優先して追従する。MOD 側で無理に強制版へ上げない。
- 公開jarの命名・mod metadata・`LICENSE`/`LICENSES-AUDIO.md`/`THIRD_PARTY_NOTICES.md` 同梱は `scripts/check_release_package.py` で検査する。standard gateではbuild済みjarを開き、font OFLとjarJar同梱GeckoLib licenseまで確認する。
- 公開jarはGradle archive taskのtimestampを固定しentry順を決定的にする。standard gateでは現在のworking treeでjarを作り、jar出力だけを削除して再packし、SHA-256一致を `scripts/check_reproducible_build.py verify-built-jar` で確認する。release evidenceには `REPRODUCIBLE_BUILD.txt` としてjar名・first/rebuilt SHA-256・result・commandを記録し、checkerがevidence jarのSHA-256と厳密照合する。これは同一source・同一toolchainのbyte再現性を止めるもので、OS差や依存cache差まで完全に保証するcontainer再現buildではない。
- 公開前の配布証跡は `scripts/create_release_evidence.py` が `mod/build/release-evidence/` へ生成する。正本はjarと `SHA256SUMS.txt` のchecksum証跡であり、`scripts/check_release_evidence.py` が元jar・evidence jar・checksum・署名statusの一致を検査する。署名は公開tagのGitHub Actions OIDCを使うcosign keylessで行い、長期秘密鍵をrepoへ置かない。署名形式はSigstore公式推奨の `--bundle` による `.sigstore.json` とし、sig/crtへ分けない。`.github/workflows/release-evidence.yml` はtagと版数の一致、jar byte再現性、measurement公開gate、built jar smoke、OSV direct依存監査、`UNDERSTORY_RELEASE_SIGN=1`・`UNDERSTORY_RELEASE_REQUIRE_SIGNED=1`でのrelease evidence生成、signed status確認、`cosign verify-blob`によるissuer/workflow identity付き署名検証、artifact保存まで行う。ローカルではcosignがなくても公開前確認を止めないが、それはunsignedの予備確認であり、公開物の正本にはしない。未署名であることは `SIGNATURE_STATUS.txt` と `release-evidence.md` へ明示する。`verification.txt` と `release-evidence.md` にはtag CIが署名前に通すasset再生成一致・release package・measurement公開gate・built jar smoke・OSV direct依存監査とjar byte再現性のresult/first/rebuilt SHAを記録し、artifact単体でも公開gate範囲を追えるようにする。tag CIで生成するevidenceは `WORKFLOW_RUN.txt` へrun URL・run id・attempt・commit SHA・refを記録し、signed evidenceでrun情報が欠けた場合は検査をfailにする。local/dev evidenceは `local-no-actions-run` と明示し、tag CI実施済み証明と混同しない。
- 公開jarから `com/understory/verify/**` と `placements_test`/`chapters_test`/`lore_pages_test` を除外する。除外は `scripts/check_release_package.py verify-built-jar` が検査し、standard gateの `scripts/check-production-jar-startup.sh` がdev classes/resourcesをclasspathから外してbuilt jarだけをmod folderへ使い、`understory.debugCommands=true` とVERIFY propertyを付けてもtest contentが有効化されず起動できることを確認する。
- measurement実装classは現行アルファ期の公開jarへ残す正式判断とする。残す理由は、production gameplay hookが広く入り、`PlayerMeasurementState` が保存互換へ関わるため、完全な物理除去はhook抽象化と保存migrationの別Issueにする。公開buildでは収集・出力・client echo・measurement payload登録を行わず、playtest buildだけがmeasurement listener（content reloadを含む）/network/client経路を登録する。`scripts/check_measurement_release_gate.py` がmarkerと登録guardを検査し、公開アルファ前のG-3で残存リスクを再確認する。

## 4. 残存リスクと今後

- Netty・Log4j・lz4 等の上流依存は、MOD 単独で安全な修正版へ統一できない。上流更新待ちの間は公開サーバー運用側で、不要な外部公開・無制限アクセスを避ける。
- `DiscardSiteService` がローカル playerdata を読む際に `NbtAccounter.unlimitedHeap()` を使っている。これは信頼できるサーバーローカルデータ前提で受容するが、将来プレイヤー入力由来の NBT を読む経路が増えた場合は上限付きへ変更する。
- Gradle wrapper/Gradle の更新は定期確認し、CI wrapper validation と併せて扱う。Issue #419ではGradle 9.9.4へ更新し、Dependabot差分と公式生成物のSHA-256一致を確認する運用へ寄せた。
- release evidence生成・checksum検証・tag CIでのcosign keyless署名は整備済み。checksumだけの公開はR-63で監視する。長期秘密鍵やtokenをrepoへ入れない。公開手順dry-runは `scripts/create_publication_dry_run.py` が `mod/build/publication-dry-run/RP-DRAFT.md` へ生成し、透明ログを含むbundle検証手順と3系統同一バイナリ照合を公開実施票draftへ組込む。同一source・同一toolchainのjar byte再現性はstandard gateで確認する。残件は、OS差まで含めた完全な再現build環境の必要性判断、実際のtag pushでworkflowがSigstore OIDC署名とartifact保存まで通ることの初回確認と、初回公開操作での実施である。
- 脆弱性報告窓口はrepo rootの `SECURITY.md` が正本である。公開Issue・PR・コメントへ詳細を書かせない導線、Private Vulnerability Reporting、過渡期の低暴露連絡Issue、対象範囲、報告情報、個人情報除去、SLAを約束しない対応方針を定める。`scripts/check_security_policy.py` がSECURITY.mdと本書の接続を検査する。脆弱性報告窓口についての残件はGitHub側private vulnerability reportingの有効化だけであり、リポジトリ所有者がSettingsから行う。
- GitHub 側の dependency alerts・Dependabot security updates・private vulnerability reporting は API 権限不足で有効化できなかった。リポジトリ所有者が GitHub の Settings > Advanced Security から有効化する。
