---
{
  "id": "HG-0106",
  "title": "永続データ寿命と圧縮",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "heap統計・discardHistory ring・placement世代圧縮・canonical graceful degradation・terminal truth compressionを完了した",
  "priority": 55,
  "issues": [225, 226, 227, 228, 229, 230],
  "prs": [231, 232, 234, 236, 238, 241],
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0105"
    },
    {
      "rel": "next",
      "target": "HG-0107"
    }
  ]
}
---

# 永続データ寿命と圧縮

## 現在有効な前提
- heap統計・discardHistory ring・placement世代圧縮・canonical graceful degradation・terminal truth compressionまで完了している。

## 残リスク
- terminal truth compressionは意図的に詳細を畳むため、監査用途の生ログを永久保存する仕組みではない。

## 次の行動
- 完了済み。永続データ寿命へ触れるときは graceful degradation と compression guard を壊さない。

## 要点

監査問題03。`discardHistory`・配達記録・placement世代・終章正本の寿命を分け、正本を落とさずに重いsnapshotと揮発履歴を圧縮する。設計Issue #225のレビューと実装分割は完了。正典変更は不要と判断した。

## 設計結果（Issue #225）

推奨案は段階実装。主要契約は次のとおり。

1. 新しいheap projection SavedDataは作らない。通常投棄分は `PlayerDiscards.discardStatistics`、degrade分は `OriginDeliveryData` 内のowner別集計を正本にし、heap表示時に合成する
2. `discardHistory` は直近ring（推奨32件）へし、`discard_event_count`・`heap_category:*`・`heap_physical:<originType>|<itemId>`・`heap_non_origin_count`・`origin_individual_count`・`small_choice:<type>` を長期統計へする
3. 配達lifecycleは `active-in-flow`（undelivered/materialized）、`item-custody`（held/returned）、`closed`（degraded/invalid）の3群。custody/closedではitem snapshotを落としたcompact recordにする
4. compact recordは返却/届け物とhidden重複取得防止のtombstone。`memoryCount = activeMemoryCount + degradedCount + custodyCount` を不変条件にする
5. placementではdiscard object世代を `maxSupersededGeneration/maxTakenGeneration` へ圧縮し、origin delivery terminal tombstoneはcompact delivery archiveへ寄せる
6. canonical degradationはactive-only容量で、古いactive memoryから個数単位で縮退する。遭遇コア・pickup locked・序章完了前のinvitationBaitは保護する
7. client syncはowner-only経路を残しつつwhitelist projectionにし、初版は `schemaVersion` のみ送る
8. 二度棄て/特大物は正典の個別記憶対象だけ個別正本化し、普通のガラクタは種類×量へ圧縮する。canonical individual memoryはhard deleteせず、snapshot dedupと監視で抑える

## 実装Issue分割

- Issue #226 HG-0106a：配達台帳lifecycle/index、compact archive、client sync whitelist——**完了（PR #232）**
- Issue #227 HG-0106b：heap統計、discardHistory ring、consumer移行——**完了（PR #234）**
- Issue #228 HG-0106c：discard object世代とplacement terminal行の圧縮——**完了（PR #236）**
- Issue #229 HG-0106d：canonical graceful degradation——**完了（PR #238）**
- Issue #230 HG-0106e：二度棄て・特大物のterminal truth compression/guard——**完了（PR #241）**


## HG-0106aの実装結果（Issue #226 / PR #232）

`OriginDeliveryData` を schema v2 へ移し、配達状態を `active-in-flow`（`undelivered/materialized`）、`item-custody`（`held_for_return/returned_to_owner`）、`closed`（`degraded/invalid`）へ整理した。full item snapshotを持つのはactive行だけで、custody/closed行は `id/owner/itemId/customName/status/deviceKey/gameTime/destination/heldBy/memoryCount` を残すcompact archiveへ落とす。`memoryCount = activeMemoryCount + degradedCount + custodyCount` はload/putで状態別に正規化し、現行の累積capacity意味は変えていない。

status/device/ownerのlazy indexと、item snapshotを含まないmetadata projectionを追加し、tick/chunk load/遭遇core確認がterminal行や重いsnapshotを全件copyしないようにした。`PlayerDiscards` のowner-only同期はwhitelist projection化し、初版は `schemaVersion` のみ送る。

検証は build/save schema lint/handoff graphがPASS、通常回帰 `vs02/vs15/vs16/vs17/vs18/vs21/vs25/vs28/vs29/vs36` がALL PASS、VS-36は `pass=89 fail=0`。再起動回帰は VS-35 first `pass=90 fail=0` / restart `pass=67 fail=0`、VS-37 write `pass=4 fail=0` / verify `pass=31 fail=0`。VS-37ではworld/data raw NBTでもactiveだけsnapshotを持ち、custodyがcompact保存になることを確認した。実装レビュー指摘はD80/D81としてchecklistへ追加済み。

## HG-0106bの実装結果（Issue #227 / PR #234）

`PlayerDiscards` を schema v5 へ移し、`discardHistory` を直近32件の詳細ringへ限定した。生涯の事実は `discard_event_count`（投入イベント数）と `total_count`（物品個数）を分け、heap用に `heap_non_origin_count`・`origin_individual_count`・`heap_category:<5種>`・`heap_physical:<originType>|<itemId>`・`small_choice:<type>` へ蓄積する。新規投棄では履歴ringと統計を同じimmutable attachment更新で進め、統計加算は飽和加算にした。

v1/v2/v4 migrationは旧履歴全量を読み、base統計補完→heap統計構築→ring化の順で行う。base統計は既存値と導出値の大きい方で補完し、schema<5に存在しえないheap keyと `discard_event_count` は全量履歴からの導出値で置き換える。seat recordはheap/個別由来集計から外し、partial fallbackはoverflow分だけheap集約へ、legacy empty outcomeは全countを個別扱いする。

`DiscardHeapService`・序章小選択・ノミ初回語り・村の書物を履歴scanから統計/helper経由へ移した。村の書物は生涯件数と新しい順8件を表示する。`DiscardClassification` を個別層側へ置き、heap分類とphysical/small choice型を共通化した。`heapStatisticsProjection` は統計map入力へ分け、HG-0106dでdegrade集計を合成できる形にした。

`work/schema/discard_statistics_keys.json` と `scripts/check_discard_statistics.py` をCIへ追加し、fixed key/prefix・Java定数・heap enumの一致、イベント連番keyや許可外形を検査する。検証は build/save schema/handoff graph/discard statistics lintがPASS、通常回帰 `vs11/vs15/vs16/vs17/vs18/vs20/vs21/vs28/vs29/vs36` がALL PASS、VS-36は `pass=117 fail=0`。再起動回帰は VS-35 first `pass=90 fail=0` / restart `pass=67 fail=0`、VS-37 write `pass=4 fail=0` / verify `pass=31 fail=0`。実装レビュー指摘はD82/D83としてchecklistへ追加済み。

## HG-0106cの実装結果（Issue #228 / PR #236）

`ContentPlacementData` を schema v6 へ移し、実物漂着の世代をbaseごとの `maxTakenGeneration/maxSupersededGeneration` へ圧縮した。`discard_object:<owner>:<originType>:<namespace>:<path>:<generation>` を厳密parserで読み、現在の未拾得generationだけを実体化位置つきの正確な行で残す。schema v5以前のlegacy行はmigrationでceilingへ畳み、int/long範囲外のgenerationは警告つきで除去、非数値suffixは証拠行をsupersededとして残す。active行と矛盾するceilingはactive未満へclampし、activeが分かるbaseでは前世代をstaleへ正規化する。

`isTaken`・`latestTakenGeneration`・`isSuperseded` はceilingを読み、行削除後もhiddenな旧世代から二重取得できない。実物漂着syncは現在countと矛盾するceilingを警告つきで修復する。`clearPlacementPrefix` は正確な行だけを消してceilingを残し、`clearPlacementPrefixForVerification` だけが検証用にceilingも消す。origin deliveryはcompact archiveへterminalを確定できた場合だけplacement行を消し、archive欠損時は旧行をfallbackとして残す。起動後1回の照合で旧terminal行をarchiveへ寄せる。

検証は build/save schema/handoff graph/placement index/discard statistics lintがPASS、通常回帰 `vs16/vs17/vs18/vs21/vs28/vs29/vs36` がALL PASS、VS-36は `pass=122 fail=0`。再起動回帰は VS-35 first `pass=90 fail=0` / restart `pass=67 fail=0`、VS-37 write `pass=4 fail=0` / verify `pass=33 fail=0`。VS-17ではhiddenな拾得済み世代の実体から二重取得できないこと、VS-18ではterminal placement行削除後のno-respawn、VS-37ではlegacy fixtureからのmigrationとterminal行照合を確認した。実装レビュー指摘はD84/D85としてchecklistへ追加済み。

## HG-0106dの実装結果（Issue #229 / PR #238）

`OriginDeliveryData` を schema v3 へ移し、装置容量を active-in-flow の個数だけへ変更した。custody/closedでは容量を解放し、新規投入を優先して、容量不足分は同じ装置の古い active memory から `gameTime/sequence/id` のdeterministic順で個数単位degradeする。`memoryCount = activeMemoryCount + degradedCount + custodyCount` を保ち、snapshot countとmaterialized stack countを同量だけ減らし、0件になったrecordだけ closed/degraded へ進める。degrade分は `OriginDeliveryData` 内の owner×item 集計へ入り、v1/v2のclosed行やinvalid化した既知物品量もmigration/repairで失わない。

heap表示は通常投棄統計とdegrade集計を合成し、degrade分は非由来の種類×量として数える。集約山の補正は既存の種類別数を読み、不足分だけを空きへ足す。同種ブロックはプレイヤー設置物と区別できないため置き換えない。不在札は active individual memory が残る間だけ出し、全てcustody/degradeへ進んだら畳む。進行保護は `DeliveryProtectionProbe` 登録へ分離し、没腐塊のactive core/pickup locked、月狼戦闘領域、序章完了前のinvitationBaitを候補から外す。

hidden chunkに残った旧実体は拾得時に実体stackでなく配達台帳の active memory を正本として補正し、join/reconcile時にも active量へ合わせる。degraded/invalidだけでなく item-custody 確定後のhidden実体も再表示せず除去する。terminal化したdelivery placement行は再起動照合を待たず状態遷移時に削除する。

検証は build/save schema/handoff graphがPASS、通常回帰 `vs02/vs15/vs16/vs17/vs18/vs21/vs25/vs28/vs29/vs36` がALL PASS、VS-17は `pass=21 fail=0`、VS-18は `pass=32 fail=0`、VS-36は `pass=132 fail=0`。再起動回帰は VS-35 first `pass=90 fail=0` / restart `pass=67 fail=0`、VS-37 write `pass=4 fail=0` / verify `pass=34 fail=0`。レビュー指摘はD86/D87としてchecklistへ追加済み。装置置き直し時の同一性は現行どおり位置+種類を維持したが、正典確認は Issue #239 へ分離した。

## HG-0106eの実装結果（Issue #230 / PR #241）

`TwiceDiscardedData` を schema v2 へ移し、普通のガラクタと終章再会のcanonical individual memoryを分けた。普通のガラクタはfull snapshotを持たず、owner×itemの種類×量集計へ圧縮する。普通の容器を畳むときは中身の種類×量も再帰的に残し、外側stack個数を乗算する。

分類は `IndividualMemoryClassifier` へ集約し、custom name、written/writable book、エンチャント、OriginData/拾得物component、mod固有未加工拾得物、shulker/portable containerを含む梱包物、ゴミ箱類、個別性のある中身を持つ容器を個別正本へ残す。容器は深さ4・64件まで再帰し、読み切れなかった中身だけ安全側の個別正本へ倒す。特大物はsourceKindで強制的に個別正本へ入る。

canonical recordはglobal FIFOを持たず、他ownerの大量投入で落ちない。同一itemTagは構造境界を入れたcanonical hashでdedupし、snapshot側だけreference countとserialized bytesを持つ。record行はhash参照だけを保存し、 accessor はmutable NBT正本を直接露出しない。v1データは残存行を分類migrationし、ordinaryは集計、canonical/oversizedはdedup個別正本へ移す。未来schema版は現在版へ黙って押し戻さず警告して版を保持する。

大きなsnapshotとrecord数異常は拒否・silent truncationせず、`-Dunderstory.twiceDiscardedSnapshotWarnBytes` / `-Dunderstory.twiceDiscardedRecordWarnCount` のoperator閾値で警告ログへ出す。record別保存やlazy loadは現段階では入れず、閾値超過が観測された場合の将来拡張とする。

検証は build/save schema/handoff graphがPASS、通常回帰 `vs02/vs23/vs28/vs30/vs35/vs36` がALL PASS、最終はVS-36 `pass=138 fail=0`。再起動回帰は VS-35 first `pass=90 fail=0` / restart `pass=67 fail=0`、VS-37 write `pass=4 fail=0` / verify `pass=36 fail=0`。VS-23/30ではordinary圧縮・dedup・他owner大量投入・警告を確認し、VS-36では分類fixture・v1 migration・snapshot byte/reference countを確認し、VS-37ではworld/data raw NBTのdedup snapshot保存を確認した。レビュー指摘はD88〜D92としてchecklistへ追加済み。

## レビュー結果

- 設計レビューR1：heap投影冪等性、terminal compact archive、active memory解放、個数単位degrade、client全量syncを指摘
- 設計レビューR2：共有heap projectionをやめて正本一元化、遭遇コア/invitationBait保護、custody状態分離、二度棄て無選別snapshotを指摘
- 設計レビューR3：event count、consumer移行表、owner-only whitelist sync、invitationBait保護解除、hard cap方針、整数飽和を確定
- チケットレビューR1/R2：個数不変条件、network projection初版、migration式、protection probe、hidden stack正本、個別記憶classifier、回帰suiteを各Issueへ反映
- checklistへ C37/D77/D78/D79、HG-0106eレビューではD88〜D92を追加済み
