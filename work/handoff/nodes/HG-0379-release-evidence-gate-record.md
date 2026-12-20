---
{
  "id": "HG-0379",
  "title": "release evidence公開gate記録",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "release evidenceへtag CI公開gateの検証コマンドを記録する",
  "priority": 2,
  "issues": [524],
  "prs": [525],
  "refs": [
    "scripts/release_evidence_common.py",
    "scripts/create_release_evidence.py",
    "scripts/check_release_evidence.py",
    "scripts/check_release_evidence_workflow.py",
    ".github/workflows/release-evidence.yml",
    "docs/76_security_supply_chain.md",
    "work/audits/release_evidence_gate_record_524_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0378"
    }
  ]
}
---

# release evidence公開gate記録

## 現在有効な前提

- `verification.txt` はtag CI公開gate5種の確認コマンドを `tag_ci_*` 行として記録する。
- `release-evidence.md` は同じ公開gate範囲とjar byte再現性コマンドを読める。
- gate一覧は `TAG_CI_RELEASE_GATES` を正本とし、生成・artifact検証・workflow alignment lintで共有する。

## 残リスク

- GitHub Actions run URLとの紐付けは今回ない。
- local unsigned evidenceへも公開gate節が出るため、tag CI実施証明とは区別する必要がある。
- workflow alignment lintは生成物そのものではなくsource構造を見る静的確認である。

## 次の行動

- 完了済み。参照のみ。初回tag/manual validation実行時は公開gate記録が署名済みartifactへ入ることを確認する。

## 要点

tag CIで署名前に通る公開gateをevidenceへ記録しないと、署名済みartifactだけを見てもjarとchecksum以外の公開前確認範囲を追えない。run URLではなく検証コマンドを記録し、local unsigned evidenceをtag CI実施済み証明と誤読しない注意文を添える。

## 完了条件

- `verification.txt` へ5種のtag CI公開gate確認コマンドを記録する
- `release-evidence.md` からtag CI公開gate範囲を読める
- artifact checkerとworkflow lintが欠落を検出できる
- docs/76の説明を更新する
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #524 closeが完了する

## 完了証跡

- 実生成した `verification.txt` に5種の `tag_ci_*` 行があることを確認
- 実生成した `release-evidence.md` に `tag CI公開gate` 節とjar byte再現性があることを確認
- `python3 scripts/create_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS
- `python3 scripts/check_release_evidence.py verify` PASS
- fast gate PASS（`/tmp/gate524_fast_initial.log`）
- standard gate PASS（`/tmp/gate524_standard.log`、OSV direct 0件）
- risk受入票RV-2026-12-20-35をdocs/42へ記録
- PR #525 CI PASS・Devin Review指摘なし
- main `96759fd5539f1e6221df302fe985d4749ed61ec1` へmerge
