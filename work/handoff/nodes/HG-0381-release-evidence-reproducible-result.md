---
{
  "id": "HG-0381",
  "title": "release evidence reproducible build結果記録",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "release evidenceへjar byte再現性の結果を記録する",
  "priority": 2,
  "issues": [530],
  "prs": [531],
  "refs": [
    "scripts/release_evidence_common.py",
    "scripts/check_reproducible_build.py",
    "scripts/create_release_evidence.py",
    "scripts/check_release_evidence.py",
    "scripts/check_release_evidence_workflow.py",
    "scripts/create_publication_dry_run.py",
    "scripts/check_publication_dry_run.py",
    "docs/43_release_plan.md",
    "docs/76_security_supply_chain.md",
    "work/audits/release_evidence_reproducible_result_530_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0376"
    },
    {
      "rel": "references",
      "target": "HG-0380"
    }
  ]
}
---

# release evidence reproducible build結果記録

## 現在有効な前提

- `REPRODUCIBLE_BUILD.txt` がjar byte再現性結果の機械確認用正本になる。
- first/rebuilt SHA・result・commandはevidence jarと厳密照合し、report不在や矛盾では署名しない。
- この証跡は同一source・同一toolchainの確認で、OS差やclean cache差まで保証しない。

## 残リスク

- report自体はworkflow内でverify stepを通ったことの自己申告であり、step順はworkflow lintで補強する。
- manual validation workflowの実走はIssue #523でblockedのままである。

## 次の行動

- 完了済み。参照のみ。実公開runのonline確認はHG-0112の公開実施時確認へ引き継ぐ。

## 要点

コマンド表記だけでは、artifactを見た人が実際に2回buildが一致したか判断できない。`verify-built-jar` が生成するreportをevidenceへ正規化して入れ、evidence jarのSHA-256と照合する。report不在・古いreport・mismatchでは公開evidenceや署名を作らない。

## 完了条件

- release evidenceへ `REPRODUCIBLE_BUILD.txt` を必須fileとして入れる
- verification.txtとrelease-evidence.mdへresult/first/rebuilt SHAを記録する
- checkerがreport不在・mismatch・jar SHA矛盾・未知key・md/verification不一致をfailにする
- 公開実施票dry-runが再現性結果を消費する
- docs/43/docs/76を更新する
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #530 closeが完了する

## 完了証跡

- `python3 scripts/check_reproducible_build.py check/selftest` PASS
- `python3 scripts/create_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence.py check/selftest` PASS
- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS
- `python3 scripts/create_publication_dry_run.py selftest` PASS
- `python3 scripts/check_publication_dry_run.py check/selftest` PASS
- `python3 scripts/check_reproducible_build.py verify-built-jar` PASS
- 実生成evidenceで `python3 scripts/check_release_evidence.py verify` PASS
- fast gate PASS（`/tmp/gate530_fast_initial.log` / `/tmp/gate530_fast_pr.log` / `/tmp/gate530_fast_reviewfix.log`）
- standard gate PASS（`/tmp/gate530_standard.log` / `/tmp/gate530_standard_reviewfix.log`、OSV direct 0件）
- PRレビュー修正後evidence verify PASS（`/tmp/repro530_evidence_verify_reviewfix.log`）
- D266/D267をreview checklistへ追加
- risk受入票RV-2026-12-20-37をdocs/42へ記録
- PR #531をmain `ce6081f`へmerge
