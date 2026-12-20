---
{
  "id": "HG-0386",
  "title": "dependabot通知の手動取り込みと運用方針の確立",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "dependabot PRが構造的にmergeできない問題へ、手動取り込みの運用方針を確立しmoddev 2.0.151とwrapper-validation 6.5.0を取り込む",
  "priority": 3,
  "issues": [547],
  "prs": [548],
  "refs": [
    "mod/build.gradle",
    "mod/gradle/verification-metadata.xml",
    ".github/workflows/build-security.yml",
    "work/scrum/README.md",
    "work/audits/deps_uptake_547_2026-12-20.md"
  ],
  "links": []
}
---

# dependabot通知の手動取り込みと運用方針の確立

## 現在有効な前提

- dependabot PRは通知として受け取り直接mergeしない。取り込みは手動branch＋`scripts/update-verification-metadata.sh`で行う。手順の正本はwork/scrum/README.md。
- GitHub ActionsのSHA pinはtagのdereference済みcommit SHAを使う。

## 残リスク

- moddev 2.0.151の差分詳細は未確認。問題時は2.0.150へ戻す。

## 次の行動

- なし。PR #548はmain `3b25365` へマージ済み。dependabot PR #533/#534は取り込み先をコメントしてclose済み。

## 参照

- 監査: `work/audits/deps_uptake_547_2026-12-20.md`
- Issue #547
