---
{
  "id": "HG-0309",
  "title": "SER10住人反応定型",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "村内L1/L2投入へのSER10反応はPR #361で完了。共同箱配達はIssue #360",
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
- Issue #359はPR #361（main c8e3876）で完了。村内のL1/L2投入だけを対象にし、共同箱配達と共同の捨て場ルーティングはIssue #360へ分離した。
- 反応は対話ローテーションではなく村イベント。正典5行を改変せず、近傍の村役割NPCの名前付きで近傍プレイヤーへ表示する。
- 分類は既存のDiscardObjectKindと章アフィニティを使い、大きな物＞怖い物＞宝物＞まとめて＞ガラクタ山の順で判定する。まとめて閾値は実装チューニング値8個。
- VS-50はpass=20 fail=0。vs50/vs15/vs02/vs03のworkers=4並列、vs15/vs02/vs22/vs28の個別回帰、fast/standard gate、CI buildでfail=0を確認済み。

## 残リスク
- 村の共同箱は帰還口のままで投棄受付がなく、TX-VIL-LET04も未実装。SER10の着弾側はIssue #360未完。
- 村内へ置いた箱への投入は反応するが、国の中での二度棄てルーティングそのものは本件では変えていない。
- 反応表示は既存対話と同じsystem chat。専用の吹き出しUIはなく、表示距離16ブロックを外れると見えない。

## 次の行動
- Issue #359は完了済み。次はIssue #360で共同箱の投棄受付・共同の捨て場ルーティング・村宛配達を設計する。

## 要点

- `VillagerReactionService` が分類・近傍住人選定・60tick抑制・system chat表示・検証用イベント発行を担う。
- `L1TrashBinService` のL1/L2投入完了後にだけ発火し、村外や国以外の次元では発火しない。
- canon traceability lintの`TX-VIL-SER10`既知ギャップ登録は解除済みで、行単位lintはpassする。
- 検証はVS-50を新設し、5定型・村外否定・近傍住人なし否定・60tick抑制を自動確認する。

## 詳細

設計判断と受入条件はIssue #359、共同箱側の残設計はIssue #360を参照する。
