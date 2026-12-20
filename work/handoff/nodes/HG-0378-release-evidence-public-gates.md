---
{
  "id": "HG-0378",
  "title": "release evidence公開前gate接続",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "tag署名workflowでmeasurement公開gateとOSV direct依存監査を署名前に確認する",
  "priority": 2,
  "issues": [521],
  "prs": [522],
  "refs": [
    ".github/workflows/release-evidence.yml",
    "scripts/check_release_evidence_workflow.py",
    "scripts/check_measurement_release_gate.py",
    "scripts/security-audit.py",
    "docs/76_security_supply_chain.md",
    "work/audits/release_evidence_public_gates_521_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0377"
    }
  ]
}
---

# release evidence公開前gate接続

## 現在有効な前提

- release-evidence workflowは署名evidence生成前にmeasurement公開gateとOSV direct依存監査を実行する。
- workflow lintは両stepの欠落と、公開gateが署名evidence生成より前にある順序を確認する。
- OSV API障害時は未検査のまま署名しないfail closedを選ぶ。

## 残リスク

- OSV API障害時はtag CIが止まり、公開直前に再実行が必要になりうる。
- workflow_dispatch/tag pushでの実走は未実施である。
- 推移依存の既知脆弱性は既定では警告であり、strict化は別判断である。

## 次の行動

- 完了済み。参照のみ。初回tag/manual validation実行時はmeasurement gateとOSV stepのログを確認する。

## 要点

main standard gateを信用するだけでは、tag対象の取り違えやmain CI後に公開されたdirect依存脆弱性を署名直前に止められない。長いstartup/restart回帰はcommit品質の確認なのでtag workflowへ複写せず、署名対象artifactと依存の公開境界だけを正本workflowへ置く。

## 完了条件

- release-evidence workflowで署名前にmeasurement公開gateとOSV監査が走る
- step欠落と順序不正をfast gateのselftestで検出できる
- docs/76が両gateを説明する
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #521 closeが完了する

## 完了証跡

- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS
- PyYAML parseでmeasurement gate=8、built jar smoke=9、OSV=10、署名evidence生成=12を確認
- fast gate PASS（`/tmp/gate521_fast_initial.log`）
- standard gate PASS（`/tmp/gate521_standard.log`、OSV direct 0件）
- PR #522 CI PASS後、main `d07ed3a0e310a4569b64e2e893d37f28bc57df02` へmerge
