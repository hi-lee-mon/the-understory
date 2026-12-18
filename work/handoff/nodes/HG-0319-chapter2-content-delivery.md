---
{
  "id": "HG-0319",
  "title": "第2章配置と章アフィニティ配達",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-18",
  "summary": "C2-03のEND/lore/素材/宝箱配置と章アフィニティ配達を実装。VS-54/全件回帰まで完了し、開封・霧・mobはC2-04へ進める",
  "priority": 2,
  "issues": [385],
  "prs": [386],
  "refs": [
    "mod/src/main/java/com/understory/discard/ChapterAffinityService.java",
    "mod/src/main/java/com/understory/discard/OriginDeliveryService.java",
    "mod/src/main/java/com/understory/salvage/ContentPlacementService.java",
    "mod/src/main/java/com/understory/verify/Vs54Chapter2ContentDeliveryVerification.java",
    "mod/src/main/resources/data/understory/understory_content/chapter_affinity_rules.json",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    },
    {
      "rel": "implements",
      "target": "HG-0315"
    },
    {
      "rel": "references",
      "target": "HG-0318"
    },
    {
      "rel": "references",
      "target": "HG-0314"
    }
  ]
}
---

# 第2章配置と章アフィニティ配達

## 現在有効な前提
- END/lore/素材は`personal_instance`で全員分あり、灯台守の私物2点だけ`world_unique`の宝物。
- 章アフィニティ配達は物理1件の`shared_origin`で、最初は倉庫後部、以後はowner決定論のweight巡回。
- 倉庫48件のoverflowは貨物山や郵便受けへ逃がさず集約漂着へ落とす。貨物山はownerごとactive最大1件。
- gate判定は共有`ChapterProgressData`だけを見る。locked中はsuppression region内のcontentを出さない。

## 残リスク
- R-58の実client pop-in/tick負荷は残る。配置実体が増えた実見た目は未確認。
- R-60の章アフィニティ展示集積はwatching。容量規則を緩めず、実clientで負荷と可読性を見る。
- 未来のmob dropはforecast sourceへ未接続。C2-04でN-MOB-003供給と一緒に設計する。

## 次の行動
- 完了済み。C2-04で開封・霧cell・読まれなかった文字を実装し、静止手紙のsourceをforecastへ接続する。

## 要点

- END01〜04、F01〜F09、F10a/b、素材24点、宝物2点、宝箱7個、GRF/F13/LET01を配置した。
- 紙系素材は正典flavorつき`ORIGIN`を持ち、拾得後の再投棄でもgarbage化せず第2章アフィニティへ戻る。
- `chapter_affinity_rules.json`は本/紙/手紙/記録/地図/名札を`chapter02_unread_harbor`へ送る。
- 倉庫chunkを強制生成せず、recordを保ったままchunk読込後にmaterializeする。
- 配置欠損でslotへ置けない場合だけ`stagnation` fallbackへ付け替える。未読状態や未クリアgateは欠損ではない。
- 宝箱は物理chest共有・中身はplayer UUID決定論の個別層で、結末の欠片を出さない。
- forecastの素材sourceは個人の拾得・宝箱開封で消費される。素材指標には宝物級でなく没素材/書き物素材系を使う。

## 検証

- VS-54 `pass=49 fail=0`。VS-37 write `pass=4 fail=0` / verify `pass=50 fail=0`。
- 全件通常回帰44件ALL PASS、全件再起動回帰5件ALL PASS、fast/standard gate PASS。
- 実装レビューでgate迂回・fallback未配線・overflow吸収・由来喪失・forecast消費欠落・永続化空振りなどを修正した。

## 詳細

VS-54のrestart登録は状態復元型であり、永続化の正本確認はVS-37側で行う。undelivered/materialized/picked、`acquiredBy`、loot開封状態、delivery recordが再起動をまたぐことを確認済み。C2-04では`delivered_letter`の供給開始に合わせて章アフィニティrulesへ加えること。返信・住人便はこのrulesへ混ぜない。
