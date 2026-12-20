---
{
  "id": "HG-0359",
  "title": "S2-08携行品UIと容量規則",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "携行品の容量表示・部分収納・vanilla bundle互換を、共有計上規則で一致させた",
  "priority": 2,
  "issues": [138],
  "prs": [485],
  "refs": [
    "docs/75_vertical_slice_implementation_design.md",
    "mod/src/main/java/com/understory/item/PortableContainerDisplay.java",
    "mod/src/main/java/com/understory/mixin/BundleItemMixin.java",
    "mod/src/main/java/com/understory/transfer/CarryInteractionGuard.java",
    "mod/src/main/java/com/understory/verify/Vs05CarryFilterVerification.java",
    "work/audits/portable_container_ui_138_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0205"
    },
    {
      "rel": "references",
      "target": "HG-0101"
    }
  ]
}
---

# S2-08携行品UIと容量規則

## 現在有効な前提

- 携行品の最終操作形は専用画面ではなく、vanilla bundleのcursor/slot操作である。
- 表示・収納ガード・復路フィルタは `CarrySchema.countUnregisteredUnprocessedContents` を共有し、nested contentsまで同じ深さで数える。
- 未登録・未加工の収め物だけが容量を消費し、登録済み品・通常品・浄化済み品は消費しない。
- 単純な未登録・未加工スタックは残り容量まで部分収納し、超過分はcursor/slotへ残す。中身を持つ器は分割できないため器ごと拒否する。
- `minecraft:bundle` は容量6の携行品として、`minecraft:white_shulker_box` のような容量未定義の器へ0容量を出さない。

## 残リスク

- 実client確認は国次元のsurvival inventoryにおける代表的な1系統であり、MOD環境差や長時間プレイの体感までは網羅していない。
- 携行証明と復路フィルタの意味変更はIssue #139のx-high設計TODO待ちであり、本Issueでは既存の返却・登録境界を変えていない。

## 次の行動

- 完了済み。参照のみ。携行品容量やnested contentsの数え方を変える変更では、表示・収納ガード・復路フィルタの共有計上を分岐させず、VS-05/23/28回帰を確認する。

## 要点

容量表示が `/64` のvanilla重量へ見えると、正典容量6の器では6個まで入るはずの操作が不具合に見える。反対に表示だけ正本へ寄せて実挙動が残ると、プレイヤーは公平でない境界を学ぶ。そこで表示・収納・復路の三箇所を同じ計上関数へ寄せ、入れ子の器でも容量倍化を作らない形へした。

視覚表現は数値行 `拾得容量 x/y`、計上対象の説明行、容量比バーで構成する。色だけに頼らず、満杯時も数値で分かる。部分収納では説明チャットを流さず、余りがcursor/slotへ残る結果そのものをUIの答えにする。

## 完了条件

- 器ごとの計上対象とUI表示が一致する
- 入れ子・エンダーチェスト・復路フィルタで容量倍化や抜け道がない
- 実clientで容量超過時の結果が直感的に分かる
- VS-05/23/28関連回帰がPASSする
- PR/CI/merge/Issue #138 close/risk受入が完了する

## 完了証跡

- VS-05 `pass=32 fail=0`、VS-23 `pass=102 fail=0`、VS-28 `pass=69 fail=0`、VS-31 `pass=47 fail=0`。
- 全件通常回帰50件ALL PASS、全件再起動回帰11件ALL PASS。
- fast/standard gate PASS。
- 実clientで空pouch `0/6`、8個投入後のcursor残余2個、満杯 `6/6` と赤バーを確認。
- PR #485を作成した。
- 詳細レビューは `work/audits/portable_container_ui_138_2026-12-20.md`。
