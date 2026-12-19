---
{
  "id": "HG-0334",
  "title": "公開jarからの検証harness分離",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "公開jarからverify classと検証専用contentを外し、built jarだけの起動smokeとabsence lintで製品分離を固定する",
  "priority": 5,
  "issues": [413],
  "prs": [414],
  "refs": [
    "mod/build.gradle",
    "mod/src/main/java/com/understory/TheUnderstory.java",
    "mod/src/main/java/com/understory/GameplayHaltState.java",
    "mod/src/main/java/com/understory/VerificationRuntime.java",
    "mod/src/main/java/com/understory/content/TestPlacementActivation.java",
    "scripts/check_release_package.py",
    "scripts/check-production-jar-startup.sh",
    "scripts/run-verification-gate.sh",
    "docs/76_security_supply_chain.md",
    "work/audits/devonly_separation_inventory_2026-12-19.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0333"
    }
  ]
}
---

# 公開jarからの検証harness分離

## 現在有効な前提

- 公開jarへ `com/understory/verify/**`、`placements_test`、`chapters_test`、`lore_pages_test` を入れない。`scripts/check_release_package.py verify-built-jar` が実jarで0件を検査する。
- `com.understory.measurement` は現行アルファ期の正式判断として公開jarへ残るが、Issue #415 / HG-0335で公開buildのlistener/network/client登録経路は閉じた。完全な物理分離はhook抽象化と保存migrationを伴う将来Issue。
- gameplay tick凍結は製品側bridge `GameplayHaltState` を読む。`VerificationShutdownService` がmark/clearし、意味は従来のhalt pendingと同じ。
- verify listener登録はverification class存在とVERIFY suite有効の両方が必要。test content選択（`testPlacementSuite`/`testPlacements`）だけではharness listenerを登録しない。
- `TheUnderstory` のconstructor内listener登録順は従来どおり。VERIFY無効時はverify listenerがないだけで、有効時の相対順は変えない。
- `understory.debugCommands=true` は公開jarでは無効。開発classes/resourcesでは従来どおりDebugCommandsを使える。
- standard gateはbuilt jarだけをmod folderへ使う `scripts/check-production-jar-startup.sh` を実行する。debug/VERIFY property付きでもtest contentなし・本番placements読込を確認する。

## 残リスク

- measurement packageと `MeasurementClientState` の完全な物理分離は未実施。現行アルファ期はclass同梱を正式判断とし、公開buildの登録経路はHG-0335で閉じている。
- `TestChapter02Adapter` とtest effect handlerなどverify package外の小さいtest fixture classは公開jarへ残る。test content/VERIFY harnessがない公開jarでは登録・実行されない。
- `TheUnderstory` のconstant poolにはguardされたverify参照が残る。現行Java 21/NeoForge起動ではbuilt jar smokeでclass解決できることを確認したが、将来verify参照方式を変える場合は同じsmokeで確認する。
- 署名、GitHub Release/Modrinth/CurseForge公開手順、Dependabot PR #208/#209の採否、GitHub側security設定は未完了。

## 次の行動

- 完了済み。measurementの公開build登録境界はIssue #415 / HG-0335で閉じた。HG-0112の次はDependabot PR #208/#209再評価、署名、GitHub Release/Modrinth/CurseForge公開手順の切り分けへ進む。公開操作そのものはユーザー判断が必要なPhase 5側へ残す。
- verify listenerやtest resourceを追加するときは、verify package/test rootへ置き、公開jar lintとbuilt jar smokeが通ることを確認する。production gameplay codeからverify packageへ直接参照を足さない。

## 要点

Issue #413では、verify分離をmeasurement分離と切り分けた。measurementはproduction hookが広いため抽象化設計が必要だが、verifyは `TheUnderstory` へ参照が集中していた。jar taskでverify classとtest resourceを外し、開発serverがbuild/classes/resourcesを使う事実を利用して、開発回帰を壊さず公開jarだけ小さくした。

レビューでは、test content選択とVERIFY harness起動の混同、test resource悪例の片寄り、listener登録順の変化リスクを修正・確認した。`verificationSuiteActive` は `understory.verifySuite` またはlegacy `<suite>verify` propertyだけを見る。`testPlacementSuite`/`testPlacements` はtest root選択へ使うが、harness listener起動へは使わない。

## 完了証跡

- 実装時点のbuild jarで `com/understory/verify/` 0件、3つのtest resource root 0件、`com/understory/measurement/` は残存
- VS-15 `pass=21 fail=0`、VS-38 `pass=39 fail=0`
- constructor内listener登録列206件の順序一致を機械確認
- production jar startup smoke PASS
- release package check/selftest/verify-built-jar PASS
- fast gate PASS
- standard gate PASS
- 全件回帰実施：通常50件ALL PASS、再起動11件ALL PASS
