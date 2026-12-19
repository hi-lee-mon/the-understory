---
{
  "id": "HG-0335",
  "title": "公開buildのmeasurement登録境界",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "measurement実装class同梱を現行アルファ期の正式判断とし、公開buildではlistener/network/client登録を持たない hardened inclusion を固定する",
  "priority": 5,
  "issues": [415],
  "prs": [418],
  "refs": [
    "mod/src/main/java/com/understory/MeasurementRuntime.java",
    "mod/src/main/java/com/understory/TheUnderstory.java",
    "mod/src/main/java/com/understory/network/UnderstoryNetwork.java",
    "mod/src/main/java/com/understory/client/UnderstoryClient.java",
    "mod/src/main/java/com/understory/verify/Vs39MeasurementFoundationVerification.java",
    "scripts/check_measurement_release_gate.py",
    "docs/76_security_supply_chain.md",
    "work/audits/measurement_distribution_boundary_2026-12-19.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0107"
    },
    {
      "rel": "references",
      "target": "HG-0334"
    }
  ]
}
---

# 公開buildのmeasurement登録境界

## 現在有効な前提

- measurement実装classは現行アルファ期の公開jarへ残す。production gameplay hookが広く、`PlayerMeasurementState` が保存互換へ関わるため、完全な物理除去はhook抽象化と保存migrationの別Issueである。
- 公開buildではmeasurement listener、measurement payload、client計測経路を登録しない。playtest buildかつmeasurement class存在時だけ登録する。
- `MeasurementRuntime` がbuild/version/commit/playtest判定の単一正本。resource欠落時のfallbackは従来どおりdev/false。
- measurement payloadはoptional channelなので、public clientとplaytest serverが混ざっても接続拒否へ変えない。baseline payloadは無条件登録のまま。
- `scripts/check_measurement_release_gate.py` はmarkerだけでなく、登録guard・順序・baseline payload巻き込み・client guardをstatic検査する。guard除去・guard外呼出し・順序変更・baseline巻き込みは悪例selftestでfailする。
- VS-39はmatrixに加えて、mock connectionの `NetworkPayloadSetup` からmeasurement payload登録有無とversion `2` を確認する。

## 残リスク

- measurement実装classそのものは公開jarへ残る。guard退化による無同意計測はR-62で監視し、完全な物理除去は将来Issue。
- production gameplay hookはmeasurement inactiveでも `MeasurementService` へ到達しうる。収集・出力・echoは3段gateで止まるが、hook抽象化は残件。
- `ClientPerfSampler` はHG-0111の手動client計測経路なので本境界では変更していない。
- 署名、GitHub Release/Modrinth/CurseForge公開手順、Dependabot PR #208/#209の採否、GitHub側security設定は未完了。

## 次の行動

- 完了済み。HG-0112の次はDependabot PR再評価、署名、GitHub Release/Modrinth/CurseForge公開手順の切り分けへ進む。物理除去はhook抽象化と保存migrationを同じ設計で扱う。
- measurement listenerやpayload追加は `MeasurementRuntime.measurementCollectionAvailable()` のguard内へ置き、VS-39 matrixとrelease gate lintを更新する。hook除去作業と混ぜない。

## 要点

Issue #415では、最初に考えた完全物理除去が95箇所以上のgameplay hookと保存attachmentへ触れる大工事だと棚卸しで分かり、現行アルファ期はmeasurement class同梱を正式判断とした。その代わり、公開buildでは計測経路の登録自体を持たない hardened inclusion へ寄せた。

レビューでは、static lintだけではnetwork登録のruntime確認が空振りしうるため、VS-39へmock connectionの `NetworkPayloadSetup` 確認を追加した。optional flagは公開されるchannel表現へ出ないため、runtimeではversion `2` のpayload有無を見て、optional呼出しはstatic lintで固定する分担とした。

## 完了証跡

- compileJava PASS
- release gate check/selftest PASS
- measurement listener登録順17件・network payload登録順21件のmain一致を機械確認
- VS-39 matrix PASS（all_gates `pass=68 fail=0`、negative matrixは各 `pass=4 fail=0`）
- VS-40 measurement gameplay PASS（`pass=25 fail=0`、privacy lint files=2、contract rows=66 files=2）
- 公開build targeted normal PASS（VS-55 `pass=42 fail=0`、VS-56 `pass=72 fail=0`、VS-57 `pass=86 fail=0`、VS-59 `pass=36 fail=0`、VS-60 `pass=49 fail=0`）
- VS-60 positive measurement PASS（`pass=66 fail=0`、privacy lint files=5、contract rows=272 files=5、Chapter2 measurement rows PASS）
- fast gate PASS
- standard gate PASS（asset再生成一致・Gradle build・公開package artifact・公開build gate・production startup smoke・production jar startup smoke・startup smoke 5件・VS-37再起動・OSV audit）
- 全件回帰実施：通常50件ALL PASS（aggregate pass=2324 fail=0）、再起動11件ALL PASS（aggregate pass=772 fail=0）
