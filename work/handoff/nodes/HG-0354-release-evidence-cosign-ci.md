---
{
  "id": "HG-0354",
  "title": "release evidence cosign keyless CI",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "公開tag CIでrelease evidenceへcosign keyless署名し、検証済みartifactとして残す",
  "priority": 144,
  "issues": [
    468
  ],
  "prs": [
    469
  ],
  "refs": [
    ".github/workflows/release-evidence.yml",
    "scripts/check_release_tag.py",
    "scripts/check_release_evidence_workflow.py",
    "scripts/create_release_evidence.py",
    "scripts/check_release_evidence.py",
    "docs/43_release_plan.md",
    "docs/76_security_supply_chain.md",
    "work/audits/cosign_release_evidence_ci_468_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0348"
    }
  ]
}
---

# release evidence cosign keyless CI

## 現在有効な前提

- `.github/workflows/release-evidence.yml` はtag `v{mod_version}-mc{mc_version}` とworkflow_dispatchで動く。
- tag push時はtagと `mod/gradle.properties` のversion一致を必須にする。workflow_dispatchは手動検証用で、artifact名と `release_channel` をtag用と分ける。
- workflowはbuild、asset再生成一致、release package、built jar smoke、cosign keyless署名、`cosign verify-blob`、release evidence verify、artifact保存まで行う。
- GitHub Release作成・Modrinth/CF投稿はしない。
- 外部Actionはcommit SHA pin。job permissionsは `contents: read` と `id-token: write` だけ。

## 残リスク

- 実際のtag pushによるSigstore OIDC端到端疎通は未確認。初回tag実行は公開実施票で確認する。
- `cosign verify-blob` のidentity正規表現は本repo/workflow固定である。repo renameやworkflow rename時は更新が要る。
- 手動実行artifactは公開tagの正本ではない。公開操作ではtag push runのartifactを使う。

## 次の行動

- 完了済み。参照のみ。実際のtag pushによる初回疎通確認は公開実施票で行う。
- HG-0112残件はGitHub側security設定、実際の公開手順の運用練習、measurement物理除去判断である。

## 要点

公開jarは人の手元で署名するのではなく、tag CIがOIDCで署名する。長期秘密鍵をrepoへ置かず、公開操作はtag CI artifactを正本にできる。

## 完了条件

- release evidence署名workflowがmainへある
- fast/standard gateとCIがPASSする
- docs/43・docs/76・risk受入・Issue #468完了が揃う
