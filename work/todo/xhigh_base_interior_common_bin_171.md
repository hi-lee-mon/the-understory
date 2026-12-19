# x-high TODO — Issue #171 拠点内装の個別発見と共同箱/共同捨て場UIの設計完成

> このファイル1つを起点に、ローカルのx-highセッションがIssue #171の設計を再開できるようにする。対象は**設計完成・実装Issue起票まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #171の拠点内装/個別発見/共同箱・共同捨て場UI実装へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**停止中は次のどちらかだけを行ってよい。

1. x-high設計セッションへこのTODOを渡して設計を完成させる
2. ユーザーへ「x-high設計未完のため実装へ進めない」と報告する

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #171へ設計完了コメントがある
- 設計正本docsが、選択肢比較・推奨案・正典変更要否・小屋配置/間隔ルール・共同箱操作・権限分離・multiplayer境界・検証方法・実装分割を持つ
- 正典docs/ADRとの整合が取れている
- 最初の実装Issueが起票され、チケットレビュー済みである
- handoff nodeが更新され、generate/check/selftestが通っている

このゲートは「設計前に実装へ進んで手戻りする」ことを防ぐ運用停止線であり、ビルド失敗ではない。実装エージェントが勝手に緩めない。例外はユーザー明示指示だけ。

## 0.1 なぜx-highへ渡すのか

Issue #171は、月見の小屋の内装発見と共同箱/共同捨て場UIを1つの拠点体験として決める設計である。正典の環境物語、拾得物layer、接触拾得、家具配置、共同箱の帰還フォールバック、公共再配置、所有者由来、共有施設の権限、multiplayer表示、save/永続実体を同時に扱う。局所実装から始めると、小屋の発見順を壊したり、共同箱をただの共有倉庫へ変えたり、素手右クリックの帰還フォールバックを壊したりしやすい。2026-12-19確定のx-high設計ゲート対象である。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0205
   python3 scripts/handoff_graph.py brief HG-0310
   python3 scripts/handoff_graph.py brief HG-0309
   python3 scripts/handoff_graph.py brief HG-0104
   python3 scripts/handoff_graph.py brief HG-0110
   python3 scripts/handoff_graph.py brief HG-0340
   ```
4. GitHub Issues
   ```bash
   gh issue view 171 --comments
   gh issue view 136 --comments
   gh issue view 360 --comments
   gh issue view 362 --comments
   gh issue view 442 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 正典
   - `docs/34_chapter_plots/01_moon_forest.md` §3.4・§4.2・§8（月見の小屋・草稿群・最古/最新の手紙）
   - `docs/52_lore_fragments.md` TX-01-F08a/F08b・TX-01-FLV01・絵本頁/草稿群の行
   - `docs/16_structures_dungeons.md` §3.1・§3.4（村・共同ゴミ箱/共同の捨て場）
   - `docs/45_nonverbal_guidance/03_environmental_storytelling.md`（Issue #171本文の `03_environmental_story.md` は存在しない。正しい正本はこちら）
   - `docs/14_items_crafting.md` §1.1・§3（拾得図鑑・宝物/由来の扱い）
   - `docs/23_discard_grammar.md` §5.1・§7・§9（帰還、返礼経路、共同箱のmultiplayer帰属）
   - `docs/32_system_specs.md` §2.2・§6（帰れない状態を作らない、multiplayer層）
   - `docs/38_numeric_tables/02_gear_devices.md` N-DEV-007
   - `docs/38_numeric_tables/04_mobs_economy.md` N-ECO-410・N-ECO-805・N-ECO-808
   - `docs/75_vertical_slice_implementation_design.md` §3.28・§3.35
   - `docs/30_adr/0004_story_state_model.md`
   - `docs/30_adr/0007_save_state_sync.md`
   - `docs/30_adr/0008_multiplayer.md`
   - `work/scrum/improvement_memos.md` S2-06/S2-12関連行
6. 現行実装
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/moon_view_hut.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/page4.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/end2.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/picking_basket.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/drafts.json`
   - `mod/src/main/resources/data/understory/understory_content/placements/chapter01/moon_forest/newest_letter.json`
   - `mod/src/main/java/com/understory/salvage/SalvageObjectEntity.java`
   - `mod/src/main/java/com/understory/salvage/SalvagePickupService.java`
   - `mod/src/main/java/com/understory/salvage/ContentPlacementService.java`
   - `mod/src/main/java/com/understory/salvage/ContentPlacementData.java`
   - `mod/src/main/java/com/understory/persistence/PersistentEntityLifecycleService.java`
   - `mod/src/main/java/com/understory/village/MoonForestStructureBuilder.java`
   - `mod/src/main/java/com/understory/trashbin/VillageCommonBinBlock.java`
   - `mod/src/main/java/com/understory/village/VillageCommonDiscardService.java`
   - `mod/src/main/java/com/understory/village/VillageCommonDiscardData.java`
   - `mod/src/main/java/com/understory/village/VillageContentService.java`
   - `mod/src/main/java/com/understory/village/TemplateStructureBuilder.java`
   - `mod/src/main/resources/data/understory/understory_content/structure_templates/common_bin_shelter.json`
   - `mod/src/main/resources/data/understory/understory_content/structure_templates/common_discard_site.json`
   - `mod/src/main/java/com/understory/verify/Vs23MoonForestVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs33MoonForestDensityVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs35StructureVillageVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs51CommonBinDiscardVerification.java`

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-base-interior-common-bin-171-design`
- mainの最新から作る。実装ブランチは作らない。
- このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、設計完了時の状態と証拠だけを更新し、設計本文はTODOへ長文複写しない。

## 2. 目的

Issue #171の設計を、実装へ移せる精度まで完成させる。対象は次の5つ。

1. 月見の小屋で頁・結末の欠片・摘み籠・草稿群・最新の手紙を、机/本棚/行李/窓辺/一隅で個別に発見する配置案を決める
2. 接触拾得の範囲と視認性を両立する最小間隔・高さ・家具との関係を決める
3. 共同箱の右クリック帰還フォールバックを残しつつ、倉庫/共有施設としてのUIを開く操作案を決める
4. 共同箱・共同捨て場・個人残置/共有物の権限分離と、共有倉庫化を防ぐ意味境界を決める
5. 実装Issue分割と最初の実装Issueを作り、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。ゼロから読む負荷を減らすために置く。

- 月見の小屋は「配置だけを広くばら撒く」のでなく、正典の家具意味に沿って机・棚/本棚・窓辺・一隅・小屋裏へ分け、接触で同時に拾えない最小距離を配置lintで機械化するのが有望
- 接触拾得そのものは維持し、インタラクト化は没腐遭遇・measurement・layer処理への波及が大きいため、まず配置と視線誘導で解くのが有望
- 共同箱は無制限containerへしない。帰還と投入の操作を保ちつつ、共有台帳/共同の捨て場の意味を示す読み物型または限定UIが第一候補。物理物の取出しは、他人由来物を「届ける/返す」行為と混ぜないよう慎重に決める
- 帰還フォールバックは素手操作へ残し、UI開放は明示的な別操作へ分けるのが有望。誤って帰還する・誤って投入するより、操作の意味が違うことを体で覚えられる形がよい

## 3. 現時点で確定している前提（設計の壊さない骨格）

- 共同箱はS1以来の帰還フォールバック。村へ来た者が現実へ帰れない状態を作ってはいけない
- 素手右クリックと接触は現在 `TransferService.enterVillageCommonBin` へ入る。この操作を曖昧にしない
- アイテム使用は共同の捨て場への公共再配置。個人投棄履歴・招待状・返礼へ接続しない現行境界を壊さない
- 共同箱の物は全員の捨て物が共同の捨て場へ集まり、各人の由来は保持される。共有倉庫・無料資源便所へ変える設計にしない
- 共同の捨て場は景観と物語の場であり、実用倉庫ではない。N-ECO-808の「共有施設利用は持ち込み材料を不要にしない」を守る
- 月見の小屋の正典は、机上の書きかけ手紙、棚の何百通もの手紙、摘み籠は小屋の一隅で見つかる、草稿群は小屋の裏/本棚の陰、絵本頁4は小屋、結末欠片の1つは小屋である
- 摘み籠は翁の譲渡ではなく小屋で発見する一本化（51-U2-Q2承認）が確定している
- 現行配置は `moon_view_hut` アンカー周りへ近接している。例として page4/end2/picking_basket は y=1 で x/z 1〜2ブロック差、drafts/newest_letter も同じ小屋圏である。接触拾得でまとめて拾えてしまう問題は実データに基づく
- `SalvageObjectEntity` はItemDisplayで `playerTouch` による接触拾得。右クリックインタラクト中心の拾得ではない
- 林の拾得物は自動再配置しない方針がdocs/75 §3.28にある。衝突解消は意味を保つ最小移動と配置検証で行う
- 村の内装は「豪華さ」でなく「拾い直された暮らし」を見せる。長文の読み物を増やす方向にはしない
- 共同箱の物理構造として `common_bin_shelter` と `common_discard_site` のtemplate定義はあるが、UI意味は未設計
- 村宛48h配達（Issue #362）も共同箱を使う予定だが、x-high設計は未完。Issue #171で共同箱UIを決めるとき、#362の着弾/開封と操作が衝突しないよう連携点だけは残す
- 検証用の見た目だけの修正で正典の場所意味を移動しない。場所を変えるなら正典変更要否を分ける

## 4. x-highで必ず詰める未決論点

次を現行main基準で深く詰める。Issue本文の受入条件をそのまま実装メモへ写すだけにしない。

1. 月見の小屋で、どの品を机・本棚・行李・窓辺・小屋の裏・一隅へ置くか。正典の場所意味と実際の到達導線を表へ整理する
2. page4・end2・picking_basket・drafts・newest_letterの最小水平/垂直距離。接触で同時拾得にならない基準を数値化する
3. 「個別に発見する」とは、単に距離を離すか、家具の陰/高さ/視線方向で発見時間を分けるか。どこまでを配置データ、どこまでを内装blockで担うか
4. 小屋内部/裏の実寸法と現行テンプレートに収まるか。収まらない場合、内装を広げるのか、家具だけで分けるのか、配置を微調整するのか
5. 拾得物を床置きItemDisplayのままにするか、小さな台座/机上面へ載せるか。ItemDisplayの高さ・回転・scaleの正典ルールが必要か
6. 接触拾得のままで発見順を制御できるか。インタラクト拾得へ変えると没腐遭遇・WORLD_UNIQUE/personal_instance・measurement pickupへ影響するか
7. 朱の発見標識とglowingを維持しつつ、家具の陰へ隠しすぎない視認性をどう両立するか
8. VS-23の `isVisiblyExposed` ルールと矛盾しないか。本棚陰・家具裏へ置くと現在の露出lintが落ちる可能性をどう扱うか
9. 配置移動が正典変更か実装修正かを、品目ごとに分ける。特に草稿群の「小屋の裏・本棚の陰」は現行配置より厳密化できるか
10. 既存saveで拾得済み/未拾得の配置を移すとき、配置IDを変えず座標だけ変えてよいか。migrationが必要か
11. 共同箱UIを開く操作。素手右クリック帰還を残したまま、sneak+右クリック、上半分/下半分、側面、専用レバー、近接block、別の看板など何を採るか
12. 共同箱UIは本当にcontainer UIか。共有貢献台帳・由来説明・共同の捨て場への誘導を示す読み物/ステータスUIの方が正典に合うか
13. 共同箱や共同捨て場から物を回収できるか。できる場合、自分が入れた物だけか、無主物か、他人の物も「届ける/返す」行為つきで取れるか
14. physical objectは現在WORLD_UNIQUEで誰でも拾え、由来は付く。これは正典の「見学可・無主のみ拾える/他人の物は返す行為」とどう整合するか
15. aggregate化されたガラクタを回復可能にするか。景観blockを壊せるか、壊したら資源化するか、記録だけ減るか
16. 共同箱UIが実質無限共有倉庫になることをどう防ぐか。容量・公共性・由来保持・取り出しコスト・景観固定のどの手段が正典に合うか
17. 共同箱の投入物がitem使用で即座に消える現行操作と、UI確認の操作が競合しないか。誤投入を防ぐか
18. 共同箱に誤って入れた物の取り返しを許すか。許すと公共再配置の意味が弱まり、許さないと誤操作が痛い
19. #362村宛48h配達の着弾物を共同箱で開ける操作と、#171のUI操作をどう共存させるか。両方x-high未完なので接続だけ設計し、実装依存を作りすぎないか
20. 共同箱の帰還フォールバックを検証で保証する方法。UI追加後も素手右クリックで現実へ戻ることをVS-03/VS-28/新規VSで見るか
21. 共同捨て場の権限分離。個人の残置物、common discard object、無主漂着物、他人由来物を表示/拾得/返却のどう違う扱いにするか
22. `VillageCommonDiscardData` は所有者別貢献量を持つが、個別物理物と厳密には結び付いていない。UIで所有者別表示をするなら台帳/schemaをどう拡張するか
23. 個別物理物を台帳化するとsave schema・multiplayer privacy・既存save migrationが動く。本当に必要か、表示はOriginDataだけで足りるか
24. UIのmultiplayer同時アクセス。container化するなら二重取出し競合、読み物型なら同時表示矛盾をどう解くか
25. UIを開いた時の音・蓋・住人反応をどうするか。村の生活感を増やすが、SER10定型や#362の着弾音と混線させない
26. 共同箱の周辺内装。雨避け・仕切り・回収動線はあるべきだが、帰還時にプレイヤーを閉じ込めないか
27. 月見の小屋の内装修正と村の共同箱UIを1Issueで実装するか、2つ以上の実装Issueへ分けるか。推奨分割を作る
28. 自動検証ルール。配置間距離、接触同時拾得不可、露出、到達性、帰還操作、共同箱UI操作、権限分離をVSでどう確認するか
29. pure unit test化できる距離/配置lintとserver検証が必要な操作の境界
30. 正典変更が必要な場合、どのdocs/ADRをどう改訂するか。ADRは直接書き換えず新ADRが必要か判断する
31. 選択肢比較に少なくとも「配置だけで分離」「家具/内装も追加して分離」「共同箱は読み物型UI」「共同箱を限定的container化」「帰還操作とUI操作をblock部位で分離」を入れる。最終推奨はx-highで決める

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #171の設計を行う
- [ ] 設計正本の置き場所を決める。推奨候補は新設docsまたはdocs/75のS2後続節。村/拠点横断性が強い場合は独立docsを検討する
- [ ] 少なくとも選択肢比較、推奨案、正典変更要否、小屋配置/距離/視認性、共同箱操作、UI形態、権限分離、multiplayer、save/schema、検証、実装分割を設計へ書く
- [ ] 正典引用を実ファイルで確認する。特にdocs/34/01 §3.4/§8、docs/52、docs/16 §3.4、docs/23 §9、docs/75 §3.28/§3.35
- [ ] Issue本文の誤参照 `docs/45_nonverbal_guidance/03_environmental_story.md` は存在しないことを確認し、正しい `03_environmental_storytelling.md` を使う。必要ならIssue #171へ補足コメントする
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #171または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueを起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [ ] 必要なら後続Issue分割案もIssue #171コメントまたは設計正本へ書く
- [ ] Issue #171へ設計完了コメントを残す。何が確定し、何を対象外へ残したか、次の実装Issueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。番号は実行時点で未使用の次番を使い、HG-0205/HG-0310へ必要な参照を足す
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
- 共同箱の帰還フォールバックを壊さない
- 共同箱を普通の共有倉庫や無料資源供給所へ変えない
- 個人投棄履歴・招待状・返礼へ公共再配置を混線させない
- 月見の小屋の物を単純に広くばら撒き、小屋の内装としての意味を薄めない
- 正典の「草稿群は小屋の裏・本棚の陰」「最新の手紙は小屋の机上」「摘み籠は小屋の一隅」を無視しない
- 接触拾得を無検証でインタラクト拾得へ変えない。measurement・personal_instance・遭遇lockへの影響を見る
- Issue #362の村宛配達設計を横取りしない。共同箱操作の接続点だけを書く
- Issue #137/#173/#174/#175やIssue #399の設計を横取りしない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- measurement契約やsave schemaを設計TODO段階で変更しない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただしcontent schema/docs参照へ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. 正典適合
2. 小屋での発見順・距離・視認性
3. 既存save互換と配置ID migration
4. 共同箱の帰還フォールバック
5. 公共再配置と共有倉庫化防止
6. 所有者由来とmultiplayer権限
7. save/schema/永続実体
8. #362との共同箱操作共存
9. 実装分割と検証可能性
10. 面白さ（拠点が暮らしの場に見えるか、操作説明なしで分かるか）

## 8. 成果物

完了時に少なくとも次があること。

1. 設計正本docs
2. 最初の実装Issue
3. Issue #171の設計完了コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #171の実装へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
