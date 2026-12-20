---
{
  "id": "HG-0376",
  "title": "公開jar byte再現性",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "公開jarを同一source・同一toolchainでbyte再現できるようarchive設定と再build比較をstandard gateへ入れる",
  "priority": 2,
  "issues": [517],
  "prs": [518],
  "refs": [
    "mod/build.gradle",
    "scripts/check_reproducible_build.py",
    "scripts/create_release_evidence.py",
    "docs/76_security_supply_chain.md",
    "work/audits/reproducible_release_jar_517_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    }
  ]
}
---

# 公開jar byte再現性

## 現在有効な前提

- 配布archiveは `preserveFileTimestamps = false` と `reproducibleFileOrder = true` でzip timestampとentry順を決定的にする。
- `python3 scripts/check_reproducible_build.py verify-built-jar` は現在のworking treeでjarを作り、出力だけを削除して再packし、SHA-256一致を確認する。
- 保証範囲は同一source・同一toolchainであり、OS差や依存cache差まで含めたcontainer再現buildではない。

## 残リスク

- Gradle/NeoForge plugin更新で非決定的な生成物が増える可能性はあるが、standard gateのhash不一致で検出する。
- `commit_sha` はdirty状態を含むため、dirty内容が変わればjar bytesも変わる。公開buildはclean checkoutで行う。

## 次の行動

- PR/CI/merge/closeoutを完了し、完了後は参照のみにする。完全なOS差再現buildが必要になった場合は別Issueで判断する。

## 要点

署名済みrelease evidenceは「そのbytesを署名した」ことを示すが、sourceから同じbytesを再現できることは別問題である。fast側ではarchive設定とgate接続をlintし、standard側では実際に2回作ってSHA-256を比較する。dirty状態をjar metadataへ残す既存仕様は公開物のsource状態を示す意味があるため、reproducibility比較は同じworking tree内で行う。

## 完了条件

- 同一working treeでjarを削除して再packしてもSHA-256が一致する
- 時間依存metadata反例がhash不一致でfailする
- fast gateがstatic/selftestを実行し、standard gateがdynamic比較を実行する
- release evidenceの検証手順へreproducible build確認が書かれる
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #517 closeが完了する

## 完了証跡

- `python3 scripts/check_reproducible_build.py check/selftest/verify-built-jar` PASS
- positive hash `237493938103267dae6e1028586c786f4390a710e3506828ce677cee5b1dc302`（`/tmp/repro517_positive.log`）
- 時間依存metadata反例はhash不一致でfail（`/tmp/repro517_negative.log`）
- jar内部timestampは全entry `(1980, 2, 1, 0, 0, 0)`
- fast gate PASS（`/tmp/gate517_fast_initial.log`）
- standard gate PASS（`/tmp/gate517_standard.log`、OSV direct 0件）
