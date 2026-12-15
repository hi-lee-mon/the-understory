---
{
  "id": "HG-0304",
  "title": "計測event contract fixture",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "48 eventのdata field契約を機械可読化し、fast gate・measurement runtime fixture・posthoc appendで実装語彙と集計consumerのずれを止める",
  "priority": 11,
  "issues": [
    275
  ],
  "prs": [
    276
  ],
  "refs": [
    "work/measurement/event_contract.json",
    "scripts/measurement_contract.py",
    "scripts/check_measurement_contract.py",
    "scripts/measurement_posthoc.py",
    "scripts/analyze_measurement_log.py",
    "scripts/run-verification-gate.sh",
    "work/fixtures/measurement_contract/valid/events.jsonl",
    "work/fixtures/measurement_contract/valid/posthoc_rows.jsonl",
    "work/fixtures/measurement_contract/invalid/manifest.json"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0101"
    },
    {
      "rel": "references",
      "target": "HG-0107"
    },
    {
      "rel": "references",
      "target": "HG-0303"
    }
  ]
}
---
# 計測event contract fixture

## 現在有効な前提
- 48 event contract fixtureは完了し、fast gate・measurement runtime fixture・posthoc appendで語彙ずれを止められる。

## 残リスク
- contractはschema証明であり、eventが体験上正しい場面で発火したことやreal client観測を証明しない。

## 次の行動
- 完了済み。event追加/変更時はcontract更新と対象VSのruntime validationを行う。

## 要点

48 eventのdata field契約を `work/measurement/event_contract.json` へ置き、event名の一致だけでなく、required/optional/conditional_required・type・nullable・enum・pattern・object内field・envelope厳密性・aggregation consumerまでCIで検査する。正典の意味は変えず、docs/41のevent台帳とHG-0107a〜hの実装語彙を機械可読へ写す運用改善である。

## 検査の層

- fast gateの `python3 scripts/check_measurement_contract.py check` が、contract shape、48 event集合、valid/posthoc fixture、implementation literal field、echo/molderの動的metrics、analyzerがAST解析で読むfieldとaggregation宣言を検査する。
- `selftest` が、required欠落・type違い・enum外・未知field・sync event_id欠落・未知event・object内type違い・未知top-level field・dim=otherのdimension_id欠落・自動player.quitのterminal metrics欠落・ts envelope未知fieldの11悪例をfailへ写す。
- VS-39〜45とVS-40/41再起動のmeasurement runnerが、生成した実JSONLを `validate` へ通す。
- `measurement_posthoc.py` がappend前にposthoc行をcontract検査する。

## 2026-12-15時点の検証

- `check` / `selftest` / fast gate / standard gate / Gradle build PASS。
- VS-39 `pass=67 fail=0`、contract validation `rows=59 files=6`。
- VS-42 `pass=58 fail=0`、`rows=107 files=3`。
- VS-43 `pass=26 fail=0`、`rows=26 files=2`。
- VS-44 `pass=26 fail=0`、`rows=30 files=2`。
- VS-40再起動はwrite `pass=25 fail=0` / verify `pass=8 fail=0`・contract `rows=68 files=2`、VS-41再起動はwrite `pass=15 fail=0` / verify `pass=5 fail=0`・contract `rows=59 files=2`。既存VS-39〜45・再起動measurement出力23ファイル540行がstrict validation PASS。
- `measurement_posthoc.py` append smoke（player.quit/observer.intervention/survey.pointの3種）PASS。

## 完了メモ

Issue #275の受入条件を満たし、PR #276はCI/Devin Review通過後にmainへマージ済み。正典変更はなく、docs/41のevent意味は変えていない。残る運用上の注意は下記の境界どおり。

## 境界と残リスク

- implementation literal scanはproduction emitterの文字列literal登録漏れを止め、echo/molderの動的metricsも突合するが、eventごとの写し忘れはruntime validationへ委ねる。
- `posthoc_reverse` fixtureは旧形式・壊れた行の寛容集計fixtureなのでstrict contractへ通さない。
- strict contractはschema証明であり、発火場面や体験判定の十分性はVSとL1/L2計測で見る。
