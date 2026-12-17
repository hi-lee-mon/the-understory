---
{
  "id": "HG-0311",
  "title": "SER08縁の民訪問客の稀滞在",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "edge_resident_visitorを0〜1の稀滞在として実装。SER08対話・退去・周期またぎ防止まで完了",
  "priority": 2,
  "issues": [354, 366],
  "prs": [367],
  "refs": [
    "mod/src/main/java/com/understory/village/EdgeResidentVisitService.java",
    "mod/src/main/resources/data/understory/understory_content/placements/chapter01/village/village_edge_resident_visitor.json",
    "mod/src/main/java/com/understory/verify/Vs22VillageCoreVerification.java",
    "docs/25_characters.md",
    "docs/40_vertical_slice_plan.md",
    "docs/52_lore_fragments.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0309"
    }
  ]
}
---

# SER08縁の民訪問客の稀滞在

## 現在有効な前提
- `edge_resident_visitor` は `reef_resident_*` とは別roleで、`village_visitor_plot` と `village_resident_home_plot` の2点だけを巡回する。
- 滞在はoverworld正本のgameTimeを120000tick周期で見る。25000〜35000tick位置だけ滞在でき、実時間100分に1回・最大10分である。
- 新しい保存schemaは増やさず、初回挨拶と滞在周期は訪問个体のentity NBTへ閉じ込める。前周期の身体は後周期で再利用しない。

## 残リスク
- 初回挨拶はプレイヤーごとではなく滞在个体ごとである。マルチで2人目以降はローテーションから入りうる。
- 稀滞在の間隔・滞在時間・30秒猶予は正典数値ではなく実装チューニング値で、実機の遭遇感で調整しうる。
- 出現・退去は距離だけを見た最小形で、視線内pop-in/pop-outを完全には防がない。

## 次の行動
- 完了済み。SER09名を持たない住人またはSER12捨て場の番人を実装するときだけ参照する。

## 要点

- 51-U3-Q3どおり、縁の民の住処と訪問客滞在場は器だけを常設し、常駐住人は置かない。
- 国次元はfixedTimeなので、描画用dayTimeではなく進行するoverworld正本のgameTimeを滞在判定に使う。
- window中は0〜1体だけをensureし、window外では新規生成しない。見られていない个体は去り、30秒猶予を過ぎた滞留は観測中でも畳む。
- chunk未読のまま残った前周期bodyが後周期の訪問客へ化けないよう、生成時のvisit cycleをNBTへ持たせてhidden sectionまで畳む。
- deferred監査retryでは、既存身体の重複監査と新規出現を分け、新規出現側だけpop-in遮断つきの通常入口へ戻す。
- SER08の2行は `VillagerDialogueService` へ正典どおり入り、初回は「縁の地は、あんたの世界の側にある場所だよ。」を返す。バニラ取引UIは開かない。

## 詳細

設計判断・受入条件はIssue #366、レビューと回帰証跡はPR #367を参照する。実装メモはdocs/75 §3.41、再発防止は `work/scrum/review_checklist.md` D141〜D144を参照する。
