---
{
  "id": "HG-0322",
  "title": "第2章結末・灯台守救出・村の手紙屋",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "C2-06の結末綴じ、選択別世界差分、灯台守救出/移転、手紙屋開放、SER/NOMI/村報、VS-57を実装。次はC2-07返信/誤配/保存寿命",
  "priority": 2,
  "issues": [393],
  "prs": [394],
  "refs": [
    "mod/src/main/java/com/understory/chapter/UnreadShipChapterAdapter.java",
    "mod/src/main/java/com/understory/village/LighthouseKeeperService.java",
    "mod/src/main/java/com/understory/chapter/effect/EndingEffectWorld.java",
    "mod/src/main/java/com/understory/chapter/effect/handlers/LetterOfficeOpenEffectHandler.java",
    "mod/src/main/java/com/understory/verify/Vs57Chapter2EndingVerification.java",
    "mod/src/main/resources/data/understory/understory_content/chapters/chapter02_unread_harbor.json",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {"rel": "part_of", "target": "HG-0209"},
    {"rel": "references", "target": "HG-0321"},
    {"rel": "implements", "target": "HG-0315"}
  ]
}
---

# 第2章結末・灯台守救出・村の手紙屋

## 現在有効な前提
- chapter02は`playable`。結末綴じは共有の先着recordで一意、binder/witnessは個別層へ分かれ、選択は「手紙を読み・届ける」と「海に還す」。
- 「読み・届ける」は船・貨物室・灯台へ灯りと痕を残し、「海に還す」はtemplate由来の白い帆/手紙層だけを畳む。template外やplayer後置きblockは触らない。
- 港の共有霧はどちらの選択でも全clearし、ambientな読まれなかった文字mobは畳む。collectible lore/material/personal layerの手紙は消さない。
- 灯台守はboss完了後に船尾へ1人だけ出て、結末effectで村の手紙屋へ移る。role identityを正本にし、船尾と村を跨ぐbounded areaで畳み込む。
- 手紙屋は開店前構造として村へあり、開放effectで入口の仮留めを外し、灯りと返信を受け取る気配を足す。郵便商店UIではない。
- SER01/NOMI01は灯台守への接近で船尾・村のどちらでも進む。SER02は開放後初回の共有セレモニーで、救出会話未完の観測者にはSER01/NOMI01を先に出す。

## 残リスク
- R-57の返信保存寿命、R-58の実client pop-in/tick負荷、R-60の展示集積/可読性は残る。返信・誤配・保存寿命はC2-07未実装。
- 結末後の実client画面、音、粒子密度、マルチ人数時の視認性はC2-09のpolish対象。server権威の順序・冪等性は検証済み。
- `letter_office_open`の開放差分は固定template基準の相対座標へ依存する。templateを変える場合はeffectとVS-57を同時更新する。

## 次の行動
- 完了済み。C2-07で返信・誤配・期限/保存寿命と手紙屋の実用導線を実装する。

## 要点

- `LighthouseKeeperService`は動的NPCをrole identityで一意化し、船尾spawn→村移転のhidden chunk畳み込みを担う。重いhidden scanは初回即時性を残しつつ20tick間隔へ制限する。
- `EndingEffectWorld.spawnDisplayItem`はplacementId由来のdeterministic UUIDをdisplayへ持たせる。crash後restartでhidden sectionの既存bodyを読み切る前にreconcileしても複製しない。
- measurementのM-02-12/13は発生瞬間の全員配信ではなく、生存・非spectator・近接観測した個人へ一度だけ発火する。M-02-11/14は個別層の選択/epilogue観測を使う。
- 村報は`TX-VIL-NP02`をframe/定型の正本にしつつ、号数はledgerの発行順で動的採番する。chapter01の固定第1号挙動は変えない。
- 手紙屋は開放前に入口を仮留めする。VS-35は未開放worldで開放後routeを要求せず、VS-57が実際に開放したworldで灯台守routeを検証する。

## 検証

- VS-57通常 `pass=86 fail=0`、restart first `pass=1 fail=0` / restart `pass=4 fail=0`。
- VS-57 measurement `pass=92 fail=0`、privacy PASS files=3、contract rows=63 files=3。
- 全件通常回帰47件ALL PASS、全件再起動回帰8件ALL PASS、fast/standard gate PASS。
- 実装レビューでD201〜D215を追加した。

## 詳細

C2-06の正本はIssue #393とPR #394。開放セレモニーは共有の一度きりだが、救出会話は個別の逐次会話なので、chapter adapterがpost-clear対話pendingを報告し、`ChapterEndingService`はpendingのある評価では次章予告を送らない。SER02は話者である灯台守本人が近くにいる時だけ発火し、開放前は日常巡回へ出さない。VS-57のrestart検証はentity sectionの非同期読込 flakeを避けるため、検証中だけlifecycle areaをforce-loadして解除する。
