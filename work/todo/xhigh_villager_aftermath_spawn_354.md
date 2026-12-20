# x-high TODO — Issue #354 TX-VIL後続住人スポーン設計

> このファイル1つを起点に、ローカルのx-highセッションがIssue #354の残り設計を再開できるようにする。対象は**SER11（原案の守）とSER05〜07の将来章接続、およびSER04済み部分を含む村住人増加の実装設計確定・必要な修正Issue起票まで**であり、mainセッション側で結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #354の残件、SER11原案の守、原案の座区画、SER05祭囃子/SER06鍛冶師/SER07歌姫の村接続、村NPCのpersistent role・巡回・対話追加、対応するending effects・save schema・content registryを変更するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装・正典変更へ進まず停止する。**

例外：既に完了したSER08/SER09/SER10/SER12の明確なbug修正で、残件設計の意味を変えないものは別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #354へ確定コメントがある
- SER11とSER05〜07について、何が既に正典確定で、何が実装設計として決めるべきかが分かれている
- K5で確定済みの「原案の座区画へ王が村同行する」正典を再審議していない
- 村NPCの共有一意性、persistent lifecycle、巡回route、対話gate、結末effect、chapter planned状態、multiplayer、save migrationが定義されている
- 変更が必要なら最初の修正Issueまたは実装Issueが起票されている。今は実装しない判断なら、その理由と将来章実装Issueへの接続方法が記録されている
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #354の残件は、正典解釈だけでなく最終章/後続章の結末効果、村の共有構造物、persistent NPC、save schema、content registry、multiplayerでの同一actor、canon traceability lintを跨ぐ。2026-12-19確定のx-high設計ゲート対象である。特にSER11は「拾う」結末後にだけ現れる村側の世界効果であり、単なる村人スポーン追加ではない。mainセッションや実装都合で先取りしない。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0109
   python3 scripts/handoff_graph.py brief HG-0309
   python3 scripts/handoff_graph.py brief HG-0310
   python3 scripts/handoff_graph.py brief HG-0322
   python3 scripts/handoff_graph.py brief HG-0325
   ```
4. GitHub Issues / PRs
   ```bash
   gh issue view 354 --comments
   gh issue view 465 --comments
   gh issue view 346 --comments
   gh issue view 366 --comments
   gh issue view 368 --comments
   gh issue view 370 --comments
   gh pr view 367 --comments
   gh pr view 369 --comments
   gh pr view 371 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue/PR本文とコメントを読む。
5. 正典・設計docs
   - `docs/52_lore_fragments.md` TX-VIL-SER04〜12
   - `docs/25_characters.md` §2.2〜§2.6・§5
   - `docs/28_story_full_flow.md` §9〜§10
   - `docs/34_chapter_plots/06_final_seat.md` §4・§6・§7・K5
   - `docs/23_discard_grammar.md` §3.3・§11
   - `docs/32_system_specs.md` §6
   - `docs/30_adr/0004_story_state_model.md`
   - `docs/30_adr/0007_save_state_sync.md`
6. 実装・検証
   - `mod/src/main/java/com/understory/village/VillagerDialogueService.java`
   - `mod/src/main/java/com/understory/village/VillageNpcService.java`
   - `mod/src/main/java/com/understory/village/VillageDailyLifeService.java`
   - `mod/src/main/java/com/understory/village/VillagerReactionService.java`
   - `mod/src/main/java/com/understory/village/EdgeResidentVisitService.java`
   - `mod/src/main/java/com/understory/village/LighthouseKeeperService.java`
   - `mod/src/main/java/com/understory/persistence/PersistentEntityLifecycleService.java`
   - `mod/src/main/java/com/understory/chapter/effect/EndingEffectRegistry.java`
   - `mod/src/main/java/com/understory/chapter/effect/EndingEffectService.java`
   - `mod/src/main/java/com/understory/chapter/effect/handlers/LighthouseKeeperMoveEffectHandler.java`
   - `mod/src/main/java/com/understory/chapter/effect/handlers/RescuerMoveEffectHandler.java`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter01_moon_forest.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter02_unread_harbor.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter03_unheld_square.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter04_unchosen_mine.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/chapter05_unsung_tower.json`
   - `mod/src/main/resources/data/understory/understory_content/chapters/final_seat.json`
   - `mod/src/main/java/com/understory/verify/Vs50VillagerReactionVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs22VillageCoreVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs36SaveSchemaVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs37RestartPersistenceVerification.java`
7. このTODOがmainへ入った後の状態を起点にする。

## 1. 正典と現行実装

### 1.1 Issue #354の現在の切り分け

- SER08（縁の民訪問客）はIssue #366 / PR #367で完了済み
- SER09（名を持たない住人）はIssue #368 / PR #369で完了済み
- SER10（着弾物への反応定型）はIssue #359/#360で完了済み
- SER12（捨て場の番人）はIssue #370 / PR #371で完了済み
- SER04（灯台守）はchapter02の救出・手紙屋接続として既に実装済み
- 残る主列はSER11（原案の守）と、SER05祭囃子/SER06鍛冶師/SER07歌姫の将来章接続である

つまりIssue #354本文の起票時スコープをそのまま現在の未完成量と読んではいけない。x-highは現在mainを正として再棚卸しから始める。

### 1.2 正典に確定している部分

- TX-VIL-SER04〜12の実文はdocs/52へ登録済み
- SER11は「拾う」結末後だけ、落慮王＝原案の守として村へ出る
- K5は承認済みで、拾い上げられた原案は村の「原案の座」区画へ安置され、王も村へ移ってその区画を守る。座の書庫自体は最深部に開いたまま残る
- 「原案の座」区画と終章環礁名が同じ名前なのは意図的である
- 祭囃子・鍛冶師・歌姫は各章の救出対象であり、救出後に村側の日常セリフを持つ
- 村の住人構成は共有の世界状態であり、playerごとに別の王や救出住人を増やすものではない

### 1.3 正典/設計で未確定または実装設計が必要な部分

- 原案の座区画を村のどこへどう作るか。構造物・区画・配置ID・post/anchorの正本は未実装
- 原案そのものをitem/entity/block/展示物のどれとして安置するか
- 原案の守を新roleで固定NPCにするか、既存のpersistent村民枠へ統合するか
- 王の外見をバニラVillagerで済ませるか、専用entity/modelが必要か
- 「座の書庫は開いたまま」と村の原案の座の関係を、移動・写し・入口なしの別物としてどう表現するか
- SER05〜07を各章のどのeffect typeで村へ接続するか。既存 `rescuer_move` / `lighthouse_keeper_move` 系を一般化するか、章ごとの専用handlerにするか
- chapter03/04/05とfinal_seatがplannedの間に、planned章用のeffect宣言や村側schemaを先に作るか

### 1.4 現行実装

- `VillagerDialogueService` はroleごとの初回行・rotation・物語反応gateの正本。正典本文は改変せず引用し、canon traceability lintが行単位で突合する
- `VillageNpcService` は固定NPCをplacement idで冪等に再構成し、hidden chunkや重複bodyをpersistent lifecycleで処理する
- `VillageDailyLifeService` はroleごとの巡回routeを持ち、村の固定NPCだけを対象にする
- `LighthouseKeeperService` はchapter02のeffectから船尾の身体を村の手紙屋へ移す。effect stateで開放やセレモニー済みを保存する
- `EndingEffectService` はchapter recordへ保存されたeffect stateを依存順にreconcileし、legacy migrationとrepairも持つ
- 既存 `rescuer_move` effectはchapter JSONへ`rescuer`/`destination` configがあるが、handler本体は月見翁と農園へhardcodeされ、effect idも固定の`rescuer_move`を見る。SER05〜07へそのまま再使用はできず、一般化するならconfigとeffect id解釈を設計する必要がある
- `lighthouse_keeper_move` はhidden entityを強制的にENTITY_TICKINGまで読み込んでから移す。SER11でも同じ手段を使うか、座/村の限定探索へ寄せるかは性能と保存意味の両面で比較が要る
- chapter03/04/05とfinal_seatはproductionでは `implementation_status: planned` で、boss/ending実装はまだない
- SER08/SER09/SER12は固定または0〜1稀滞在のroleとして実装済みで、SER10は対話ではなく村イベント反応である
- canon traceability lintではSER05〜07が「将来章スコープ」、SER11が「原案の守の村出現スポーン未実装（Issue #354で追跡）」のknown gapとして登録済み。正典本文が無いのではなく、実装接続がまだない状態である

## 2. 目的

Issue #354の残件を、実装や正典修正へ移せる精度まで確定する。対象は次の6つ。

1. SER11原案の守のスポーン/配置/外見/対話/巡回を決める
2. 原案の座区画と安置された原案の表現を決める
3. 「拾う」結末effectから村への反映手順と冪等性を決める
4. SER05〜07の将来章接続を、章ごとの実装Issueへ渡せる形で決める
5. 村の共有一意性・hidden chunk・multiplayer・save migration・canon lintの扱いを決める
6. 必要な修正Issueを起票し、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 第一候補は「SER11を最終章のending effectとして原案の座区画・安置原案・原案の守を同時に作る」
- SER05〜07は各章の救出effectへ接続し、chapter03/04/05がplannedの間は実装を先行せず、将来章実装Issueへ渡す接続仕様だけを確定する
- 原案の守は村の共有actorなので、player個数や選択を見たplayerごとに増やさず、persistent fixed NPCとして一意にする
- 原案は普通の拾得物としてplayer inventoryへ入る物ではなく、村の区画へ安置される世界内の象徴として扱う候補。ただし最終拾得物としての拾得/納品/展示意味をどう分けるかは未決

## 3. 現時点で確定している前提（壊さない骨格）

- K5は承認済み。村の「原案の座」区画へ原案と王が行くことを再審議しない
- 座の書庫は最深部に開いたまま残る
- SER11は「拾う」結末後だけ出る。他の結末や未クリアworldへ出さない
- TX-VIL-SER11の4行は正典本文を改変せず使う
- 村の住人は共有の世界actorであり、playerごとの個別層分身にしない
- SER05〜07は救出対象の章がplannedなので、現在の垂直スライスで無理に実体を出さない
- 既存のSER08/SER09/SER10/SER12完了済み実装を巻き戻さない

## 4. x-highで必ず詰める未決論点

1. 原案の座区画は村のどこへ置くか。新規構造、既存区画の拡張、座への入口/写し、どの程度の景観実装が必要か
2. 安置された原案はitem entity、block、展示物、専用salvage object、家具/構造の一部のどれか
3. 「開かれた原案」が最終拾得物でもある正典と、村へ安置される世界効果をどう両立するか
4. 原案の守はVillagerで十分か。専用entity/model/skinが必要か。Villagerなら職業・取引を無効化する既存方式で足りるか
5. 原案の守のrole名、placement id、unique key、検証tagをどう命名するか
6. 原案の守は固定NPCか0〜1稀滞在か。K5の「そこで守る」を固定常駐と読むか
7. 巡回routeは原案の座区画内だけか、書庫/村の他地点へ出るか。SER11の「座の書庫は開けてある」という台詞と巡回範囲をどう整合するか
8. 対話の初回行・rotation・物語反応gateはどう分けるか。現行正典4行のどれをfirstLineへするか
9. ノミとの関係行（「ノミは、よくここに来る」）を常時rotationへ入れてよいか。ノミ同行が常時なので特別gateは要るか
10. 「拾う」選択のbinderとwitnessがいるmultiplayerで、誰にどう出すか。actorは共有1人だが、安置イベントや村報は個別/共有どちらで見せるか。綴っていない者・offlineだった者・後発加入者にも同じ村actorが見える以上、初回説明を個人の未体験へどう分けるか
11. 最終章の結末effect typeを新設するか、既存の`rescuer_move`/`lighthouse_keeper_move`的な移動effectを一般化するか
12. 王は座から村へ「移動」するのか、結末世界効果として村へ「出現」するのか。座のbodyを回収する物語とpersistent lifecycleをどう対応づけるか
13. 安置原案と王が同じ場所にあることを、ひとつのeffectで原子性を持たせるか、依存する複数effectへ分けるか
14. hidden chunkに村や座がある場合のdeferred処理とrepairをどうするか
15. legacy saveで最終章をクリア済みだが原案の座が未生成なworldを、どうmigration/reconcileするか
16. 結末選択をやり直せない正典なら、誤って生成した原案の守をrollbackする必要があるか。検証用rollbackと本番save修復を分けるか
17. SER05祭囃子・SER06鍛冶師・SER07歌姫は、それぞれ村のどこへ居場所を持つか。祭り場・拾得鍛錬の名人の居場所・鐘/歌の場所と既存村構造の関係はどうか
18. SER05〜07を各章の救出effectへ入れる場合、`rescuer_move`系を章横断で一般化するか、個別handlerにするか。一般化するならhardcode済みのrole/anchor/effect idをconfig駆動へ移し、既存chapter01のmigrationと挙動保存をどう証明するか
19. chapter03/04/05がplannedの間に、effect宣言だけをchapter JSONへ入れるべきか。load failや planned章のschema lintをどう扱うか
20. SER05〜07の実装を将来章Issueへ渡す粒度。村人設計だけ先に確定し、構造物や章実装は各章Issueへ残すか
21. canon traceability lintでSER11/SER05〜07をknown gapから外すタイミング。実装前に正典行を用意しても未実装扱いになる現行lintとどう整合するか
22. SER10の反応対象へ原案の守や救出住人を含めるか。役割の重い住人は反応定型の候補から外す既存例外をどう拡張するか
23. 村の安全性や人口上限を変えるか。全住人が揃う最大の村に向けて、巡回負荷・entity数・描画負荷をどう制御するか
24. 実装を最終章まで待つか、村側の配置/schemaだけ先に作るか。先に作る場合のunfinished表示をプレイヤーへ見せない方法は何か
25. 「原案の座」区画と終章環礁名の意図的同名を、ID/翻訳key/地図表示で混乱させない命名規則は何か

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #354の残り結論材料を作る
- [ ] 完了済みSER08/SER09/SER10/SER12と、現行接続済みSER04を再実装対象から外す
- [ ] SER11について、原案の座区画・安置原案・原案の守・結末effect・persistent lifecycle・save migration・multiplayerの設計を書く
- [ ] SER05〜07について、将来章実装Issueへ渡す接続仕様を書く。chapter03/04/05を今すぐ実装しない理由も書く
- [ ] ユーザー判断が要る場合は、推奨案つきの決定材料をIssue #354へ提示する。既にK5で確定済みの部分は再審議せず、実装設計だけを問う
- [ ] docs/25/28/34/52のどこをどう整合させるか決める。正典docsを直接改訂する場合は、明確化か意味変更かを区別する
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #354または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 修正が必要なら最初の修正Issueまたは実装Issueを起票する。チケットレビューを最低3回行い、3回目でもクリティカルでなければ実装へ進める運用を明記する。今は実装しない判断ならその理由をIssue #354へ書く
- [ ] Issue #354へ確定コメントを残す。何が確定し、何を将来章へ残したか、次のIssueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。必要ならHG-0109/HG-0309/HG-0322へ参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_content_definitions.py check
  python3 scripts/check_content_definitions.py selftest
  python3 scripts/check_canon_traceability.py check
  python3 scripts/check_save_schema.py check
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- main/通常エージェントが結論を先取りしない
- 既に完了したSER08/SER09/SER10/SER12を再設計しない
- K5の村同行を再審議しない
- chapter03/04/05やfinal_seatの章本体実装をこのTODOで始めない
- 村の共有actorをplayer個別層へ複製しない
- 正典セリフを実装都合で改変しない
- 対話ローテーションとSER10の村イベント反応を混同しない
- planned章のeffect宣言をruntimeに誤って発火させない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR

## 7. 検証と品質基準

設計だけなら全件回帰は不要。ただしcontent schema/docs参照/lintへ触れた場合は対応lintを必須とする。chapter JSON、effect registry、保存schema、runtime game logicへ踏み込む場合は設計TODOの範囲外なので停止し、実装Issue側で全件通常/再起動回帰を必須にする。

レビューは少なくとも次の観点で1巡ずつ見る。

1. Issue #354本文と現在mainの差（D246型の起票時症状固定を避ける）
2. K5確定済み部分と実装設計の分離
3. 原案の座区画と座の書庫の関係
4. 安置原案と王の同一性/同所配置
5. multiplayerの共有一意性とbinder/witness差
6. hidden chunk・persistent lifecycle・deferred/repair
7. chapter03/04/05/final_seatがplannedであること
8. canon traceability lintのknown gap運用
9. 面白さ（結末選択が村の未来へ返るか）

## 8. 成果物

完了時に少なくとも次があること。

1. SER11とSER05〜07の村接続設計を確定したdocs更新または設計正本
2. 必要な修正Issueまたは今は実装しない理由
3. Issue #354の確定コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #354の残件、SER11原案の守、原案の座区画、SER05〜07の村接続、関連するending effects・save schema・content registryを変更しない。明確なbugや検証flakeは、意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
