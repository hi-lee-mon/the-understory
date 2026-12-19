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
- measurementはIssue #415 / HG-0335で、現行アルファ期はclass同梱を正式判断としつつ、公開buildのlistener/network/client登録を閉じた。完全な物理除去、署名/配布形態、Dependabot PR再評価、GitHub側security設定は未完了である。
- measurement公開build gateと登録guardは入ったが、配布パッケージ全体の完了ではない。

## 残リスク
- 公開直前まで放置すると、guard退化による無同意計測、依存更新、署名/配布手順の漏れが出る。verify class/test resourceは除外済みで、measurementクラスは正式判断どおり公開jarへ残るが公開buildの登録経路は閉じている。guard退化はR-62で監視する。

## 次の行動
- 次はDependabot PR #208/#209再評価、署名、GitHub Release/Modrinth/CurseForge公開手順を分ける。measurement完全物理除去を扱う場合は、hook抽象化と保存migrationを同じ将来Issueとして切り分ける。

## 要点

監査問題16。公開前でよいが、第2章中に配布分離だけ先に済ませる。Issue #411でspike名残のmetadataと権利表記を閉じ、Issue #413で検証harnessと検証専用contentの同梱を閉じ、Issue #415でmeasurementの公開build登録経路を閉じた。残りは依存配布、署名、公開手順を整理する。measurement完全物理除去は保存migrationとhook抽象化を伴う将来課題である。

## 推奨方針

- mod metadataとLICENSE/第三者素材表示はHG-0333で完了
- measurementクラスは現行アルファ期公開同梱の正式判断済み。公開buildの登録経路はHG-0335で閉じた。完全物理除去は将来Issueで判断する
- Dependabot PR #208/#209を依存更新の一環として再評価する
