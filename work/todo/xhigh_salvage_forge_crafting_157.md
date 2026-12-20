# x-high TODO — Issue #157 拾得鍛錬台の正典製作手続の設計完成

> このファイル1つを起点に、ローカルのx-highセッションがIssue #157の設計を再開できるようにする。対象は**設計完成・実装Issue起票まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #157の拾得鍛錬台のプレイヤー製作経路・制作UI・JEI/レシピ案内実装へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**停止中は次のどちらかだけを行ってよい。

1. x-high設計セッションへこのTODOを渡して設計を完成させる
2. ユーザーへ「x-high設計未完のため実装へ進めない」と報告する

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #157へ設計完了コメントがある
- 設計正本docsが、選択肢比較・推奨案・正典変更要否・正確な個数消費・共同鍛錬場との役割分担・素材供給章・JEI/レシピ案内・検証方法・実装分割を持つ
- 正典docs/ADRとの整合が取れている
- 最初の実装Issueが起票され、チケットレビュー済みである
- handoff nodeが更新され、generate/check/selftestが通っている

このゲートは「設計前に近似レシピや専用UIを実装して正典コストを壊す」ことを防ぐ運用停止線であり、ビルド失敗ではない。実装エージェントが勝手に緩めない。例外はユーザー明示指示だけ。

## 0.1 なぜx-highへ渡すのか

Issue #157は新しい制作手続の設計であり、正典コスト・制作器/クラフト体系・素材供給章・村の共同施設・プレイヤー拠点・JEI案内を跨ぐ。バニラ3x3クラフトでは 6+3+1=10個の正確な消費を表せず、近似レシピを置くと正典を壊す。安易な専用UIを足すと説明負荷と実装面が膨らみ、儀式的配置に寄せすぎると発見性と検証可能性が下がる。2026-12-19確定のx-high設計ゲート対象である。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0205
   python3 scripts/handoff_graph.py brief HG-0105
   python3 scripts/handoff_graph.py brief HG-0308
   python3 scripts/handoff_graph.py brief HG-0343
   ```
4. GitHub Issues
   ```bash
   gh issue view 157 --comments
   gh issue view 138 --comments
   gh issue view 136 --comments
   gh issue view 445 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 正典
   - `docs/14_items_crafting.md` §1.2・§3・§5（段位三層、携行品、N-DEV-301確定、JEI連携）
   - `docs/38_numeric_tables/02_gear_devices.md` N-DEV-301・§3.6.6・§5 U2-16
   - `docs/38_numeric_tables/01_items.md` 没の板材・没の鉄材・没の歯車・拾い人の鉤・携行品の各行
   - `docs/38_numeric_tables/04_mobs_economy.md` 素材供給/章別経済の該当行
   - `docs/75_vertical_slice_implementation_design.md` §3.31
   - `work/scrum/improvement_memos.md` S2-03関連行
   - `docs/42_risk_register.md` R-52（この設計の対象課題。完了扱いにするのは設計完了ではなく実装完了後）
   - `docs/32_system_specs.md` §1.2・§7（器容量と拾得鍛錬の導入）
   - `docs/30_adr/0004_story_state_model.md`
   - `docs/30_adr/0007_save_state_sync.md`
   - `docs/30_adr/0008_multiplayer.md`
6. 現行実装
   - `mod/src/main/java/com/understory/crafting/SalvageForgeBlock.java`
   - `mod/src/main/java/com/understory/crafting/SalvageForgeRecipe.java`
   - `mod/src/main/java/com/understory/crafting/UnderstoryRecipes.java`
   - `mod/src/main/java/com/understory/menu/SalvageForgeMenu.java`
   - `mod/src/main/java/com/understory/client/screens/SalvageForgeScreen.java`
   - `mod/src/main/java/com/understory/crafting/NamingCandidates.java`
   - `mod/src/main/java/com/understory/registry/SalvageRegistryService.java`
   - `mod/src/main/java/com/understory/transfer/CarrySchema.java`
   - `mod/src/main/java/com/understory/item/UnderstoryItems.java`
   - `mod/src/main/resources/data/understory/recipe/full_moon_crystal.json`
   - `mod/src/main/resources/data/understory/recipe/full_moon_crystal_from_fragment.json`
   - `mod/src/main/resources/data/understory/recipe/scavenger_hook.json`
   - `mod/src/main/resources/data/understory/recipe/salvage_pouch_expanded.json`
   - `mod/src/main/resources/data/understory/recipe/salvage_pouch_large.json`
   - `mod/src/main/resources/data/understory/recipe/blank_name_tag.json`
   - `mod/src/main/resources/data/understory/tags/item/molder_materials.json`
   - `mod/src/main/resources/data/understory/understory_content/structure_templates/training_ground.json`
   - `mod/src/main/java/com/understory/village/VillageStructureBuilder.java`
   - `mod/src/main/java/com/understory/verify/Vs31SalvageCraftingVerification.java`

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-salvage-forge-crafting-157-design`
- mainの最新から作る。実装ブランチは作らない。
- このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、設計完了時の状態と証拠だけを更新し、設計本文はTODOへ長文複写しない。

## 2. 目的

Issue #157の設計を、実装へ移せる精度まで完成させる。対象は次の5つ。

1. 正典コスト 没の板材×6＋没の鉄材×3＋没の歯車×1 を正確に消費する制作手続を決める
2. 専用制作器・複数段階の材料投入・クラフト拡張・儀式的配置などを比較し、推奨案を決める
3. 村の共同鍛錬場とプレイヤー設置鍛錬台の役割分担を決める
4. 没の鉄材・没の歯車の主供給章と入手順の整合、JEI/レシピ案内での誤解防止を決める
5. 実装Issue分割と最初の実装Issueを作り、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。ゼロから読む負荷を減らすために置く。

- バニラ3x3は同種材料の複数スロット要求はできても、総材料10個を9スロットへ正確に乗せられない。無理に近似せず、制作専用の小さな器または多段投入で正確な10個消費を表す方が正典に近い
- 「台をクラフトする」のではなく、材料を村の共同鍛錬場や型枠へ奉納/組み立てて自分の台へ結実させる儀式的制作は主題に合う可能性があるが、説明・保存・multiplayer・検証が重い
- 逆に通常の専用制作UIは分かりやすいが、単なる大きいクラフト画面になると「拾得物を直す」主題が薄れる
- 村の共同鍛錬場は公共の最初の鍛錬体験、個人台は拠点へループを持ち帰る成長報酬、という役割分担が有望
- 没の鉄材・没の歯車の供給が第4章主なら、第1章時点で個人台を作れるかは正典コストのままでは成立しない可能性が高い。供給を前倒しするか、制作解禁時期を遅らせるか、正典コストの読み違いがないかを分けて詰める必要がある

## 3. 現時点で確定している前提（設計の壊さない骨格）

- N-DEV-301の正典コストは没の板材×6＋没の鉄材×3＋没の歯車×1。近似レシピで誤魔化さない
- 拾得鍛錬台はプレイヤー設置型。村の共同鍛錬場との併用も正典上あり得る
- 段位範囲は基本位→上位（真の姿化）のみ。仮の姿は第4章限定、上位・特別鍛錬は救出後の鍛冶師
- 護石式マラソンを作らない。正確なコストを守ることと、延々素材集めを義務化することは別である
- S2-03では個人製作レシピを公開せず、村の共同鍛錬場配置を正とした。現行実装に個人制作経路はない
- 現行の鍛錬レシピは `understory:salvage_smithing_transform` 専用typeで、vanilla smithingへ混ざらない。ただしtemplate/base/additionは個数を持たない `Ingredient` で、複数個消費の表現力はない
- 現行の最小ループは第1章までに得られる品を使う。没の鉄材・没の歯車を消耗材料にしていないのは、主供給が第4章だからである
- 没の板材は量産材、紙片は第2章以降、鉄材/歯車は第4章主供給という進行正典を無視しない
- JEI連携は通常レシピJSON自動表示、独自機構はJEIカテゴリ、意図的に隠すレシピだけ発見後解禁という確定方針がある
- 実装未了だからといって正典コストを勝手に変更しない。変更が必要なら「正典変更」と「実装不足で済む範囲」を分離する

## 4. x-highで必ず詰める未決論点

次を現行main基準で深く詰める。Issue本文の受入条件をそのまま実装メモへ写すだけにしない。

1. 正確な10個消費を表す手段。専用制作器、複数段階投入、クラフト拡張、儀式的配置、材料束の中間アイテム化、鍛錬台自体のブロック組立てを比較する
2. バニラ3x3で10個を表せない制約を、UI制約として残すか、制作意味として再解釈するか
3. 材料を1個ずつ入れる身体操作は主題に合うか、冗長なだけか。配信で見て分かるか
4. 中間アイテム（板材束・鉄材束・歯車芯など）を挟む案は正典コストの正確性を保ったまま3x3へ乗るが、「束ねただけで材料が減る」ごまかしにならないか
5. 儀式的配置案では、配置した材料の保存・取り壊し・他人干渉・multiplayer所有をどうするか
6. 専用制作器案では、その制作器自体をどう作るか。制作器の制作器問題が起きないか
7. 村の共同鍛錬場で個人台を「仕立てる」案は、公共施設を最初の師匠にできるか。N-ECO-808の共有施設利用と矛盾しないか
8. 村で個人台を作ると材料を無料化していないか。共有施設利用は持ち込み材料を不要にしない正典を守れるか
9. 個人台を得る時期。第1章、第2章、第4章以降のどれが物語と経済に合うか
10. 没の鉄材×3・没の歯車×1の主供給が第4章なら、現行正典コストのまま第1章で作れるのか。作れないなら正典が想定する制作時期はどこか
11. 供給章を変えず少量の前倒し供給を置く案は、第4章の発見意味を壊さないか
12. 正典コストの「推定値」表記をどこまで確定済みと読むか。変更が必要ならユーザー承認論点になるか
13. 共同鍛錬場と個人台でレシピ差を付けるか。同じレシピなら個人台の意味は利便性だけか
14. 個人台を現実側へ設置できる正典を活かすか。国と現実で性能差を付けないか
15. 個人台の破壊・移動・ドロップ。材料の一部を失うか、そのまま回収できるか
16. JEIで拾得鍛錬レシピと台本体の制作手順をどう見せるか。隠す対象ではないが、独自機構なので誤解しない表示が必要
17. レシピブック/進捗で案内するか。物語発見を壊さない範囲はどこか
18. 没腐度・登録状態・由来が材料へ付いている場合、制作材料として使えるか。登録済み素材を消費してよいか
19. 材料に個別由来がある場合、それを消費して台へ変えることは「失われた物語」扱いになるか。図鑑記録へ残すか
20. multiplayerで共同制作を許すか。誰の材料を誰が台へ変えられるか
21. 制作途中の中断/ログアウト/死亡/チャンクアンロードで材料が消えない方式
22. save schemaが必要か。block entity、進捗attachment、ワールドSavedDataのどれにするか
23. 検証可能性。個数消費・段階投入・途中離脱・他人干渉・JEI表示・共同鍛錬場回帰をVS/pure unitでどう分けるか
24. 実装コスト。既存menu/recipe/typeを拡張する範囲と、新block entity/UIを足す範囲の比較
25. 操作説明なしで分かるか。正典は説明を減らす方向なので、UIに長文を置かずどう教えるか
26. 第4章の鍛冶師実装と矛盾しないか。個人台の段位を超える鍛錬は鍛冶師へ残す
27. 今後の仮の姿や上位鍛錬でrecipe type/カテゴリを分ける必要があるか
28. 最初の実装Issueを、制作手続だけ・JEIだけ・検証拡張だけへ分割すべきか
29. 選択肢比較に少なくとも「中間束アイテムで3x3表現」「専用制作器」「村の共同鍛錬場での儀式的仕立て」「block組立て/マルチブロック」「制作解禁を第4章以降へ遅らせる」を入れる。最終推奨はx-highで決める

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #157の設計を行う
- [ ] 設計正本の置き場所を決める。推奨候補はdocs/75のS2後続節または独立docs。制作体系が章横断なら独立docsを検討する
- [ ] 少なくとも選択肢比較、推奨案、正典変更要否、正確な消費手順、共同/個人の役割、素材供給章、JEI案内、save/schema、multiplayer、検証、実装分割を設計へ書く
- [ ] 正典引用を実ファイルで確認する。特にdocs/14 §1.2/§5、docs/38/02 N-DEV-301、docs/75 §3.31、S2-03改善メモ
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #157または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueを起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [ ] 必要なら後続Issue分割案もIssue #157コメントまたは設計正本へ書く
- [ ] Issue #157へ設計完了コメントを残す。何が確定し、何を対象外へ残したか、次の実装Issueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。番号は実行時点で未使用の次番を使い、HG-0205へ必要な参照を足す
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
- 近似クラフトレシピを仮置きしない
- 正典コスト 没の板材×6＋没の鉄材×3＋没の歯車×1 を実装都合で削らない
- 没の鉄材・没の歯車を第1章へ大量供給して第4章の経済を壊さない
- 村の共同鍛錬場を不要化しない
- 共有施設を無料素材供給所へしない
- 鍛冶師の上位/特別鍛錬や第4章の仮の姿を個人台へ先取りしない
- JEIで物語上隠すべきレシピまで露出しない。ただし鍛錬レシピ全表示の確定方針と混同しない
- Issue #138の携行品UI設計を横取りしない。JEI/案内の接続点だけを書く
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- measurement契約やsave schemaを設計TODO段階で変更しない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただしcontent schema/docs参照へ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. 正典コストと段位適合
2. 素材供給章・経済・護石式マラソン回避
3. 共同鍛錬場と個人台の役割
4. 操作の発見性と配信での分かりやすさ
5. JEI/レシピ案内
6. save/schema・block entity・途中離脱
7. multiplayer所有と材料消費
8. 実装分割と検証可能性
9. 面白さ（拠点へ持ち帰る成長になっているか）

## 8. 成果物

完了時に少なくとも次があること。

1. 設計正本docs
2. 最初の実装Issue
3. Issue #157の設計完了コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #157の実装へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
