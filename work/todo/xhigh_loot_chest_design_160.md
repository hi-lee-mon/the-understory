# x-high TODO — Issue #160 宝箱戦利品の正典枠構成と生成方式の設計完成

> このファイル1つを起点に、ローカルのx-highセッションがIssue #160の設計を再開できるようにする。対象は**現行実装の正典適合監査・設計完成・実装/close判断まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #160の宝箱戦利品の正典枠構成・生成方式の設計変更、loot table schema拡張、宝箱UI実装、既存loot tableの意味変更へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**

例外：既存実装の明確なbug修正、検証flake修正、表示/検証の誤り修正は、設計意味を変えない範囲で別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #160へ設計完了またはclose可否の根拠コメントがある
- 設計正本docsが、現行実装の正典適合監査・残る差異・推奨案・正典変更要否・multiplayer/save/schema・経済収支・検証方法・実装分割またはclose条件を持つ
- R-53をどう扱うか（realized継続・mitigating・closed）の根拠が書かれている
- 最初の実装Issueが必要なら起票され、チケットレビュー済みである。不要ならIssue #160のclose条件を満たす理由が明記されている
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #160は宝箱・loot table・経済収支・正典供給・multiplayer開封状態・save schemaを跨ぐ。さらに現行mainには既に汎用loot table実装が入っており、未設計の新規実装ではない。実装済み部分を正典として追認するのか、仮実装として修正するのか、Issue #160をcloseできるのかを深く判断する必要がある。2026-12-19確定のx-high設計ゲート対象である。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0205
   python3 scripts/handoff_graph.py brief HG-9001
   ```
   `HG-9001` は大きい履歴ノードなので、briefで足りなければ該当行だけ読む。
4. GitHub Issues
   ```bash
   gh issue view 160 --comments
   gh issue view 134 --comments
   gh issue view 448 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 正典
   - `docs/14_items_crafting.md` §4
   - `docs/38_numeric_tables/04_mobs_economy.md` §3.1・§4.1
   - `docs/23_discard_grammar.md` §7
   - `docs/51_chapter_boards/moon_island.md` BD-IS-022
   - `docs/75_vertical_slice_implementation_design.md` §3.32・§3.35
   - `docs/79_chapter02_slice_implementation_plan.md` 宝箱関連行
   - `docs/42_risk_register.md` R-53
   - `work/scrum/improvement_memos.md` S2-04関連行
   - `docs/30_adr/0007_save_state_sync.md`
   - `docs/30_adr/0008_multiplayer.md`
6. 現行実装
   - `mod/src/main/java/com/understory/content/ContentDefinitions.java` `LootTableDefinition`
   - `mod/src/main/java/com/understory/content/UnderstoryContentManager.java` loot table読込
   - `mod/src/main/java/com/understory/village/LootChestService.java`
   - `mod/src/main/java/com/understory/village/MoonForestContentService.java` chest interaction / `lootChestAt`
   - `mod/src/main/java/com/understory/salvage/ContentPlacementService.java` `loot_chest` materialize
   - `mod/src/main/java/com/understory/attachment/PlayerChapterStates.java` interaction state
   - `mod/src/main/java/com/understory/chapter/ChapterForecastService.java` loot chest forecast
   - `mod/src/main/java/com/understory/chapter/ChapterGateService.java` locked中の宝箱抑制
   - `mod/src/main/resources/data/understory/understory_content/loot_tables/chapter01/standard.json`
   - `mod/src/main/resources/data/understory/understory_content/loot_tables/chapter01/detour.json`
   - `mod/src/main/resources/data/understory/understory_content/loot_tables/chapter02/standard.json`
   - `mod/src/main/resources/data/understory/understory_content/loot_tables/chapter02/detour.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/loot_chest_entrance.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/loot_chest_camp.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/loot_chest_hill.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/loot_chest_orchard.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moonlit_islet/loot_chest_landing.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moonlit_islet/loot_chest_shrine.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter02/unread_harbor/offshore_islet_detour_chest.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter02/unread_harbor/keeper_house_chest.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter02/unread_harbor/cargo_mountain_maze_chest.json`
   - `mod/src/main/java/com/understory/verify/Vs23MoonForestVerification.java` 宝箱関連行
   - `mod/src/main/java/com/understory/verify/Vs28EndToEndVerification.java` 宝箱関連行
   - `mod/src/main/java/com/understory/verify/Vs32MoonlitIsletVerification.java` 宝箱関連行
   - `mod/src/main/java/com/understory/verify/Vs37RestartPersistenceVerification.java` chest interaction保存関連行
   - `mod/src/main/java/com/understory/verify/Vs54Chapter2ContentDeliveryVerification.java` 宝箱関連行

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-loot-chest-160-design`
- mainの最新から作る。実装ブランチは作らない。
- このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、設計完了時の状態と証拠だけを更新し、設計本文はTODOへ長文複写しない。

## 2. 目的

Issue #160の設計を、実装へ移せる精度まで完成させる。ただし本件はグリーンフィールドではない。目的は次の5つ。

1. 現行 `LootChestService`・loot table codec・配置JSON・開封保存が、N-ECO-301〜307をどこまで満たすか監査する
2. 満たす部分を正典実装として追認するか、仮実装として修正対象へ分けるか決める
3. 固定枠・レア枠・ガラクタ枠のpool内容が章アフィニティ・消耗品・断片・ガラクタの正典意味に合うか詰める
4. 「リスポーンなし」、per-player開封、直接インベントリ付与、将来のコンテナUI、multiplayer公平性の解釈を確定する
5. Issue #160をcloseできるのか、追加実装が必要なのかを決め、必要なら実装Issueへ分割する

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 現行実装は固定枠・レア枠・ガラクタ枠・寄り道30%・結末の欠片非含有・決定論seed・per-player開封記録を既に持つ。Issue #160は新規設計というより、正典適合監査と設計正本化が中心になりうる
- ただし正典の「リスポーンなし」はworldで一度だけとも読め、現行per-player開封はmultiplayer用の緩和かもしれない。この解釈が最重要論点
- 直接インベントリ付与はS2-04時点の簡易導線の名残で、将来はコンテナUIへ戻すべき可能性がある。ただしUIを足すことが必ず正解とは限らず、発見演出と検証容易性を比較する
- Chapter 1/2 loot tableは枠構造を持つが、固定枠の品目が「章アフィニティ素材×2〜3・消耗品・断片0〜1」の意味へ完全に沿っているかは未確認
- R-53は実装追加だけでcloseせず、正典枠・pool意味・開封保存・経済収支・検証が揃った時だけ閉じるべきである

## 3. 現時点で確定している前提（設計の壊さない骨格）

- 宝箱構成は固定枠3〜4＋レア枠1＋ガラクタ枠1〜2
- レア率は通常15%、寄り道区画の箱のみ30%
- レア内容比は記念品級実用品50%・宝物級没素材35%・希少ロア物15%
- 結末の欠片は宝箱へ入れない
- 宝箱はリスポーンなし
- 本線章の宝箱密度は4〜9箱/章。Chapter 1は4〜6、Chapter 2は5〜8
- 護石式マラソンを作らない
- 進行必須物は固定配置のみにし、宝箱のランダムへ依存させない
- 現行loot table schemaは`fixed_slots`、`rare_slot.chance/pool`、`junk_pool`、`junk_slot_min/max`を持つ
- 現行 `UnderstoryContentManager.validateLootTables` は、固定枠3〜4・ガラクタ枠1〜2・レア率15/30以外禁止・tier比50/35/15・結末の欠片混入禁止・参照先存在・owner一致・寄り道配置だけ30%をload failで検査する。つまり数値構造の多くは既に機械担保されている
- 現行生成乱数は配置IDとplayer UUIDからの決定論seedで、同じplayerは同じ結果になる
- 現行開封状態はplayer attachment `PlayerChapterStates.interactions` へ保存され、再起動migration済み
- 現行Chapter 1はmoon_forest 4箱＋moonlit_islet 2箱、Chapter 2はunread_harbor 7箱のloot_chest配置がある。小島2箱は移行対象に含める
- loot chestはshared physical chestとして置かれるが、中身付与は直接インベントリ/足元dropであり、vanilla containerの中身を開くUIではない

## 4. x-highで必ず詰める未決論点

1. 「リスポーンなし」はworldで一度だけか、playerごとに一度か。multiplayer正典とsingleplayer体験のどちらを優先するか
2. per-player開封なら、physical chestが空に見えないことは矛盾しないか。UIを開いたとき何が見えるべきか
3. 直接インベントリ付与を維持するか、コンテナUIへ戻すか。発見演出・配信映え・検証・実装コストを比較する
4. 固定枠はすべて必須でよいか。`min_count/max_count`で個数だけ揺れる現行で正典の3〜4スロットを満たすか
5. fixed_slotsが4件あると常に4枠になり、3枠の宝箱を表せない。3〜4の変動は配置単位でloot tableを分けるべきか、schemaでslot数抽選にすべきか
6. `rare_slot.pool` のweight 50/35/15は正典比だが、pool内に複数itemを置く将来、tier内の抽選とtier比をどう分けるか
7. Chapter 1の固定枠が章アフィニティ素材×2〜3・消耗品・断片0〜1に沿うか。`eve_fruit`/`eve_fruit_seed`の扱いは消耗品か
8. Chapter 2の固定枠3件は正典の3〜4を満たすが、固定枠へ`undelivered_mail_bundle`を必ず入れるのは世界観に合うか、経済を壊さないか
9. junk poolの`paper/stick/string/planks`は「ガラクタ」の正典か、ただのvanilla fillerか。由来・没素材としての意味を持たせるべきか
10. 宝箱由来の`OriginData.unknown`付与で十分か。拾得物・素材・手紙・名札で由来の扱いを分けるべきか
11. 宝箱品を再投棄したときの章アフィニティと循環は既存ルールに乗るか。Chapter 2では実装済み、Chapter 1やvanilla junkはどうか
12. world_unique/personal_instance/individual layerと宝箱の関係。宝箱そのものはshared physicalだが中身は個別生成でよいか
13. 他人が先に開けた箱を自分も開けられることは「共有世界の発見」と矛盾しないか。配信/multiplayerの楽しさはどちらが強いか
14. 開封済み状態をplayer attachmentへ持つ現行方式は正しいか。chestごとのworld stateやblock entityへ持つべき条件はあるか
15. 既存legacy `PlayerChapter01State.ChestRecord` migrationとの整合は十分か。今後schemaを変える必要があるか
16. `detour` flagとloot table自体のchanceの二重指定は矛盾しないか。寄り道30%は配置側かtable側どちらを正本にするか
17. loot tableを章/環礁/用途別へ増やす命名規則。`chapter01/standard`と`chapter01/detour`で将来足りるか
18. 寄り道以外でレア率を変えたい箱（構造報酬、boss前、隠し部屋）をどう表すか
19. 経済収支の検証方法。期待値計算をpure unitにするか、loot table lintで供給上限を検査するか
20. レア枠の宝物級没素材が没腐化・真の姿化・登録へどう接続するか
21. JEI/図鑑で宝箱から出ることを見せるか。発見の楽しみを壊さない範囲はどこか
22. 配置数が章別密度を満たすか。Chapter 1は6箱、Chapter 2は7箱で正典幅内だが、「本線」「寄り道」「序」の内訳は妥当か
23. 月下の小島2箱はdetour扱いでよいか。S2-04の移行対象として既にdetourだが正典確認が必要
24. 宝箱の開封演出・音・particleは本Issueで扱うか、演出Issueへ分けるか
25. 実装Issue分割。schema修正・pool調整・コンテナUI・経済lint・検証拡張を1本にするか分けるか
26. Issue #160をcloseする条件。現行実装追認だけで足りる場合と、追加修正が必要な場合の分岐を明確にする
27. R-53の状態遷移。realized継続・mitigating・closedのどれが適切か
28. 既存実装のload validationは枠数・率・tier比・結末の欠片禁止までは機械担保するが、pool品目の章アフィニティや世界観、経済収支の意味までは証明していない。何を追加検証するか
29. Chapter 3以降の量産で loot pool を作る手順。章設計者がどこへ何を書くかをテンプレート化するか

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、現行実装の正典適合表を作る（満たす・一部満たす・満たさない・判断不能）
- [ ] Issue #160の設計を行う。設計正本の置き場所を決める。推奨候補はdocs/75後続節または独立docs。章横断量産手順になるなら独立docsを検討する
- [ ] 少なくとも現行実装監査、選択肢比較、推奨案、正典変更要否、リスポーン/per-player解釈、pool意味、経済収支、save/schema、multiplayer、検証、実装分割またはclose条件を書く
- [ ] R-53へどう反映するか決める。設計だけで状態を動かさず、必要なら実装完了後へ送る
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #160または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueが必要なら起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [ ] Issue #160へ設計完了またはclose可否の根拠コメントを残す
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。HG-0205へ必要な参照を足す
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

- 実装コードを書かない。必要なら最初の実装Issue起票までで止める
- 現行実装が既にあるという理由だけでIssue #160をcloseしない
- 逆に、未設計だからといって正典適合済みの実装を無条件に仮実装扱いしない
- per-player開封とworldリスポーンなしの違いを曖昧なまま実装へ落とさない
- ランダム報酬へ進行必須物を入れない
- 結末の欠片を宝箱へ入れない
- 護石式マラソンや周回前提の経済を作らない
- Chapter 1/2 poolを正典確認なしで量産テンプレート化しない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- measurement契約やsave schemaを設計TODO段階で変更しない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただしcontent schema/docs参照へ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. N-ECO-301〜307の数値適合
2. pool内容の章アフィニティと世界観
3. multiplayerとper-player開封
4. save/schemaと既存migration
5. 直接付与と将来UI
6. 経済収支と護石式マラソン回避
7. 検証可能性
8. 実装分割とIssue close条件
9. 面白さ（開ける瞬間の期待と章の性格が出ているか）

## 8. 成果物

完了時に少なくとも次があること。

1. 現行実装の正典適合監査
2. 設計正本docs
3. 最初の実装Issue、またはIssue #160 closeの根拠
4. Issue #160の設計完了コメント
5. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
6. 新規または更新済みhandoff node
7. `STATE.md` 再生成結果
8. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #160の設計変更・schema拡張・宝箱UI実装・loot table意味変更へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
