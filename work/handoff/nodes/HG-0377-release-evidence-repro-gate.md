---
{
  "id": "HG-0377",
  "title": "release evidence jar再現性gate",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "tag署名用release evidence workflowで署名前にjar byte再現性を確認する",
  "priority": 2,
  "issues": [519],
  "prs": [520],
  "refs": [
    ".github/workflows/release-evidence.yml",
    "scripts/check_release_evidence_workflow.py",
    "scripts/check_reproducible_build.py",
    "docs/76_security_supply_chain.md",
    "work/audits/release_evidence_repro_gate_519_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0376"
    }
  ]
}
---

# release evidence jar再現性gate

## 現在有効な前提

- release-evidence workflowは `Build release jar` 直後・署名前に `python3 scripts/check_reproducible_build.py verify-built-jar` を実行する。
- workflow lintはstep存在だけでなく `build→jar再現性→release package→署名evidence生成` の順序も確認する。
- tag push/manual validationの実走は未実施であり、初回実行時のログ確認が残る。

## 残リスク

- YAML静的lintはstep存在と順序を見るが、GitHub Actions runner上の環境差までは保証しない。
- 完全なOS差・JDK差・Gradle cache差の再現buildは別判断である。

## 次の行動

- 完了済み。参照のみ。初回tag/manual validation実行時はこのnodeを参照して再現性stepのログを確認する。

## 要点

build-securityのstandard gateで再現性が通っても、署名対象jarを作る正本workflowで確認しなければ証跡が繋がらない。workflow lintは形骸化しやすいので、required snippetだけでなく順序不正fixtureまでselftestで確認する。

## 完了条件

- release-evidence workflowで署名前にjar再現性確認が走る
- step欠落と順序不正をfast gateのselftestで検出できる
- docs/76がworkflow内の再現性検査を説明する
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #519 closeが完了する

## 完了証跡

- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS
- PyYAML parseでstep順を確認（Build=5、reproducible=6、release package=7、signed evidence=10）
- fast gate PASS（`/tmp/gate519_fast_initial.log`）
- standard gate PASS（`/tmp/gate519_standard.log`、OSV direct 0件）
- Devin Review指摘修正後のfast gate PASS（`/tmp/gate519_fast_reviewfix.log`）
- PR #520 CI PASS後、main `c0a1b3d0161cd33e359588a777072dc10efe256f` へmerge
