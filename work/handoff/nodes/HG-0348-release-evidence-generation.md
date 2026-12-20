---
{
  "id": "HG-0348",
  "title": "公開配布のrelease evidence生成基盤",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "build済み公開jarからchecksum・公開手順・署名statusを1コマンドで生成し、厳密照合をstandard gateへ組み込む",
  "priority": 121,
  "issues": [
    453
  ],
  "prs": [
    454
  ],
  "refs": [
    "scripts/create_release_evidence.py",
    "scripts/check_release_evidence.py",
    "scripts/release_evidence_common.py",
    "docs/76_security_supply_chain.md",
    "docs/43_release_plan.md",
    "docs/42_risk_register.md",
    "work/audits/release_evidence_453_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    }
  ]
}
---

# 公開配布のrelease evidence生成基盤

## 現在有効な前提
- Issue #453の実装PRは #454。実際の公開・tag・外部投稿・秘密鍵追加は行わない。
- `python3 scripts/create_release_evidence.py` がbuild済み公開jarから`mod/build/release-evidence/`を作る。
- 証跡はgit管理外のbuild成果物で、jar・`SHA256SUMS.txt`・`release-evidence.md`・検証手順・署名statusを持つ。
- 署名は`UNDERSTORY_RELEASE_SIGN=1`の時だけcosign keylessを試す。未導入はunsigned fallback、実行失敗はerrorである。
- sigstore形式は公式推奨の`--bundle`による`.sigstore.json`であり、legacy sig/crtはlintで拒否する。

## 残リスク
- checksumだけでは公開ページごとの差替えに弱い。R-63で監視し、署名本格運用は公開フェーズで判断する。
- GitHub側security設定と公開操作の運用練習は所有者操作として残る。

## 次の行動
- PR #454のCIが緑ならmergeし、Issue #453 close後に本nodeをcompletedへ更新する。
- 次の配布残件はcosign keyless CI判断、GitHub側security設定、実公開手順の運用練習である。

## 要点

fast gateはscript/docs/gitignore/tracked混入の静的検査とselftestを行い、standard gateは実際にrelease evidenceを生成して元jarとchecksum・署名statusの一致を確認する。これにより未build環境のfast gateを壊さず、公開前には実artifactを機械確認できる。

## 検証

- create/check selftest PASS
- 実jarに対するcreate/verify PASS
- fast/standard gate PASS
