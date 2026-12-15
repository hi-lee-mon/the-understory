---
{
  "id": "HG-0207",
  "title": "GitHubセキュリティ設定の所有者作業",
  "type": "release",
  "status": "blocked",
  "canonicality": "operational",
  "truth": "external",
  "updated": "2026-12-15",
  "summary": "dependency alerts・Dependabot security updates・private vulnerability reportingはAPI権限不足のため所有者がGitHub設定で有効化する必要がある",
  "priority": 150,
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    }
  ]
}
---

# GitHubセキュリティ設定の所有者作業

## 現在有効な前提
- Dependency alerts・Dependabot security updates・private vulnerability reportingはAPI権限不足で有効化できず、所有者のGitHub設定作業が必要である。

## 残リスク
- 公開前まで放置すると依存脆弱性や報告導線の検出が遅れる。

## 次の行動
- 公開前ゲートへ入る前に、リポジトリ所有者がGitHub Settingsで有効化する。

## 要点

Dependency alerts / Dependabot security updates / private vulnerability reporting はAPI権限不足で有効化できなかった。リポジトリ所有者が GitHub Settings > Advanced Security（https://github.com/hi-lee-mon/the-understory/settings/security_analysis）から有効化する。

公開前ゲートへ入る前までに必要。監査フォロー自体は止めない。
