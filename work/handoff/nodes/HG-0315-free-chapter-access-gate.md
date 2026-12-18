---
{
  "id": "HG-0315",
  "title": "第2〜4章同時解放ゲート",
  "type": "decision",
  "status": "completed",
  "canonicality": "canon",
  "truth": "docs",
  "updated": "2026-12-17",
  "summary": "Issue #373のゲート設計はdocs/13 §4へ確定。地形常時生成・共有結末record判定・未クリア時コンテンツ非活性の共通ルール",
  "priority": 2,
  "issues": [373, 140],
  "refs": [
    "docs/13_progression_map.md",
    "docs/32_system_specs.md",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    }
  ]
}
---

# 第2〜4章同時解放ゲート

## 現在有効な前提
- 地形と接続路は常時生成し、worldgenは進行状態を参照しない。
- 解放判定は共有結末recordだけを見る。個人の綴じ/見届け記録は予告・導線・追体験へ使う。
- 未クリア時は物理侵入を許すが、章コンテンツは非活性。霧・逆流・灯り・気配で折り返す。

## 残リスク
- 未実装。個別章がgate regionや「まだ読めない」応答を忘れると、正典だけが空振りする。
- Chapter 2のgate霧と本来の霧進行を分けないと、未クリア探索が霧cellを進めてしまう。

## 次の行動
- 完了済み。C2-02以降の実装Issueはdocs/13 §4とdocs/79 §5.2を受入条件にする。

## 要点

- 第2〜4章は`free_order`として、共有層で第1章が綴じ済みなら同時解放する。第5章は全`free_order`章の綴じ済みで開く。
- ボス撃破だけでは開かず、結末の綴じ確定を解放とする。解放は一度きりで後戻りしない。
- 後発加入者・未目撃者・offlineだった者も、共有worldが解放済みなら通行できる。未解放worldでは別worldの経験を持ち込めない。
- 未クリア時のインタラクトは無反応にせず、かすれ・揺れ・音・気配の一文で「まだ読めない」ことを返す。
- 解放後はgate抑制だけを解除し、章本来の初期状態から始める。Chapter 2ではgate霧を消しても章本来の初期霧は残る。

## 詳細

正本はdocs/13_progression_map.md §4。マルチ混在はdocs/32_system_specs.md §6、Chapter 2適用と検証観点はdocs/79_chapter02_slice_implementation_plan.md §5.2/§14を参照する。代替案と却下理由はIssue #373の熟考コメントを参照する。
