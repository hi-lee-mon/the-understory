---
{
  "id": "HG-0306",
  "title": "開発プロセス改善v1",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "merge readiness・CI分類・handoff鮮度・closeout統合で運用負荷とレビュー証跡欠落を減らす",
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
- CI分類・merge readiness・review context・process metricsの4scriptがCI/fast gateへ接続済み。closeoutは実装PRへ同梱する運用。
- 本ノードのcloseoutはIssue #337の実装PR本体へ同梱する新運用の初実践で、PR番号はIssue #337のタイムラインから辿る。

## 残リスク
- `process_metrics.py` のPR分類は簡易heuristicで、独立レビュー代替記録は独立レビューより弱い。
- main branch protectionは所有者作業(HG-0207)で、導入まではmerge readinessが代替停止線に留まる。

## 次の行動
- 完了済み。参照のみ。週次点検では `process_metrics.py` を再計測し、closeout比率とskip緑の推移をR-54の早期警戒指標へ照合する。

## 要点

- 4script：`classify_change_risk.py`(変更pathをfast-only/standardへ分類)・`pr_merge_readiness.py`(build成功とレビュー証跡を確認)・`review_context.py`(変更pathからchecklist ID抽出)・`process_metrics.py`(closeout比率・レビュー証跡・quick行長の再計測)。すべてselftestつきでfast gateへ組込み済み。
- CIは `.github/workflows/build-security.yml` で変更分類を実行し、fast-onlyならGradle setup/standard gateをskipする。schedule/dispatchは常にstandard。
- handoff validationは非archiveノードのquick行180字とblocked依存解消を検査する。
- `work/scrum/README.md`/`impl_guide.md` にcloseout原則廃止・merge readiness・レビュー代替記録・分割Issue三問継承を明文化済み。
- リスク台帳へR-54(merge判断の形骸化)を追加済み。

## 詳細

### 根拠となった証拠（2026-12-16時点）

- 直近120PR中 closeout/handoff系は50件。2026-12-15以降は20/45件。
- closeout系PRとmerge後pushでサンプル内約219分のCI。
- 直近60PR中54件の `Devin Review: SUCCESS` は `Full review skipped: trial expired and no credits remaining`。
- PR #329はbuild FAILUREでmerge済み。mainにbranch protectionがない。
- handoff quick行180字超はHG-0108/HG-0109/HG-0110に13行。最長462字。本改善で0件へ解消。

### 完了時の再計測（2026-12-16・networked mode）

- merged PR sample 60件中 closeout/handoff系28件(46.7%)——改善前の蓄積分。今後の比率低下を週次で確認する。
- handoff quick行180字超は0行/0ノードへ解消済み。
- Devin Review実施5件/skip緑54件——review証跡の確認は引き続きmerge readiness依存。

### 検証

- 4scriptのselftest PASS、handoff validate/check/selftest PASS、fast gate PASS。
- 本PRはscripts/workflowを含むためstandard分類となり、CIでstandard gateが実行される。
