---
{
  "id": "HG-0336",
  "title": "依存更新とdependency verification基盤",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "ModDev 2.0.150とGradle 9.9.4を採用し、dependency verification metadataのclean再生成・Gradle本体checksum固定・fast gateの失敗伝播を固定する",
  "priority": 5,
  "issues": [419],
  "prs": [420],
  "refs": [
    "docs/76_security_supply_chain.md",
    "scripts/update-verification-metadata.sh",
    "scripts/run-verification-gate.sh",
    "mod/gradle/verification-metadata.xml",
    "mod/gradle/wrapper/gradle-wrapper.properties",
    "work/audits/dependency_update_208_209_2026-12-19.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0335"
    }
  ]
}
---

# 依存更新とdependency verification基盤

## 現在有効な前提

- ModDevは `2.0.150`、Gradle wrapperは `9.9.4`。wrapper jar/scriptはDependabot PR #209差分と公式Gradle生成物のSHA-256一致を確認済み。
- `gradle-wrapper.properties` は `distributionSha256Sum` を持つ。Gradle本体downloadはdependency verification metadataの対象外なので、このchecksumを消さない。
- `scripts/update-verification-metadata.sh` は毎回新規な一時 `GRADLE_USER_HOME` で依存解決する。失敗したhomeを再利用すると、失敗artifactがcacheへ残りwrite modeでもsha256へ載らないことがある。
- verification metadataの意味差分はcomponent/artifact単位で読む。Gradle生成順の並べ替えと、component/artifactの追加・削除・hash変更は分ける。
- fast gateのgit whitespace checkは `core.whitespace=cr-at-eol` を使う。公式Windows scriptのCRLFを通しつつ、行末空白はfailする。
- fast gateでshell関数checkerを `if "$@"` 経由で呼ぶと `set -e` が効かない。checkerは `failed` 集約と最終status返却にする。

## 残リスク

- 上流推移依存のOSV警告30件は残る。direct既知脆弱性は0件で、NeoForge/Minecraft側依存の警告として監視する。
- measurement完全物理除去、署名、GitHub Release/Modrinth/CurseForge公開手順、GitHub側security設定は未完了。
- wrapper用 `.gitattributes` は未導入。将来Windows checkout事故が出た場合だけ検討する。

## 次の行動

- 完了済み。HG-0112の次は署名、GitHub Release/Modrinth/CurseForge公開手順、GitHub側security設定の切り分けへ進む。
- 将来の依存更新では `scripts/update-verification-metadata.sh` を使い、metadata差分をcomponent/artifact単位でレビューする。`--dependency-verification=off` は破棄できるworktreeでの互換性実験だけに限定する。

## 要点

Issue #419ではDependabot PR #208/#209を1つの保守PRへまとめた。古いCIで出ていたconfiguration cache serialization errorは単独の非互換根拠ではなく、dependency verification metadata不足と同時に出ていた。採用前の実験ではGradle 9.9.4+ModDev 2.0.150でもconfiguration cache entryがstoredされた。

実装レビューでは、通常の `GRADLE_USER_HOME` ではclean解決に必要な `junit-bom-5.9.0.module` がmetadataへ載らないことを再現し、metadata生成script自体を使い捨てhome方式へ直した。さらに公式 `gradlew.bat` のCRLFでfast gateが落ちる問題と、shell関数checkerが失敗statusを隠す問題を修正した。

## 完了証跡

- clean `GRADLE_USER_HOME` のdependency verification有効 `clean build` PASS（verification offなし、JUnit 12件PASS、configuration cache entry stored）
- 通常 `clean build` 2連続PASS（configuration cache stored/reused）
- `distributionSha256Sum` つきfresh wrapper download PASS（Gradle 9.9.4起動）
- 生成jarへ `META-INF/jarjar/geckolib-neoforge-1.21.1-4.9.6.jar` が入ることを確認
- metadata意味差分：既存220 componentから削除0・hash変更0・追加12 componentのみ
- `scripts/run-verification-gate.sh selftest` PASS（CRLF/行末空白/shell構文errorのpositive/negative fixture込み）
- fast gate PASS
- standard gate PASS（asset再生成一致・Gradle build・公開package artifact・公開build gate・production startup smoke・production jar startup smoke・startup smoke 5件・VS-37再起動 `pass=50 fail=0`・OSV audit）
- OSV audit PASS（direct既知脆弱性0件、推移依存を含む30件はNeoForge/Minecraft側依存の警告）
- 全件通常/再起動回帰は未実施。runtime game logic、save schema、content registry、measurement contractを変更しないbuild tool/依存metadata更新であり、standard gateのJUnit・production smoke・built jar smoke・startup smoke・VS-37再起動で確認する範囲と判断した
