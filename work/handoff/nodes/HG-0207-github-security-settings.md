---
{
  "id": "HG-0207",
  "title": "GitHubセキュリティ設定の所有者作業",
  "type": "release",
  "status": "blocked",
  "canonicality": "operational",
  "truth": "external",
  "updated": "2026-12-20",
  "summary": "dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionは所有者がGitHub設定で有効化する必要がある",
  "priority": 150,
  "refs": [
    "work/audits/legacy_state_approval_cleanup_483_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    }
  ],
  "external_blocker": "リポジトリ所有者によるGitHub設定作業"
}
---

# GitHubセキュリティ設定の所有者作業

## 現在有効な前提
- Dependency alerts・Dependabot security updates・private vulnerability reportingに加え、main branch protectionとrequired build statusも所有者のGitHub設定作業が必要である。

## 残リスク
- 公開前まで放置すると依存脆弱性や報告導線の検出が遅れ、branch protectionがない間は赤いCIのままmergeできてしまう。

## 次の行動
- リポジトリ所有者がGitHub Settingsでsecurity機能を有効化し、main branch protectionへrequired build statusを設定する。

## 要点

Dependency alerts / Dependabot security updates / private vulnerability reporting はAPI権限不足で有効化できなかった。リポジトリ所有者が GitHub Settings > Advanced Security（https://github.com/hi-lee-mon/the-understory/settings/security_analysis）から有効化する。あわせてmain branch protectionを有効化し、required status checkへbuildを入れる。これはIssue #337の非目標であり、エージェントは設定を代行しない。

公開前ゲートへ入る前までに必要。監査フォロー自体は止めない。
