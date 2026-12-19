---
{
  "id": "HG-0330",
  "title": "純粋ロジック単体test基盤",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "server/bootstrapなしのJUnit層で保存schema migrationとunknown field保全を秒単位に検証する",
  "priority": 3,
  "issues": [340],
  "prs": [407],
  "refs": [
    "mod/build.gradle",
    "mod/gradle/verification-metadata.xml",
    "mod/src/test/java/com/understory/chapter/ChapterProgressDataTest.java",
    "mod/src/test/java/com/understory/save/SaveSchemaSupportTest.java",
    "mod/src/test/java/com/understory/save/UnknownTagFieldsTest.java",
    "mod/src/test/resources/junit-platform.properties",
    "scripts/check_pure_unit_tests.py",
    "scripts/review_context.py",
    "work/scrum/README.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0004"
    },
    {
      "rel": "references",
      "target": "HG-0108"
    },
    {
      "rel": "references",
      "target": "HG-0308"
    }
  ]
}
---

# 純粋ロジック単体test基盤

## 現在有効な前提

- `mod/src/test` はserver/world/registry bootstrap/event busへ触れない純粋ロジック専用である。
- fast gateはGradle競合を避けて境界lintだけを行い、JUnit本体はstandard/buildのGradle taskで実行する。
- ModDevGradleの`unitTest.enable()`はFML/NeoForge bootstrap経由なので、この層では使わない。
- testはbuildのたびに実行し、個別testは5秒でtimeoutする。

## 残リスク

- 初期対象は保存schema migrationとunknown field保全だけで、カバレッジ目標は設けていない。
- 境界lintは静的な目印で、意味のあるtestを書くかどうかはレビューが担う。
- 実機検証は残る。worldgen・実体挙動・複数tickの時間進行はVS回帰で確認する。

## 次の行動

- 完了済み。参照のみ。純粋ロジックを新規実装・修正するときは同じ層へJUnit testを足す。
- server/bootstrapが必要な検証が出たら、この層へ混ぜず別sourceSet/taskとして設計する。

## 要点

Issue #340では、`./gradlew test` がMinecraft serverやGameTestを起動せず秒単位で回る層を作った。対象はNBT・record・migration・unknown fieldのように、欠陥がrestart後の正典破壊へ繋がる純粋ロジックである。最初のtestは `ChapterProgressData` のlegacy chapter id・legacy effect fields・schema v3 migration・dirty印・malformed effect raw保全、`SaveSchemaSupport` の欠損/未来版/不正版、`UnknownTagFields` の深いcopyとmerge優先順位を固定する。

MDG公式のunitTestも調べたが、BootstrapLauncher/FML系のjunit基盤へ乗るため「serverを起動しない秒単位の層」という目的へは使わない。代わりにplain JUnitへし、test classpathにはmain compile時class定義だけを乗せる。runtime-only modやDevLaunchは乗せない。

この層が静かに実走しなくなる事故を防ぐため、3つの機械guardを入れた。1つ目は `scripts/check_pure_unit_tests.py` で、server/client/verify/event bus/GameTest/bootstrap前提APIを禁じ、fast gateとselftestへ組み込む。2つ目はJUnitの5秒timeoutで、遅いtestを失敗にする。3つ目はbuildのたびにtestを実行するGradle設定で、連続2回実行でも12件のPASSEDイベントが出ることを確認した。

## 完了証跡

- JUnit 12件PASS。`cleanTest test --no-build-cache` はwall 1.76秒
- 連続2回の`test`実行で各12件PASSED。cache/up-to-dateで黙ってskipしないことを確認
- 5.5秒sleepする一時probeが `java.util.concurrent.TimeoutException` で失敗し、除去後は12件PASS
- 公開jarへJUnit依存とtest classが入らないことを確認
- fast gate PASS、standard gate PASS。standard内のGradle buildでも12件PASSED
- clean GRADLE_USER_HOMEでJUnit解決・12件PASS・configuration cache stored。JUnit系37 artifactとmetadata hashの一致を確認
- OSV direct依存0件。JUnit/test launcherもdirect監査対象へ追加
