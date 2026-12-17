---
{
  "id": "HG-0313",
  "title": "SER12捨て場の番人",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "edge_dump_keeperを現実側の共有縁の地へ実装。3日周期の稀滞在・SER12対話・退去/畳み替えまで完了",
  "priority": 2,
  "issues": [354, 370],
  "prs": [371],
  "refs": [
    "mod/src/main/java/com/understory/village/EdgeDumpKeeperService.java",
    "mod/src/main/java/com/understory/village/VillagerDialogueService.java",
    "mod/src/main/java/com/understory/village/VillageNpcService.java",
    "mod/src/main/java/com/understory/foreign/ForeignChunkService.java",
    "mod/src/main/java/com/understory/verify/Vs29ForeignChunkVerification.java",
    "docs/25_characters.md",
    "docs/40_vertical_slice_plan.md",
    "docs/52_lore_fragments.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0311"
    },
    {
      "rel": "references",
      "target": "HG-0312"
    }
  ]
}
---

# SER12捨て場の番人

## 現在有効な前提
- `edge_dump_keeper` は現実側の共有縁の地へ出る独立roleで、SER08の村訪問客とは別身体である。
- 出現はoverworld `dayTime` の3日周期・初日朝1000〜11000tickだけ。一意性はrole keyで、静的配置台帳へは書かない。
- 初回挨拶は滞在个体ごとのNBT、物語反応の解禁だけはプレイヤーごとの捨て場生成状態を見る。

## 残リスク
- 3日周期と朝のwindow長は正典に数値のない調整値なので、実機で遭遇しにくい/多いなら再調整する。
- 村側滞在・次元移動の実演・巡回・個別音声は最小形に入っていない。
- windowを逃すと次の周期まで会えないが、意図的な稀滞在として残す。

## 次の行動
- 完了済み。現実側接続NPCや村の縁の民住処の拡張をするときだけ参照する。

## 要点

- docs/25 §5とdocs/40 §2.3を読み合わせ、番人は村への訪問客ではなく現実側の縁の地に住む家番として分けた。
- 保存schemaは増やさず、時間窓はoverworld `dayTime`、個体の周期と初回挨拶はentity NBTへ閉じ込めた。
- 前周期bodyは再利用せず、hidden sectionまで読めた範囲で畳む。未知chunkは強制読込せずdeferred監査へ残す。
- 固定postの身体はcanonical materialize経路で中央へ戻す。早期returnでconfigureを省略する型はD146へ追加した。
- 正典3行は改変せず引用し、物語反応は本人の捨て場生成後だけローテーションへ加える。

## 詳細

設計判断・受入条件はIssue #370、レビューと回帰証跡はPR #371を参照する。実装メモはdocs/75 §3.43、再発防止は `work/scrum/review_checklist.md` D146を参照する。
