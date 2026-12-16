---
{
  "id": "HG-0306",
  "title": "開発プロセス改善v1",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "merge readiness・CI分類・handoff鮮度・closeout統合でプロセス税とレビュー証跡欠落を減らす",
  "priority": 5,
  "issues": [337],
  "prs": [],
  "refs": [
    "work/audits/2026-12-16_process_retrospective.md",
    "work/scrum/README.md",
    "work/scrum/impl_guide.md",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0305"
    },
    {
      "rel": "references",
      "target": "HG-0303"
    }
  ]
}
---

# 開発プロセス改善v1

## 現在有効な前提
- プロセス振り返りとIssue #337は作成済みで、改善v1はbranch `devin/1797390654-process-improvement-v1` 上のWIPである。
- 4つのscript雛形があり、selftestはすべてpassするが、CI/docs/handoff validationへまだ接続していない。

## 残リスク
- `process_metrics.py` のPR分類は簡易heuristicで、最初の手作業分類と完全一致はしない。
- Devin Reviewはquota不足でskipでもSUCCESSになるため、実施済みレビューと混同しないこと。

## 次の行動
- workflow分類、fast gate組込み、handoff鮮度validation、scrum文書更新を実装する。
- WIP commitとIssue #337進捗コメントを残し、permission mode `smart` が効く新セッションへ引き継ぐ。

## 引き継ぎメモ（2026-12-16）

### なぜ中断するか

ユーザーがDevin CLIの確認ダイアログ多発を問題視し、デフォルトを `smart` に変更した。`~/.config/devin/config.json` へ `"permission_mode": "smart"` を追加済みで、backupは `~/.config/devin/config.json.bak-before-smart-20261216-133011`。現在セッションには反映されていない可能性が高いので、新セッションへ引き継ぐ。

### 現在のbranchとファイル

branch: `devin/1797390654-process-improvement-v1`

未commitだったWIPは、このnode更新後にWIP commitしてpushする。対象ファイル：

- `work/audits/2026-12-16_process_retrospective.md` — 証拠付き振り返り。natural-japanese lintは低burstiness警告1件だけ残し、レポートとしては許容判断
- `scripts/classify_change_risk.py` — 実装済み。`--selftest` PASS。docs/work/handoff等を `fast-only`、mod/scripts/workflow/schema等を `standard` へ分類
- `scripts/pr_merge_readiness.py` — 実装済み。`--selftest` PASS。`Devin Review` のdescriptionに `Full review skipped` / `trial expired` / `no credits remaining` があるものはレビュー証跡にしない
- `scripts/review_context.py` — 実装済み。`--selftest` PASS。変更pathからchecklist IDをcore/canonical/privacy/persistence/worldgen/entity/network/verification/ui/processへ分類
- `scripts/process_metrics.py` — 実装済み。`--selftest` PASS。offline quick行計測は13行/3ノードを検出。当初frontmatter込みで0件になるbugがあったが、`parse_node`経由へ修正済み

### 重要な証拠

- 直近120PR中 closeout/handoff系は50件。2026-12-15以降は20/45件。
- closeout系PRとmerge後pushでサンプル内約219分のCI。
- 直近closeout 18件中17件はdocs/work/STATEのみ。
- 直近60PR中54件の `Devin Review: SUCCESS` は `Full review skipped: trial expired and no credits remaining`。緑statusを実レビューとみなさない。
- PR #329はbuild FAILUREでmerge済み。mainにbranch protectionがない。
- handoff quick行180字超はHG-0108/HG-0109/HG-0110に13行。最長462字。
- Issue #337は作成済み。bodyには三問・受入条件・非目標を記入済み。レビューskipの証拠も追記済み。

### 次セッションでやること

1. `git checkout devin/1797390654-process-improvement-v1` し、最新をpullする。
2. `python3 scripts/handoff_graph.py brief HG-0306` とIssue #337を読む。
3. `scripts/classify_change_risk.py` を `.github/workflows/build-security.yml` へ接続する。PRではbase sha、pushではbefore shaを使い、`fast-only` ならGradle setup/standard gateをskipする。schedule/dispatchは常にstandard。
4. fast gateへ4scriptのselftestを追加する。
5. handoff graph validationへquick行長（非archive、180字）とblocked依存解消検査を追加し、selftestも更新する。
6. HG-0108/HG-0109/HG-0110のquick sectionを短く直し、完了ログは詳細節へ移す。HG-0002の陳腐化、HG-0200のblocked残留、HG-0202/HG-0206/HG-0207の外部blocker明示も直す。
7. `work/scrum/README.md` / `impl_guide.md` へcloseout原則廃止、merge readiness、レビュー代替記録、分割Issueの三問継承、review_context利用を書く。
8. `.github/workflows` とscriptsを変更するため、fastだけでなくstandard gateも必要。schema/保存形式には触れない予定なのでfullは不要と判断できるが、変更範囲を確認して判断する。
9. PR作成時は `pr_merge_readiness.py` を使う。Devin Reviewがskipなら、PR本文へ `独立レビュー記録` としてchecklist自己レビュー・review_context適用結果・検証範囲・残リスクを明記する。
10. Issue #33へ新優先順位を記録する。推奨は #317 → 必要な核心台詞実装 → #315/#316 → HG-0111。

### まだやっていないこと

- workflow変更、fast gate組込み、handoff validation強化、既存node修正、scrum文書更新、Issue #33更新、PR作成、risk register受入票、Issue #337 close。
- `process_metrics.py` を実際のGitHubデータへ実行した結果の最終確認（`--offline`は確認済み。networked modeは未実行）。
- closeout PRを出さず、改善PR本体にhandoff/risk更新を含める新運用の実践。
