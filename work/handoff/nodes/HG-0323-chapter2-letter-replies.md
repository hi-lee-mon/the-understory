---
{
  "id": "HG-0323",
  "title": "第2章返信・誤配・遅れた返信",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "C2-07の返信台帳、救出前投函の遅延返信、1日/FIFO、誤配、保存寿命/privacy、VS-58を実装。次はC2-08報酬/羅針盤強化/素材経済",
  "priority": 2,
  "issues": [395],
  "prs": [396],
  "refs": [
    "mod/src/main/java/com/understory/letter/LetterReplyData.java",
    "mod/src/main/java/com/understory/letter/LetterReplyService.java",
    "mod/src/main/java/com/understory/trashbin/L1TrashBinBlockEntity.java",
    "mod/src/main/java/com/understory/trashbin/L1TrashBinMenu.java",
    "mod/src/main/java/com/understory/verify/Vs58LetterReplyVerification.java",
    "scripts/run-vs58-letter-reply-measurement.sh",
    "work/schema/save_schema_inventory.json",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {"rel": "part_of", "target": "HG-0209"},
    {"rel": "references", "target": "HG-0322"},
    {"rel": "implements", "target": "HG-0315"}
  ]
}
---

# 第2章返信・誤配・遅れた返信

## 現在有効な前提
- 返信台帳は`LetterReplyData` schema v1のshared SavedDataで、本文全文ではなくowner UUID・投稿epoch・item id・題名/署名・28字以内引用・fingerprint・statusを保持する。
- 返信対象は本文のあるwritable/written book。空白本は返さず、stackされた本は1冊ずつ独立したrecordになる。
- 返信解放は`letter_office_open`完了。救出前投函は開放後の開封で累計10通まで個別返信として届き、溢れ分は翌日以降のFIFOへ回る。
- 通常配達はUTC epoch dayの1日/FIFO。active 64件/ownerを超えた新規投函はexpiredで、schedule dayを消費しない。
- 誤配はrecordごと5%で決定論的に保存し、TX-VIL-LET02から選ぶ。二度棄ては`misdelivered_letter`として`TwiceDiscardedData`へ記録する。

## 残リスク
- R-57は返信台帳についてclosed。将来の住人便TX-VIL-LET03が同じ保存境界を外れた場合はR-57をidentifiedへ戻す。
- R-58の実client pop-in/tick負荷、R-60の展示集積/可読性、実client最終演出/性能はC2-09まで残る。
- 住人便TX-VIL-LET03、村宛TX-VIL-LET04の48時間配達、座の棚への実体配達、K14最終章停止は対象外。

## 次の行動
- 完了済み。次はC2-08で届いた手紙報酬・羅針盤強化・素材経済を熟考し、実装Issueを起票する。

## 要点

- `L1TrashBinBlockEntity`のpostは9×1から9×2へ拡張し、menu indexはcontainer size由来にした。旧9件worldのitemは先頭9件へ残る。
- 招待状pending配送は返信より先へ維持し、進行criticalな届きものを返信でcrowding outしない。
- 開封時はowner本人のrecordだけを届け、返信のない開封で空owner summaryをSavedDataへ作らない。
- 引用は最初の非空ページからUnicode code point基準で28字以内。長い引用は`……`で切る。
- M-02-15/16は個人momentで、引用・本文・owner UUIDをmeasurement JSONLへ書かない。

## 検証

- VS-58通常 `pass=40 fail=0`、restart first `pass=2 fail=0` / restart `pass=6 fail=0`。
- VS-58 measurement `pass=43 fail=0`、privacy PASS files=2、contract rows=19 files=2。
- 全件通常回帰48件ALL PASS、全件再起動回帰9件ALL PASS、fast/standard gate PASS。
- 実装レビューでD216〜D220を追加した。

## 詳細

C2-07の正本はIssue #395とPR #396。active/terminal分離、terminal累計、UTC epoch day、救出前batch累計救済、満杯時queued、誤配のrestart固定、旧9件migration、expired非消費はVS-58が直接検証する。R-57のclosed判定は返信台帳に限定し、住人便で別台帳や全文保存が必要になった場合は同じ行を復活させる。
