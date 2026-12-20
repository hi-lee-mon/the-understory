---
{
  "id": "HG-0357",
  "title": "脆弱性報告窓口",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "SECURITY.mdで脆弱性報告の非公開導線とdocs/76接続lintを整備する",
  "priority": 178,
  "issues": [
    478
  ],
  "prs": [
    479
  ],
  "refs": [
    "SECURITY.md",
    "docs/76_security_supply_chain.md",
    "scripts/check_security_policy.py",
    "scripts/run-verification-gate.sh",
    "work/audits/security_policy_478_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0354"
    }
  ]
}
---

# 脆弱性報告窓口

## 現在有効な前提

- `SECURITY.md` が脆弱性報告の正本である。
- 公開Issue・PR・コメントへ再現手順、悪用コード、影響範囲、save、ログを書かない。
- 第一窓口はGitHub SecurityタブのPrivate Vulnerability Reporting。未設定時は `[security-contact]` の低暴露Issueだけを作り、詳細はdraft security advisory等の非公開経路へ移す。
- `scripts/check_security_policy.py` はSECURITY.mdとdocs/76の接続をfast gateで検査する。

## 残リスク

- GitHub側private vulnerability reportingの有効化は所有者操作であり未完了である。
- 実際のtag pushによるSigstore OIDC端到端疎通と、実公開手順の運用練習は残件である。

## 次の行動

- 完了済み。参照のみ。GitHub側security設定はユーザー/所有者が行う。
- 次は実公開手順の運用練習または公開実施票の機械化へ進める。

## 要点

脆弱性報告は公開Issueへ詳細を書かせないことが最重要である。SLAは単独開発で守れないため約束せず、save破壊・権限昇格・privacy侵害・supply chain侵害を優先する。依存上流の問題とMOD本体の悪用経路を分けて受け取る。

## 完了条件

- `SECURITY.md` がmainへある
- `scripts/check_security_policy.py` のcheck/selftestがfast gateへ入る
- docs/76がSECURITY.mdを正本として参照する
- PR/CI/merge/Issue #478 close/risk受入が完了する

## 完了証跡

- PR #479はmain `f189fdf` へマージ済みである。
- security policy check/selftest PASS。
- handoff graph generate/check/selftest PASS（89 nodes / 0 warnings）、fast gate PASS。
- standard gate PASS（startup smoke5件、VS-37再起動 `pass=50 fail=0`、OSV direct 0件）。
- RV-2026-12-20-12をdocs/42へ記録済みである。
