---
{
  "id": "HG-0312",
  "title": "SER09名を持たない住人",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "nameless_residentを聞き役の場の受付として実装。SER09対話・2点巡回・個人面識schema v2まで完了",
  "priority": 2,
  "issues": [354, 368],
  "prs": [369],
  "refs": [
    "mod/src/main/java/com/understory/village/VillagerDialogueService.java",
    "mod/src/main/java/com/understory/attachment/PlayerVillageState.java",
    "mod/src/main/resources/data/understory/understory_content/placements/chapter01/village/village_nameless_resident.json",
    "mod/src/main/java/com/understory/verify/Vs22VillageCoreVerification.java",
    "mod/src/main/java/com/understory/verify/Vs36SaveSchemaVerification.java",
    "docs/25_characters.md",
    "docs/40_vertical_slice_plan.md",
    "docs/52_lore_fragments.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0309"
    },
    {
      "rel": "references",
      "target": "HG-0311"
    }
  ]
}
---

# SER09名を持たない住人

## 現在有効な前提
- `nameless_resident` は1人だけの永住NPCで、初期postは聞き役の場の受付、巡回は聞き役の場と図鑑部屋の2点だけである。
- 初回の挨拶はプレイヤーごとに返し、`PlayerVillageState` schema v2の `nameless_resident_met` を正本にする。v1/未版はfalse補完でv2へ移行する。
- 名付け前は役割の言葉だけを話す。SER10定型反応のspeakerへは選ばず、バニラ名札でも即時命名できない。

## 残リスク
- 2点巡回のため受付を外れている時間がある。実機で受付不在が不便なら滞在配分を調整する。
- 正典行は2行だけなので長期プレイでは繰り返しが目立つ。命名後の個性発現まで意図的な平坦さとする。
- `mob.resident.breathe` は未実装で、村の音系全体の横断課題として残る。

## 次の行動
- 完了済み。SER12捨て場の番人または将来の命名機構を実装するときだけ参照する。

## 要点

- docs/25 §4の「名を持たない住人たち」は種類としての呼称と読み、垂直スライスでは最小人数の1人を実装した。
- 初回行は名なしであること自体を示す導入なので、滞在个体ではなくプレイヤーごとの面識として保存する。
- 「この棚は、わたしが並べています。」を図鑑部屋の書架と結びつけるため、巡回先を聞き役の場と図鑑部屋へ限定した。
- 命名変換・命名後の個性発現はdocs/40-Q14どおり垂直スライス外である。現段階でバニラ名札による即時命名を開放しない。
- SER10は村の住人全般の定型だが、SER09には「名付け前は役割の言葉だけ」の強い制約があるため反応speakerから外した。

## 詳細

設計判断・受入条件はIssue #368、レビューと回帰証跡はPR #369を参照する。実装メモはdocs/75 §3.42、再発防止は `work/scrum/review_checklist.md` D145を参照する。
