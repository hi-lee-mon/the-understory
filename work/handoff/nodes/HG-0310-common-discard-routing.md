---
{
  "id": "HG-0310",
  "title": "共同箱と共同の捨て場ルーティング",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "共同箱投入を共同の捨て場へ届ける。LET04の48h村宛配達はIssue #362へ分離",
  "priority": 2,
  "issues": [354, 360, 362],
  "prs": [363],
  "refs": [
    "mod/src/main/java/com/understory/village/VillageCommonDiscardService.java",
    "mod/src/main/java/com/understory/village/VillageCommonDiscardData.java",
    "mod/src/main/java/com/understory/verify/Vs51CommonBinDiscardVerification.java",
    "docs/23_discard_grammar.md",
    "docs/38_numeric_tables/02_gear_devices.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0309"
    }
  ]
}
---

# 共同箱と共同の捨て場ルーティング

## 現在有効な前提
- Issue #360はTX-VIL-LET04をIssue #362へ分離し、共同箱投入と共同の捨て場ルーティングだけを対象にした。
- アイテムを持って共同箱を使うと投入、素手で使うと従来どおり帰還する。投入は国内の公共再配置なので個人投棄履歴・招待状・返礼へ入らない。
- 通常ガラクタは共有台帳の所有者別集計から共同の捨て場の景観へ集約し、個別性のある物は由来を保つ実物として拾える。
- VS-51はpass=26 fail=0。全件通常回帰41件・再起動回帰3件・fast/standard gateはPR #363でfail=0を確認済み。

## 残リスク
- 集約された通常ガラクタはitemId単位へ戻せず、共有台帳には所有者・分類・個数だけが残る。これは正典の集約漂着を優先した判断である。
- TX-VIL-LET04の48h村宛配達・着弾音・蓋演出・Toastは未実装で、Issue #362の範囲である。
- 景観ブロック量や実物の見え方は自動検証済みだが、村での実際の賑わい感は実機評価で調整しうる。

## 次の行動
- Issue #360はPR #363で完了処理中。村宛配達を実装するときはIssue #362とBD-VL-081を読む。

## 要点

- `VillageCommonDiscardService` は投入分類・共有台帳・集約景観・実物配送・SER10接続を担う。
- `VillageCommonDiscardData` は所有者別貢献量と生成済み集約景観位置を保存し、プレイヤー設置の同種blockを生成物と取り違えない。
- 同じ表示内容の実物は1束へ収束し、実体・住人・プレイヤー・落下物と重なる位置へ自動生成blockや実物を置かない。
- VS-51はfresh entityの即時lookupを避けるため、初回tickで世界操作、次tickで実体評価を行う。

## 詳細

設計判断と受入条件はIssue #360、48h村宛配達はIssue #362、レビューと回帰証跡はPR #363を参照する。
