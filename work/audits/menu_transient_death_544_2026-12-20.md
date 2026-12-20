# Issue #544 死亡時の作業台menu入力品喪失すり抜け修正の監査メモ

## 目的と判断

作業台系menuを開いたまま死亡したとき、menu所有のtransient入力containerに置いた品はInventoryへ入らず、menuの後続closeが死者扱いで品を地面へ落とすため、喪失計算（未登録25%喪失・登録品保持）をすり抜けていた。正典どおり、カーソル/2x2と同じ規則で入力品を死亡計算へ乗せるよう `DeathRespawnService.takeTransientCarriedItems` を拡張した。公開API・save schema・measurement contractは変えない。

## 実装レビュー1回目（クリティカル指摘あり・修正済み）

初版は `ResultSlot`/`MerchantResultSlot`/`ResultContainer` のinstanceofで結果slotを除外していたが、vanilla source走査で2つの穴を発見した：

- **LoomMenuの出力containerは通常の`SimpleContainer(1)`** であり、ResultContainer判定が効かない。出力slotまで取り出すと、入力未消費の生成物を保持品へ二重計上する複製抜け道になる。
- **ItemCombinerMenuの結果slotは匿名`Slot`** であり、`ResultSlot` instanceof判定が効かない（ResultContainer判定で偶然防げていただけ）。

両方を一度に塞ぐため、「**自分の中身を置けないslot=出力専用**」（`slot.mayPlace(stack)` が自身の中身にfalseを返すslotは触らない）の規則へ再設計した。vanilla全対象menu（Crafting/ItemCombiner/Stonecutter/Grindstone/Loom/Cartography/Enchantment/Merchant/Beacon）の結果slotは全て `mayPlace` がfalseを返すことをsource確認済みで、入力slotは配置制約を通った品が入るため自分の中身を受け付ける。失敗方向も安全側——判定をすり抜けた入力品は従来どおり地面へ落ちるだけで、複製は起きない。

また列挙漏れとして **BeaconMenu**（payment入力slotがtransient）をdrain対象へ追加した。

## 実装レビュー2回目

fixtureが不成立であることに気づいた：検証は `slot.set()` でmayPlaceを迂回して品を置くが、drain側はmayPlace規則で判定するため、`SalvageForgeMenu` の入力slotはrecipe材料以外を置くと出力slotと誤認してskipする。実ゲームでは配置制約を通った品しか入らないため実装は正しいが、検証は鍛錬台が受け付ける正当な材料（template/addition=`molder_plank`、base=`worn_farm_tool`）を使うよう修正した。

negative確認：`DeathRespawnService` をmain版へ戻すと新fixture 3件がfail（pass=16 fail=3）、修正版ではpass=19 fail=0。fixtureが本当にbugを再現していることを確認した。

## 実装レビュー3回目

- InventoryMenuはCraftingMenuのサブクラスではないため、2x2クラフト欄の既存処理との二重処理はない（vanilla source確認済み）。
- MerchantMenuの入力/結果は同一MerchantContainerを共有するが、結果slotはmayPlace=falseで除外される。
- チェスト・ゴミ箱・エンダーチェスト等のblock entity backedなcontainerはwhitelist対象外で、死亡時に触らない（対象外確認済み）。
- `slot.set(EMPTY)` によるmenu再計算/同期packetは死者のrespawnで破棄されるため害にならない（チケットレビュー3回目の結論どおり）。

クリティカル指摘なし。

## review checklist通過

新規の指摘型としてD270（死亡drain対象menuの追加漏れ・mayPlace規則）を `work/scrum/review_checklist.md` へ追加した。D134どおりDevin Reviewのskip緑は証拠にせず、compile・negative/positive fixture・全件回帰を証拠にする。

## 検証

- `scripts/gradle-run.sh compileJava` PASS
- targeted回帰: VS-04 `pass=19 fail=0`（新fixture3件含む）、VS-28 `pass=69 fail=0`、VS-31 `pass=48 fail=0`
- negative確認: main版serviceでは pass=16 fail=3
- JUnit 48件PASS
- 全件通常回帰: 50件ALL PASS aggregate pass=2351 fail=0（`/tmp/vs_all_544.log`）
- 全件再起動回帰: 11件ALL PASS first pass=378 fail=0・restart/verify pass=340 fail=0（`/tmp/vs_restart_544.log`）
- fast gate PASS（`/tmp/gate544_fast2.log`）
- standard gate PASS（`/tmp/gate544_std.log`）

## 全件回帰の判断

死亡喪失は品の消失・複製へ直結するruntime game logicのため、全件通常回帰と全件再起動回帰を実施する。

## 残リスク

- 将来vanilla/他MODのtransient入力menuが増えた場合、whitelistへの追加が必要（D270で工程化済み）。modpack連携は現状スコープ外。

## PR

- PR #545
