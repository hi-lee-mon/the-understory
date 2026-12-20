---
{
  "id": "HG-0112",
  "title": "配布・依存・公開パッケージ",
  "type": "release",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える",
  "priority": 120,
  "refs": [
    "docs/76_security_supply_chain.md",
    "docs/43_release_plan.md",
    "work/audits/2026-12-13_problem_inventory.md",
    "work/todo/xhigh_measurement_physical_removal_474.md",
    "work/handoff/nodes/HG-0356-measurement-removal-xhigh-todo.md",
    "SECURITY.md",
    "work/handoff/nodes/HG-0357-security-policy.md",
    "work/handoff/nodes/HG-0358-publication-dry-run.md",
    "work/handoff/nodes/HG-0376-reproducible-release-jar.md",
    "work/handoff/nodes/HG-0377-release-evidence-repro-gate.md",
    "work/handoff/nodes/HG-0378-release-evidence-public-gates.md",
    "work/handoff/nodes/HG-0379-release-evidence-gate-record.md",
    "work/handoff/nodes/HG-0380-release-evidence-workflow-run.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0111"
    },
    {
      "rel": "next",
      "target": "HG-0113"
    }
  ]
}
---

# 配布・依存・公開パッケージ

## 現在有効な前提
- 公開jarの版数・命名・mods metadata・LICENSE/第三者表記はIssue #411 / HG-0333で整い、fast/standard gateの機械検査へ入った。
- 検証harnessと検証専用contentはIssue #413 / HG-0334で公開jarから外れ、built jar smokeとabsence lintへ入った。
- measurement登録境界はHG-0335、Dependabot採用はHG-0336、cosign keyless CIはHG-0354で完了。measurement物理除去はIssue #474 / HG-0356でx-high TODOへ切り分け済み。
- 脆弱性報告窓口はHG-0357でrepo内整備済み。GitHub側security設定と実公開手順は未完了。
- release evidence生成はHG-0112系で整い、公開gate記録・workflow run記録・reproducible build結果記録はHG-0379/HG-0380/HG-0381で完了。

## 残リスク
- 公開直前まで放置すると、guard退化による無同意計測、署名/配布手順の漏れが出る。verify class/test resourceは除外済みで、measurementクラスは正式判断どおり公開jarへ残るが公開buildの登録経路は閉じている。依存更新手順はHG-0336でclean検証へ固定済み。guard退化はR-62で監視する。

## 次の行動
- 次は実公開操作または公開前ゲート残件の確認へ進む。GitHub側security設定は所有者操作。measurement完全物理除去は `work/todo/xhigh_measurement_physical_removal_474.md` がCOMPLETEになるまで実装しない。tag CI runの実在確認は公開実施票で行う。

## 要点

監査問題16。公開前でよいが、第2章中に配布分離だけ先に済ませる。Issue #411でspike名残のmetadataと権利表記を閉じ、Issue #413で検証harnessと検証専用contentの同梱を閉じ、Issue #415でmeasurementの公開build登録経路を閉じ、Issue #419でModDev/Gradle更新とdependency verificationの保守手順を閉じた。残りは実公開操作・tag CI端到端確認・GitHub側security設定・必要ならOS差まで含む完全な再現build環境判断である。measurement完全物理除去は保存migrationとhook抽象化を伴うx-high設計課題として切り分けた。

## 推奨方針

- mod metadataとLICENSE/第三者素材表示はHG-0333で完了
- measurementクラスは現行アルファ期公開同梱の正式判断済み。公開buildの登録経路はHG-0335で閉じた。完全物理除去は将来Issueで判断する
- Dependabot PR #208/#209はIssue #419で採用済み。将来の依存更新はHG-0336のclean metadata再生成手順へ従う
