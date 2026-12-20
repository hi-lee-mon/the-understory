---
{
  "id": "HG-0358",
  "title": "公開手順dry-run",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "公開操作をせずにGitHub Releases/Modrinth/CurseForgeの公開実施票draftを生成する",
  "priority": 179,
  "issues": [
    481
  ],
  "prs": [
    482
  ],
  "refs": [
    "docs/43_release_plan.md",
    "docs/76_security_supply_chain.md",
    "scripts/create_publication_dry_run.py",
    "scripts/check_publication_dry_run.py",
    "work/audits/publication_dry_run_481_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0354"
    },
    {
      "rel": "references",
      "target": "HG-0357"
    }
  ]
}
---

# 公開手順dry-run

## 現在有効な前提

- `scripts/create_publication_dry_run.py` は公開操作・tag push・外部投稿を行わず、`mod/build/publication-dry-run/RP-DRAFT.md` だけを生成する。
- 生成票はrelease evidenceのjar名・SHA-256・署名statusを引き写し、3系統の掲載後hash照合とcosign bundle検証を確認欄へ持つ。
- local unsigned evidenceは形だけの予行演習用であり、実公開ではtag CI署名済みartifactを `--evidence-dir` へ渡す。
- `scripts/check_publication_dry_run.py` はdocs/43/76・fast gate接続・生成先ignoredをfast gateで検査する。

## 残リスク

- 実際のtag pushによるSigstore OIDC端到端疎通は未実施である。
- 実際の掲載可否、審査、外部ページ表示はdry-runでは確認できない。

## 次の行動

- 完了済み。参照のみ。実公開時はtag CI artifactを展開したevidenceで票を再生成し、`RP-YYYY-MM-DD-NN` へ転記する。

## 要点

dry-runは公開操作を自動化しない。操作者が見るべき値と確認欄を機械生成し、添付物漏れ・workflow_dispatch artifact混同・掲載後hash未照合を防ぐ。Modrinth/CurseForgeの初回project metadataとチャネル表記差も票へ入れた。

## 完了条件

- release evidenceから `RP-DRAFT.md` を生成できる
- jar実体とSHA256SUMSの一致、不正channel、不正release_refを検査できる
- docs/43/76から参照され、fast gateでcheck/selftestが動く
- 生成先がgit管理外である
- PR/CI/merge/Issue #481 close/risk受入が完了する

## 完了証跡

- fast/standard gate PASS。
- 実生成で `mod/build/publication-dry-run/RP-DRAFT.md` を確認した。
- PR #482を作成した。
- 詳細レビューと残件は `work/audits/publication_dry_run_481_2026-12-20.md`。
