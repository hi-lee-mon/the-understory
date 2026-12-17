---
{
  "id": "HG-0309",
  "title": "SER10住人反応定型",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "村内のL1/L2投入へ近傍住人が正典5定型で反応する第1段。共同箱配達はIssue #360へ分離",
  "priority": 2,
  "issues": [354, 359, 360],
  "prs": [361],
  "refs": [
    "mod/src/main/java/com/understory/village/VillagerReactionService.java",
    "mod/src/main/java/com/understory/verify/Vs50VillagerReactionVerification.java",
    "docs/23_discard_grammar.md",
    "docs/52_lore_fragments.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0109"
    }
  ]
}
---

# SER10住人反応定型

## 現在有効な前提
- Issue #359は#354のSER10第1段。村内のL1/L2投入だけを対象にし、共同箱配達と共同の捨て場ルーティングはIssue #360へ分離した。
- 反応は対話ローテーションではなく村イベント。正典5行を改変せず、近傍の村役割NPCの名前付きで近傍プレイヤーへ表示する。
- 分類は既存のDiscardObjectKindと章アフィニティを使い、大きな物＞怖い物＞宝物＞まとめて＞ガラクタ山の順で判定する。まとめて閾値は実装チューニング値8個。
- VS-50はpass=17 fail=0。vs50/vs15/vs02/vs03のworkers=4並列、vs15/vs02/vs22/vs28の個別回帰、fast/standard gateでfail=0を確認済み。

## 残リスク
- 村の共同箱は帰還口のままで投棄受付がなく、TX-VIL-LET04も未実装。SER10の着弾側はIssue #360未完。
- 村内へ置いた箱への投入は反応するが、国の中での二度棄てルーティングそのものは本件では変えていない。
- 反応表示は既存対話と同じsystem chat。専用の吹き出しUIはなく、表示距離16ブロックを外れると見えない。

## 次の行動
- PR #361のCIとDevin Reviewを通し、結果を記録してマージする。
- 完了時にIssue #359を閉じ、Issue #354へSER10残件がIssue #360であることを記録する。

## 要点

- `VillagerReactionService` が分類・近傍住人選定・60tick抑制・system chat表示・検証用イベント発行を担う。
- `L1TrashBinService` のL1/L2投入完了後にだけ発火し、村外や国以外の次元では発火しない。
- canon traceability lintの`TX-VIL-SER10`既知ギャップ登録は解除済みで、行単位lintはpassする。
- 検証はVS-50を新設し、5定型・村外否定・近傍住人なし否定・60tick抑制を自動確認する。

## 詳細

設計判断と受入条件はIssue #359、共同箱側の残設計はIssue #360を参照する。
