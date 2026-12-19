---
{
  "id": "HG-0112",
  "title": "配布・依存・公開パッケージ",
  "type": "release",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える",
  "priority": 120,
  "refs": [
    "docs/76_security_supply_chain.md",
    "docs/43_release_plan.md",
    "work/audits/2026-12-13_problem_inventory.md"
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
- measurement物理分離、署名/配布形態、Dependabot PR再評価、GitHub側security設定は未完了である。
- measurement公開build gateは別改善で入ったが、配布パッケージ全体の完了ではない。

## 残リスク
- 公開直前まで放置すると、計測prod有効化、依存更新、署名/配布手順の漏れが出る。verify class/test resourceは除外済みだが、measurementクラスは公開jarへ残っている。

## 次の行動
- 次はmeasurement物理分離の境界を実装Issue化する。その後にDependabot PR #208/#209再評価、署名、GitHub Release/Modrinth/CurseForge公開手順を分ける。

## 要点

監査問題16。公開前でよいが、第2章中に配布分離だけ先に済ませる。Issue #411でspike名残のmetadataと権利表記を閉じ、Issue #413で検証harnessと検証専用contentの同梱を閉じた。残りはmeasurement、依存配布、署名を整理する。

## 推奨方針

- mod metadataとLICENSE/第三者素材表示はHG-0333で完了
- measurementクラスを公開runtimeから分離するか、公開同梱する正式判断を行う
- Dependabot PR #208/#209を依存更新の一環として再評価する
