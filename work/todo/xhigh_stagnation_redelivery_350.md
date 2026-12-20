# x-high TODO — Issue #350 淀みの窪地へ戻るアフィニティ循環の設計完成

> このファイル1つを起点に、ローカルのx-highセッションがIssue #350の設計を再開できるようにする。対象は**設計完成・実装Issue起票まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #350の配達失敗・淀み戻り・章アフィニティ一般規則の実装、save/schema変更、配達意味変更へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**

例外：既存実装の明確なbug修正、検証flake修正、表示/検証の誤り修正は、設計意味を変えない範囲で別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #350へ設計完了コメントがある
- 設計正本docsが、構造的不成立の判定・通常配達との区別・窪地7品の扱い・配達タイミング・layer/owner・save/schema・multiplayer・検証方法・実装分割を持つ
- docs/23 §6「失敗に分類しない種別」との整合が取れている
- 最初の実装Issueが起票され、チケットレビュー済みである
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #350は配達法則・正典解釈・章アフィニティ・未配達キュー・save schema・multiplayerの個別/共有層を跨ぐ。現行mainにはC2-03の章アフィニティ配達とS1の簡易 `destinationFor` が併存しており、ここへ「窪地へ戻す」判定を足すと、第2章配達・不可分類品の通常配達・招待状呼び水特例の意味を壊しやすい。2026-12-19確定のx-high設計ゲート対象である。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0319
   python3 scripts/handoff_graph.py brief HG-0324
   python3 scripts/handoff_graph.py brief HG-0108
   ```
4. GitHub Issues
   ```bash
   gh issue view 350 --comments
   gh issue view 316 --comments
   gh issue view 385 --comments
   gh issue view 451 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 正典
   - `docs/23_discard_grammar.md` §6・§9
   - `docs/38_numeric_tables/04_mobs_economy.md` §3.3・§6 U4-2
   - `docs/32_system_specs.md` §6（multiplayer/個別層）
   - `docs/34_chapter_plots/00_prologue.md` 淀みの窪地関連行
   - `docs/52_lore_fragments.md` TX-00-FLV01
   - `docs/75_vertical_slice_implementation_design.md` S2-01/S2-04関連行
   - `docs/79_chapter02_slice_implementation_plan.md` C2-03関連行
   - `docs/30_adr/0007_save_state_sync.md`
   - `docs/30_adr/0008_multiplayer.md`
6. 現行実装
   - `mod/src/main/java/com/understory/trashbin/L1TrashBinService.java` `discardCore` / `chapterAffinity`
   - `mod/src/main/java/com/understory/discard/OriginDeliveryService.java`
   - `mod/src/main/java/com/understory/discard/OriginDeliveryData.java`
   - `mod/src/main/java/com/understory/discard/ChapterAffinityService.java`
   - `mod/src/main/resources/data/understory/understory_content/chapter_affinity_rules.json`
   - `mod/src/main/java/com/understory/foreign/ForeignLeftoverStore.java`
   - `mod/src/main/java/com/understory/salvage/ContentPlacementIds.java`
   - `mod/src/main/java/com/understory/salvage/ContentPlacementService.java`
   - `mod/src/main/java/com/understory/salvage/ContentPlacementData.java`
   - `mod/src/main/java/com/understory/item/UnderstoryItems.java` TX-00-FLV01登録行
   - `work/schema/save_schema_inventory.json` OriginDeliveryData行
   - `mod/src/main/java/com/understory/salvage/SalvageObjectEntity.java`
   - `mod/src/main/java/com/understory/salvage/SalvagePickupService.java`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_unaddressed_parcel.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_named_hoe.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_letter_bundle.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_single_shoe.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_small_keepsake_box.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_worn_farm_tool.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/drift_beach/hollow_stagnant_dregs.json`
   - `mod/src/main/java/com/understory/verify/Vs18OriginDeliveryVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs20PrologueVerification.java` 窪地関連行
   - `mod/src/main/java/com/understory/verify/Vs21SmallEncounterVerification.java` 呼び水/淀み関連行
   - `mod/src/main/java/com/understory/verify/Vs23MoonForestVerification.java` 配達関連行
   - `mod/src/main/java/com/understory/verify/Vs29ForeignChunkVerification.java` leftover関連行
   - `mod/src/main/java/com/understory/verify/Vs37RestartPersistenceVerification.java` delivery/placement保存関連行
   - `mod/src/main/java/com/understory/verify/Vs54Chapter2ContentDeliveryVerification.java` 章アフィニティ配達関連行

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-stagnation-redelivery-350-design`
- mainの最新から作る。実装ブランチは作らない。
- このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、設計完了時の状態と証拠だけを更新し、設計本文はTODOへ長文複写しない。

## 2. 目的

Issue #350の設計を、実装へ移せる精度まで完成させる。対象は次の5つ。

1. 「構造的不成立」で淀みへ行く物の判定を、正典の通常配達種別と矛盾なく定義する
2. 窪地の届かなかった物7品を個別例外にせず、一般規則へどう接続するか決める
3. 再投棄された物が即時再配置・時間差配達・記録のみのどれで淀みへ戻るか決める
4. 旧 `destinationFor` とC2-03の `chapter_affinity_rules` の二層構造をどう統合/移行するか決める
5. 実装Issue分割と最初の実装Issueを作り、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 窪地7品は「構造的不成立」の代表例だが、ID列挙だけの特別扱いは一般法則にならない。かといって全ての未分類品を淀みへ送ると、正典が失敗に含めないと明示する不可分類・没素材・ゴミ箱・特大物と衝突する
- 現行 `destinationFor` は月アフィニティ以外を `path_corner` へ送る旧簡易分岐で、C2-03の `chapter_affinity_rules` はpaper系だけを第2章へ送る。正典の全章アフィニティ表を網羅する構造にはまだなっていない
- 2〜3%のランダム着弾失敗はdocs/38/04 N-ECO-502で「採用済み」だが、同じ行に「不要なら0%」とも書かれ、docs/23 §6では「演出として許容」とだけ読める。x-highはこの正典表現の差を矛盾として扱い、0%へ落とすなら正典変更または明示的な解釈記録なしに決めない
- 即時再配置より、未配達キューに乗せて時間差で滲むように戻る方が世界観に合う可能性があるが、chunk load・multiplayer・検証コストが増える
- 「拾われた窪地7品が同じ静的配置へ戻る」のではなく、配達record由来の新しいshared/individual展示として窪地へ戻る方が、拾得済み配置のworld_unique端末性と矛盾しにくい可能性がある

## 3. 現時点で確定している前提（設計の壊さない骨格）

- 「届かない」は着弾段階の失敗と到達段階の失敗に分かれる。Issue #350が扱うのは主に前者と、拾われた届かなかった物の循環である
- 構造的不成立は淀み100%。呼び水由来物も100%淀み
- ごく僅かなランダム着弾失敗2〜3%はdocs/38/04 N-ECO-502で採用済みとされる一方、「不要なら0%」の条件文とdocs/23 §6の「演出として許容」の表現が残る。実装必須かどうかをx-highで正典解釈として確定する
- 不可分類・没素材・ゴミ箱・特大物は失敗に含めない。これらは浜/座への通常配達が規定される
- 滞留（章内で受け取れない）と淀み（環礁へ届かない）は別機構。滞留→座の二度棄て規則と混ぜない
- 窪地7品はIssue #316でworld_uniqueの拾得物として実装済み。説明文は正典どおり
- 現行 `L1TrashBinService.chapterAffinity` はoversizedを`draft_seat`、bin/molder/unclassifiableを`drift_beach`、paper系rulesをchapter02、植物/農具をchapter01、武器道具をchapter04、食べ物/装飾をchapter03、残るorigin objectを`drift_beach`へ分類する
- 現行 `OriginDeliveryService.destinationFor` は`invitationBait=true`のrecordだけ`stagnation`、月アフィニティを`orchard`、それ以外を`path_corner`へ返す。`invitationBait` はitem種別でなく投入トリガーのflagなので、x-highは誰がtrueを渡すかを`L1TrashBinService`と検証から確認する。`ChapterAffinityService` ruleがある場合だけ章アフィニティslot encoded destinationへ置き換わる。Issue #350本文の「浜/自分の捨て場へ流れる」は古い表現または記録分類の話であり、x-highは7品ごとの現在の実着弾先を実コードから再棚卸しする
- 窪地7品のうち使い古した農具は `WORN_FARM_TOOL` として浜の即興武器/鍛錬素材と同じitem idを共有する。item id列挙だけで淀み判定をすると普通の `worn_farm_tool` まで構造的不成立へ誤分類しうるため、instance由来・placement provenance・専用componentのどれで識別するかが設計の急所である
- C2-03の章アフィニティ配達は物理1件の`shared_origin`で、ownerごとのslot選択・容量・fallbackを持つ
- 配達物は`OriginDeliveryData`のrecordとして保存され、`SalvageObjectEntity`として実体化する。拾われた後はplacement rowとrecord状態のterminal性がある
- 現行の窪地7品は静的placementであり、拾われたら同じplacementをそのまま復活させる設計にはできない可能性が高い

## 4. x-highで必ず詰める未決論点

1. 「構造的不成立」をどう判定するか。アフィニティrules不一致、章未生成、対応環礁なし、originType/itemId/tag、正典分類表のどれを正本にするか
2. 正典の全章アフィニティ表をどこまで現行sliceへ実装するか。第3〜5章が未生成なら、それらへ届くはずの物は構造的不成立か、未来配達として保持か、現時点では浜行きか
3. 不可分類・没素材・ゴミ箱・特大物と「構造的不成立」を機械的に区別する分類器をどう作るか
4. `L1TrashBinService.chapterAffinity` の記録分類と `OriginDeliveryService.destinationFor` の実配達分類がズレている現状をどう統合するか
5. C2-03のrules JSONを全章アフィニティの正本へ拡張するか、別のaffinity tableを作るか
6. 旧`orchard/path_corner`分岐を残すか。第1章配達はrules JSONへ移すか
7. 窪地7品を構造的不成立として識別する方法。itemId列挙、placement由来のmark、OriginDataのflavor/originType、専用componentのどれか。特に `worn_farm_tool` は共有item idなのでitemIdだけでは不十分
8. 窪地7品を拾って再投棄したとき、同じ説明文と由来を保つか。新しい「あなたが捨てた物」として由来を上書きしないか
9. 7品以外の名付き道具・手紙・片方の靴なども一般規則で淀みへ来うるか。来るなら正典の7品とどう共存するか
10. 再投棄後の戻り方。即時再配置、未配達キュー経由、一定tick後、chunk load時のどれにするか
11. 「滲むように戻る」演出を入れるか。入れる場合は検証可能な最小演出は何か
12. 淀みの窪地の容量。無制限に物を置くか、ownerあたり上限・総量上限・集約fallbackを設けるか
13. multiplayerで誰の窪地へ戻るか。shared_originの物理1件でよいか、個別層へ分けるか
14. 他人が窪地の物を拾えるか。他人の物を拾ったときの返還/配達遊びと矛盾しないか
15. 既存の章アフィニティ配達が`shared_origin`物理1件なのに、窪地だけ別layerにすると一貫性を失わないか
16. 拾われた後の`OriginDeliveryData` recordとplacement rowのterminal状態。再投棄時に新recordへするか、旧recordを復活させるか
17. 旧record復活はsave migrationと冪等性を壊さないか。原則として新recordの方が安全か
18. 配達先の座標選定。現行`DESTINATION_STAGNATION`の螺旋散開で十分か、窪地の地形内へ収めるlintが必要か
19. 2〜3%のランダム着弾失敗をどう解釈するか。docs/38/04の「採用済み」を優先するならseed・保存・multiplayer公平・検証をどうするか。「不要なら0%」を実装選択と読むなら誰がどの根拠で決めるか。0%へするなら正典変更または明示的な解釈記録をどこへ残すか
20. 呼び水由来物100%淀みとの関係。`invitationBait`は現在item種別でなく投入トリガーのflagなので、正典の「招待状の呼び水由来物」と実装flagの意味が一致しているかを確認する。一般規則へ統合できるか、特例のまま残すか
21. overflowやNBT過大でaggregate fallbackへ落ちた物は淀みへ行かないか。容量を超えた個別記憶の喪失と正典「必ず届く」の関係
22. chapter gate locked中に淀みへ配達してよいか。prologue/drift_beachはgate対象外か
23. chunk未load時の扱い。`defer_until_chunk_load`を淀みへも使うか
24. 既存`ForeignLeftoverStore`（異物片道で届かなかった品）との境界。現実→国の転移残置と、ゴミ箱投入の配達失敗を混ぜないか
25. 検証方法。pure unitで分類、VS-18/29/54で配達、VS-20で窪地、VS-37で再起動をどう分担するか
26. 経済/性能への影響。無限に配達物が増えた場合の entity 数・保存量・tick負荷
27. ロア/図鑑への表示。淀みへ戻った物を「失われた物語」や由来表示で特別扱いするか
28. 実装Issue分割。分類器、rules schema、配達先実装、演出、検証を1本にするか分けるか
29. Issue #350本文の現状認識と現在mainの差。7品それぞれについて、投入時のkind、記録上のchapterAffinity、rules一致、実着弾先を表にする
30. 少なくとも「7品専用の特別復活」「一般分類器＋新規配達record」「rules JSON全章化後に実装」「初回は窪地7品だけ一般規則へ接続」「ランダム失敗は実装しない」を比較する。最終推奨はx-highで決める

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #350の設計を行う
- [ ] 設計正本の置き場所を決める。推奨候補はdocs/75後続節または独立docs。配達法則の章横断基盤なら独立docsを検討する
- [ ] 少なくとも選択肢比較、推奨案、正典変更要否、構造的不成立の判定、通常配達種別との区別、窪地7品、layer/owner、save/schema、multiplayer、タイミング/演出、容量、検証、実装分割を書く
- [ ] docs/23 §6の「失敗に分類しない種別」との整合を明示する
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #350または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueを起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [ ] Issue #350へ設計完了コメントを残す。何が確定し、何を対象外へ残したか、次の実装Issueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。番号は実行時点で未使用の次番を使い、必要ならHG-0319へ参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_content_definitions.py check
  python3 scripts/check_content_definitions.py selftest
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- 実装コードを書かない。最初の実装Issue起票までで止める
- 窪地7品のID列挙だけで終わらせず、一般法則との接続を考えない設計にしない
- 不可分類・没素材・ゴミ箱・特大物を「届かなかった物」へ混ぜない
- 滞留（章内到達失敗）と淀み（着弾失敗）を混ぜない
- 正典の「必ず届く」語用法を壊すランダム失敗を、検証設計なしで入れない
- 既存Chapter 2配達・呼び水特例・拾得済みworld_unique配置の意味を壊さない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- measurement契約やsave schemaを設計TODO段階で変更しない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただしcontent schema/docs参照へ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. docs/23 §6の語用法と失敗分類
2. 章アフィニティ全章表と現行sliceの境界
3. 窪地7品の物語性
4. layer/owner/multiplayer
5. save/schemaと旧record terminal性
6. chunk load・容量・性能
7. 検証可能性
8. 実装分割
9. 面白さ（再び淀みで会う循環になっているか）

## 8. 成果物

完了時に少なくとも次があること。

1. 設計正本docs
2. 最初の実装Issue
3. Issue #350の設計完了コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #350の配達失敗・淀み戻り・章アフィニティ一般規則の実装へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
