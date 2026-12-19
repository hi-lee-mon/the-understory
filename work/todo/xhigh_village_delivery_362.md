# x-high TODO — Issue #362 TX-VIL-LET04 村宛48h配達の設計完成

> このファイル1つを起点に、ローカルのx-highセッションがIssue #362の設計を再開できるようにする。対象は**設計完成・実装Issue起票まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #362の村宛48h配達実装へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**停止中は次のどちらかだけを行ってよい。

1. x-high設計セッションへこのTODOを渡して設計を完成させる
2. ユーザーへ「x-high設計未完のため実装へ進めない」と報告する

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #362へ設計完了コメントがある
- 設計正本docsが、発火条件・保存schema・multiplayer受取・時間計測・音/蓋/Toast/SER10統合・検証方法・実装分割を持つ
- 正典docs/ADRとの整合が取れている
- 最初の実装Issueが起票され、チケットレビュー済みである
- handoff nodeが更新され、generate/check/selftestが通っている

このゲートは「設計前に実装へ進んで手戻りする」ことを防ぐ運用停止線であり、ビルド失敗ではない。実装エージェントが勝手に緩めない。例外はユーザー明示指示だけ。

## 0.1 なぜx-highへ渡すのか

村宛48h配達は、共同箱という帰還装置へ新しい公共配送機能を足す新規システムである。shared save schema、現実時間48時間の意味、offline進行、multiplayerでの受取一意性、正典の村発展度、音/演出/Toast/SER10、開封UI、measurement/privacyを同時に決める必要がある。局所実装から始めると、共同箱を個人ポスト化したり、共有1件を複数人が受け取れたり、正典の「実用報酬ループにしない」を壊したりしやすい。2026-12-19確定のx-high設計ゲート対象である。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0310
   python3 scripts/handoff_graph.py brief HG-0309
   python3 scripts/handoff_graph.py brief HG-0323
   python3 scripts/handoff_graph.py brief HG-0322
   python3 scripts/handoff_graph.py brief HG-0325
   python3 scripts/handoff_graph.py brief HG-0205
   ```
4. GitHub Issues
   ```bash
   gh issue view 362 --comments
   gh issue view 360 --comments
   gh issue view 359 --comments
   gh issue view 354 --comments
   gh issue view 432 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 正典
   - `docs/23_discard_grammar.md` §3.2・§3.3・§7・§9（特に共同箱・届きもの・SER10発火範囲・multiplayer帰属）
   - `docs/38_numeric_tables/04_mobs_economy.md` §3.2 N-ECO-404〜410・N-ECO-805
   - `docs/40_vertical_slice_plan.md` §7「村の発展体系の全量」行（48h/1件運用が垂直スライス外だった経緯）
   - `docs/51_chapter_boards/village.md` BD-VL-081・B-VL-02・B-VL-TX-09・TX-VIL-LET04行
   - `docs/52_lore_fragments.md` TX-VIL-LET04・TX-VIL-SER10
   - `docs/18_ui_ux_detail.md` §2.5.1（届きもの着弾型のToast小通知と物は常設）
   - `docs/19_audio_direction.md` `world.mailboat.creak`・`world.bin.arrive`・`world.bin.lid` の行
   - `docs/70_streaming_detail/clip_moments.md` CM-VL-03
   - `docs/32_system_specs.md` §6（multiplayerの層）
   - `docs/30_adr/0004_story_state_model.md`
   - `docs/30_adr/0007_save_state_sync.md`
   - `docs/30_adr/0008_multiplayer.md`
6. 現行実装
   - `mod/src/main/java/com/understory/village/VillageCommonDiscardService.java`
   - `mod/src/main/java/com/understory/village/VillageCommonDiscardData.java`
   - `mod/src/main/java/com/understory/trashbin/VillageCommonBinBlock.java`
   - `mod/src/main/java/com/understory/village/VillagerReactionService.java`
   - `mod/src/main/java/com/understory/village/VillagerReactionEvent.java`
   - `mod/src/main/java/com/understory/village/VillageProgressData.java`
   - `mod/src/main/java/com/understory/world/SharedWorldStateData.java`
   - `mod/src/main/java/com/understory/letter/LetterReplyService.java`
   - `mod/src/main/java/com/understory/letter/LetterReplyData.java`
   - `mod/src/main/java/com/understory/trashbin/L1TrashBinBlockEntity.java`
   - `mod/src/main/java/com/understory/trashbin/L1TrashBinMenu.java`
   - `mod/src/main/java/com/understory/sound/UnderstorySoundEvents.java`
   - `mod/src/main/resources/assets/understory/sounds.json`
   - `scripts/generate_audio_assets.py`
   - `scripts/check_audio_assets.py`
   - `mod/src/main/java/com/understory/verify/Vs51CommonBinDiscardVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs50VillagerReactionVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs58LetterReplyVerification.java`

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-village-delivery-362-design`
- mainの最新から作る。実装ブランチは作らない。
- このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、設計完了時の状態と証拠だけを更新し、設計本文はTODOへ長文複写しない。

## 2. 目的

Issue #362の設計を、実装へ移せる精度まで完成させる。対象は次の5つ。

1. 「村成立後・共同箱設置済み」を満たす正確な発火条件と、48時間ごと1件の時間意味を決める
2. 村宛届きものをshared worldで一意に保存・着弾・受取できる形にする
3. TX-VIL-LET04定型3件を開封できる読み物としてプレイヤーへ見せる器を決める
4. `world.mailboat.creak`→`world.bin.arrive`＋`world.bin.lid`、蓋演出、Toast小通知、SER10反応を既存機構へ矛盾なく接続する
5. 実装Issue分割と最初の実装Issueを作り、main/通常エージェントが実装できる状態にする

## 3. 現時点で確定している前提（設計の壊さない骨格）

- TX-VIL-LET04の実文は3件だけ。勝手に増やさない
  1. `村宛、宛名なし——小さな種の包み。『拾い人へ』の添え書きつき。`
  2. `『共同箱さま。いつも開けてくれてありがとう』——灯りの届きもの。`
  3. `あて先『拾い人の村』——中身は、誰かの捨てた道具の束。`
- 村宛の届きものは共同箱へ集まる。個人のL1ポストへ送る設計にしない
- 「誰が受け取るか」のやり取りはmultiplayerの面白さの核。共有層1件として二重受取りさせない
- 返礼は物語・関係性の報酬中心で、実用報酬ループにしない。祭りの食や記念品級も効率周回の報酬へしない
- 誤配（N-ECO-407）や住人便（N-ECO-404/405）と混線させない。本Issueの村宛配達は別系統
- SER10は正典5定型を改変しない。村宛着弾ではBD-VL-081の例どおり「デカいのが届いたぞ」等の既存定型へ接続する
- `world.mailboat.creak` は正典にあるが現行実装・`sounds.json`には無い。追加するなら生成audio台帳とライセンス/manifestへ載せる必要がある
- 共同箱は現在、素手で使うと帰還し、アイテム使用で共同の捨て場へ投入する。村宛着弾の開封操作を足すとき、この両方を壊さない
- 共同箱投入は公共再配置であり、個人投棄履歴・招待状・返礼へ入らない。この既存境界を変えない
- docs/40 §7で48h運用は垂直スライス外だった。いま実装へ進める場合も「スライス外だった理由」を踏まえ、過剰な村発展体系の全量実装へ広げない
- C2-07の返信配達はepoch millis注入で検証している。48h配達も同じく時間注入可能な設計が望ましいが、最終判断はx-highで行う

## 4. x-highで必ず詰める未決論点

次を現行main基準で深く詰める。Issue本文の受入条件をそのまま実装メモへ写すだけにしない。

1. 48時間は現実時間か、server稼働時間か、ワールドtickか。正典は「現実48時間」と明示するが、server停止・offline・長期未起動をどう扱うか
2. 48時間の起点。村成立時、共同箱設置時、前回着弾時、前回受取時のどれか
3. 村成立と共同箱設置の順序が逆な場合、成立済みフラグと箱の物理存在をどう判定するか。検証worldや古いsaveでfalseにならないか
4. 長期間開かなかった場合に1件だけ届くのか、最大1件へ圧縮されるのか。N-ECO-410の「48時間ごとに1件」をqueueとして貯めるか
5. 検証用の時間短縮方法。C2-07のepoch注入に倣うか、VERIFY property/tick加速を使うか。本番公開buildへ検証抜け道を残さない方法
6. 村宛届きものを何として保存するか。新しいSavedData、`VillageCommonDiscardData` schema v2、`VillageProgressData`拡張、別dataのどれが正しいか
7. 保存すべき最小情報。delivery id、variant、生成epoch、due epoch、状態、受取者、受取epoch、内容seed、アイテム実体の有無、unknown fields
8. 既存save向けmigrationが必要か。新規SavedDataなら不要に見えるが、着弾途中や設計変更時のunknown field保全をどうするか
9. 届きものは実アイテムか、開封UIだけの論理recordか、両方か。TX-VIL-LET04が「小さな種の包み」「灯りの届きもの」「道具の束」と書く以上、読み物だけでなく中身の物があるのか
10. 「開封できる書物/読み物として共同箱へ着弾させる」と「中身は種・灯り・道具の束」の整合。書物に同封物を表現するのか、書物＋実物を分けるのか
11. 村発展度による昇格「飾り素材→祭りの食→記念品級」を、現行の村発展度`villageLevel`または章完了台帳からどう決めるか。未実装の祭り/食体系へ先行依存しないか
12. 昇格してもTX-VIL-LET04定型3件のどれかを読める必要がある。内容昇格は実物だけにし、読み物定型は変えないのか
13. 受取の一意性。最初に開封した人、最初にアイテムを取った人、箱UIから出した人のどれを受取者とするか。複数人が同時開封した場合の競合解決
14. 誰でも受け取れるのか、村成立へ関与した人だけか。正典の「誰が受け取るかのやり取り」を狭めないか
15. 受取後の読み物を他プレイヤーが読めるか。共有記録として村報/図鑑へ残すか、一度取られたら終わりか
16. 共同箱がcontainerでない現状をどう扱うか。container化すると素手帰還・アイテム投入・破壊不可・privacy/hopper制御へ影響する
17. 着弾の気付き方。`world.mailboat.creak` の再生範囲、着弾までの遅延、箱の蓋の微かな動きと内部光の実装抽象。BlockState/entity/particles/client payloadのどれを使うか
18. `world.mailboat.creak` が未実装音である。生成方法、波形仕様、sounds.json、字幕、LICENSES-AUDIO、asset provenance manifestへの登録をどうするか
19. `world.bin.arrive` と `world.bin.lid` を既存どおり連続再生するだけでBD-VL-081を満たすか。mailboat接近→着弾の時間差を検証可能にするか
20. Toast小通知の実装器。vanilla advancement toastを使うのか、独自toastを作るのか、system chatで誤魔化さないか。着弾1回だけ・物は常設の正典をどう守るか
21. Toastを誰へ出すか。村にいる全員、箱の近傍、オンライン全員、発見済みプレイヤーのみか。privacyとmultiplayerの意味を決める
22. SER10のどのReactionKindを使うか。村宛届きものは大きさ不明なので「デカいのが届いたぞ」を常に使ってよいのか、variant/同封物に応じて分類するのか
23. 近傍住人がいない・chunk未loadの場合、反応を遅延/省略/記録するか。村の生活感と検証決定性を両立させるか
24. 着弾時に村chunkが未loadならどうするか。着弾をserver時間で確定し、次回load時に気配だけ再現するのか、実体生成を遅延するのか
25. 共同箱が破壊不可であることを利用してよいか。将来の移設や検証worldでの再配置を考える必要があるか
26. 実物が拾われず残る場合の景観上限。共同の捨て場や箱周辺へ実体を置くならR-60の展示集積を悪化させないか
27. measurementイベントを追加するか。正典26 M-IDやchapter02 hooksに無い村イベントを追加するとmeasurement catalog/privacy/aggregationのscopeが増える
28. payload privacy。村宛着弾は共有イベントだが、受取者や開封状態を誰へ送るか。PERSONAL/SHARED分類へ既存registryを使うか
29. 村報・図鑑・S2-07書物器との連携を本Issueへ入れるか。村宛配達を村報へ書くと#137/#173系へ依存するため、今回は連携点だけ残すか
30. 実装分割。音/開封UI/save/schedulerを1Issueにすると大きい。最初の実装Issueを「保存とscheduler」に絞るか、「読み物端到端」に絞るか
31. VS追加。既存VS-51を拡張するか新規VS-61以降を作るか。multiplayer一意性とrestartをどう検証するか
32. 検証でFakePlayer 2人をどう使うか。同時開封・片方受取後の他方不可・offline後着弾・再起動を実際に確認するか
33. 48hのdeterministic抽選。3件の選択をworld seed＋delivery indexにするか、server randomにするか。restartで振り直されないことが必須
34. 同じvariant連続を避けるか。正典は指定しないため、避ける設計が体験を良くするか、余計な規則か
35. 誤配や住人便と音・Toastが同時に起きた場合の優先順位。混線しないための音/通知channel設計
36. このIssueがdocs/40 §7の「スライス外」を覆す扱いになるのか。ユーザー承認なしで後工程実装として扱ってよいか、Issueへその整理を書くか

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #362の設計を行う
- [ ] 設計正本の置き場所を決める。推奨は章横断の村システム設計として docs/81_village_delivery_design.md（新設候補、現時点では未作成）とするか、既存docs/75へS2後続節として入れるかを比較して選ぶ
- [ ] 少なくとも発火条件、時間意味、保存schema、着弾record、開封/受取UI、multiplayer一意性、村発展度昇格、音/蓋/Toast/SER10、measurement/privacy、検証、実装分割を設計へ書く
- [ ] 正典引用を実ファイルで確認する。特にdocs/23 §7、docs/38/04 N-ECO-410、docs/51 BD-VL-081、docs/52 TX-VIL-LET04/SER10、docs/18 §2.5.1、docs/19の音行
- [ ] `world.mailboat.creak` の音asset設計では、生成元・台帳・字幕・ライセンス・provenance manifestまで確認する。実装はしない
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #362または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueを起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [ ] 必要なら後続Issue分割案もIssue #362コメントまたは設計正本へ書く
- [ ] Issue #362へ設計完了コメントを残す。何が確定し、何を対象外へ残したか、次の実装Issueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。番号は実行時点で未使用の次番を使い、HG-0310/HG-0309/HG-0323へも必要な参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_audio_assets.py check
  python3 scripts/check_audio_assets.py selftest
  python3 scripts/check_content_definitions.py selftest
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- 実装コードを書かない。最初の実装Issue起票までで止める
- 村宛配達を個人の返信配達と同じSavedDataへ無思考に混ぜない。個別/共有の意味が違う
- 誤配や住人便を同じIssueへ抱き合わせない
- 実用報酬ループ化しない。祭りの食・記念品級を効率周回の資源にしない
- TX-VIL-LET04の3件の実文を改変しない。増やさない
- SER10の5定型を改変しない
- 共同箱の帰還fallbackや共同の捨て場投入を壊す設計にしない
- 公開buildへ検証用の時間短縮抜け道を残さない
- 音生成アプリ本体を作らない。音asset生成は既存pipelineと将来Issueの範囲へ限定する
- Issue #137/#173/#174/#175やIssue #399の設計を横取りしない。必要な連携点だけを書く
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- #362以外の村発展体系全量（住人加入・施設解放プール・村報定期号など）へ広げない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただし音lintやcontent lintへ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. 正典適合
2. 個別/共有/他人不可視の情報境界
3. save/schema/migration
4. multiplayer同時受取
5. offline/restart/timezone
6. 音・蓋・Toast・SER10の体験連鎖
7. 開封UIと共同箱既存操作の共存
8. measurement/privacy
9. 実装分割と検証可能性
10. 面白さ（村が生活の場に見えるか、周回報酬化していないか）

## 8. 成果物

完了時に少なくとも次があること。

1. 設計正本docs
2. 最初の実装Issue
3. Issue #362の設計完了コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #362へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
