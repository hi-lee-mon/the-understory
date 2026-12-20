# x-high TODO — Issue #289 予告頁マルチ選択の正典整合

> このファイル1つを起点に、ローカルのx-highセッションがIssue #289の正典確認を再開できるようにする。対象は**選択入力の層と正典表現の確定・必要な修正Issue起票まで**であり、mainセッション側で結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #289の予告頁選択入力、N-ECO-901の層帰属、forecast cacheの保存場所、multiplayer時の対象一致/個別派生、docs/48/01・docs/40・docs/32/38の正典表現を変更するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装・正典変更へ進まず停止する。**

例外：forecastの明確なbug、cache invalidationの誤り、検証flakeなど、層帰属の意味を変えない修正は別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #289へ確定コメントがある
- 個別派生・全員一律・混合案の比較があり、推奨だけでなく採用案がユーザー承認または明示的な委任へ沿って確定している
- docs/48/01、docs/40、docs/32/38、ADR/承認記録のどこをどう整合させるかが書かれている
- 予告頁と没腐コンパスが同じN-ECO-901をどう使うか、measurement/privacy、save migration、multiplayer検証への影響が書かれている
- 変更が必要なら最初の修正Issueまたは実装Issueが起票されている。変更不要なら、その理由と既存実装/検証で十分な根拠が記録されている
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #289は正典解釈・multiplayerの層帰属・save schema・measurement/privacy・今後の没腐コンパスを跨ぐ。2026-12-19確定のx-high設計ゲート対象である。現行実装は個別派生だが、これはHG-0108での暫定優先であり、docs/48/01の「全員に同じ対象が指される」を廃した確定ではない。ユーザー判断が要る正典変更をmainセッションや実装都合で先取りしない。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0108
   python3 scripts/handoff_graph.py brief HG-0202
   python3 scripts/handoff_graph.py brief HG-0350
   ```
4. GitHub Issues
   ```bash
   gh issue view 289 --comments
   gh issue view 347 --comments
   gh issue view 459 --comments
   gh issue view 286 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。
5. 正典・設計docs
   - `docs/48_fusion_elements/01_episode_production.md` §2.3/§2.6（Y-3/Y-12）
   - `docs/40_vertical_slice_plan.md` §4.7（12-U2-Q2）と予告頁行
   - `docs/38_numeric_tables/04_mobs_economy.md` §4.3/§4.4（N-ECO-901、multiplayer経済）
   - `docs/32_system_specs.md` §6（個別層/共有層）
   - `docs/45_nonverbal_guidance/01_system_grammar.md` の没腐コンパス行
   - `docs/30_adr/` の層帰属・save関連ADR
6. 実装・検証
   - `mod/src/main/java/com/understory/chapter/ChapterForecastService.java`
   - `mod/src/main/java/com/understory/chapter/ChapterEndingService.java`
   - `mod/src/main/java/com/understory/attachment/PlayerChapterStates.java`
   - `mod/src/main/java/com/understory/verify/Vs46ChapterForecastVerification.java`
   - measurement/privacy関連は `work/measurement/event_contract.json`、`work/measurement/event_classification.json`、`scripts/check_payload_privacy.py`、必要なら`MeasurementGameplayService`
7. `work/todo/xhigh_forecast_page_canon_347.md` — #347の発行章/対象章問題と混ぜないための境界確認
8. このTODOがmainへ入った後の状態を起点にする。

## 1. 正典の矛盾と現行実装

### 1.1 docs/48/01に見える表現

Y-12には「各プレイヤーに自分のノミが随伴し、自分の拾得図鑑に予告頁が綴じられる」とある一方、「選択入力の淀み指標は共有層の章進行状態を見るため、全員に同じ対象が指される」とある。配信・鑑賞の一体感を重視する文脈で書かれている。

### 1.2 docs/40と12-U2-Q2に見える表現

docs/40 §4.7には「予告頁選択・淀み指標 N-ECO-901 の参照入力は個別層側の派生レジストリ（共有入力は共有層を参照のみ）」とあり、Issue #289本文ではこれがより明示的な承認として扱われている。

### 1.3 N-ECO-901そのものの意味

N-ECO-901は「未取得断片数＋未拾得の章固有素材見込み数」の合算で淀みを測る。章完了は共有層だが、断片取得と素材消費は個人差を持ちうる。したがって「共有層の章進行状態だけを見る」だけでは、文言どおりの未消化度を計算できない可能性がある。x-highはこの概念矛盾を曖昧にしない。

### 1.4 現行実装

- `ChapterForecastService` はplayerごとに`scoreCandidates`を計算する
- 未取得断片はplayerの`acquiredLoreIds`から数える
- 素材sourceはplayerごとの開封/消費状態を見る
- 章完了だけ`ChapterProgressData`の共有層を見る
- 結果は`PlayerChapterStates` rootの`forecastTarget`/`forecastFingerprint`へ個別cacheされる
- 章をクリアした個人側には、同じ計算結果が`ChapterState.forecastTarget`としてその章のレジストリ表示へ写される。root cacheは今の再計算cache、章側targetは当時の記録であり、役割が違う
- `preview_deliveries`も個人`ChapterState`内へ保存される。binderだけでなくwitnessにも個別recordが作られ、各recipientへ交付処理が走りうる
- `VS-46`は「取得断片が違うplayer A/Bでforecast結果が個別に分かれる」ことを明示期待する

つまり現行実装は個別層派生である。ただしこれはHG-0108当時の暫定優先であり、正典矛盾を解消した確定ではない。

## 2. 目的

Issue #289を、実装や正典修正へ移せる精度まで確定する。対象は次の5つ。

1. 予告頁の選択入力を個別派生・全員一律・混合のどれにするか決める
2. 「参照入力」「算出結果」「交付済み頁」「方角cue」「cache」の層を分けて定義する
3. docs/48/01、docs/40、docs/32/38の表現をどう整合させるか決める
4. 没腐コンパス、measurement/privacy、save migration、multiplayer検証への影響を決める
5. 必要な修正Issueを起票し、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 第一候補は個別層派生。N-ECO-901が個人の未取得断片と未拾得素材を見る以上、個人の探索履歴を反映する方が自然で、一人一ノミ・個別図鑑構造とも合う
- 章完了は共有層参照のままでよい可能性がある。他人が章をクリアすれば自分の予告対象から外れるのは、世界の救出が共有層だから自然と読める
- 全員一律には配信の一体感があるが、「共有層の章進行状態を見る」だけでは未取得断片/素材を計算できないため、全員一律を選ぶなら計算入力の再定義が必要である
- 混合案として、対象選択は個別・交付タイミングやcueだけ共有、またはparty内最大値/代表者入力へ寄せる案も比較する。ただし複雑さが正典の簡潔さを壊さないか注意する
- docs/48/01の表現修正で済む可能性がある一方、ユーザーが全員一律の体験を重視するなら実装と検証の変更が必要である

## 3. 現時点で確定している前提（壊さない骨格）

- 予告頁は各自の拾得図鑑へ綴じられる
- 各プレイヤーに自分のノミが随伴する
- 語りは方角のみで、距離や対象名を言明しない
- N-ECO-901は予告頁と没腐コンパスで共有する指標である
- 章完了・村発展・住人救出は共有層である
- 拾得図鑑・手記・個人収集・個人没腐度は個別層である。宝箱や通常モブ分配も全員分の個別層であり、N-ECO-808は素材拾得量が人数に非依存であることを明記する
- 「同じ対象」と「同じ方角」は別物である。対象が同じでも、方角cueはtarget reef中心と各player位置から計算されるため、画面に出る向きはplayerごとにずれうる
- 現行実装の個別派生は暫定であり、正典確認の結論によっては変更されうる
- #347の発行章/対象章/canon_id帰属は別問題であり、本TODOで確定しない

## 4. x-highで必ず詰める未決論点

1. docs/48/01の「選択入力の淀み指標は共有層の章進行状態を見る」は、章完了だけを指すのか、未取得断片/素材まで共有入力と読むのか
2. 12-U2-Q2の「個別層側の派生レジストリ」は、計算結果だけ個別なのか、参照入力も個別なのか。共有入力は共有層を参照のみという括弧をどこまで厳密に読むか
3. N-ECO-901の「未取得断片数＋未拾得素材見込み数」を全員一律で計算するなら、誰の未取得・未拾得を使うのか。ワールド合算、最大、最小、代表者、章綴じ手、全員の共通未取得、どれが正典に近いか
4. 個別派生でプレイヤーごとに別方角を指すとき、配信の一体感とパーティ内の相談をどう保つか
5. 全員一律で探索済みプレイヤーへ未探索プレイヤーの淀みを指すとき、個人の読み残し体験をどう保つか
6. 章完了が共有層である以上、個別派生でも他人のクリアで自分の予告対象が変わる。この混在は正典として自然か
7. 予告頁交付そのものは個別層だが、対象共有とどう違うか。頁が同じでも各自の図鑑へ入ることを「対象共有」と呼ぶ境界を定義する
8. 没腐コンパスも同じ指標を使うなら、プレイヤーごとに別方角を指してよいか。装置の信頼性・世界内一貫性は損なわれないか
9. measurementはforecast targetやpreview deliveryを記録するか。個別targetはpersonal dataなのでbroadcast/shared集計へ漏らさない必要があるか
10. 全員一律へ変える場合、現行`PlayerChapterStates` rootのforecast cacheは残すか、共有world dataへ移すか、cacheだけplayerへ残すか
11. save migration。既存の個別forecast cacheとpreview deliveryをどう読み、schema versionを上げる必要があるか
12. VS-46の「A/Bで分かれる」期待をどう変えるか。個別派生維持なら現行テストを正典確認済みとして stronger にするか
13. 読み返し頁の文言は交付時写しなので、後から方針変更しても既存頁は変えないべきか。再計算対象と過去頁の互換を分けるか
14. オフライン/途中参加プレイヤーの扱い。個別派生では初回計算、全員一律では既存party targetへ追随するか
15. binder/witnessの役割差。現行は各recipientへ個別に交付処理が走る。全員一律ならbinder入力・witness入力・party共通入力のどれで1つに決めるか。witnessがすでに対象章を探索済みでも同じ頁を受け取るか
16. root cacheと章別registry targetの層。全員一律へ変える場合、root cacheだけ共有化するのか、章別記録をどうするのか。個別派生維持でもcache/記録の意味をdocsへ明確化するか
17. 同値 tie-breakの章番号昇順は共有/個別で同じか
18. content reloadでfingerprintが変わる運用は、共有正本でも必要か
19. 混合案（対象は個別、環境cueだけ共有／対象は共有、再読と素材進捗は個別）を採る利得と複雑さは何か
20. 「配信の一体感」と「自分の読み残しへ滲む」のどちらが主題により強いか。ユーザーへ提示する材料をどう表にするか
21. #347の結論がcanon_idや発行章依存文を変える場合、本選択と依存するか。少なくとも保存・delivery・検証の接点を書く
22. 「個別派生を正式採用」「全員一律へ変更」「混合案」「現状維持＋docs明確化」の少なくとも4案を比較する。最終推奨はx-highで決める

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #289の結論材料を作る
- [ ] 選択肢比較、推奨案、参照入力/算出結果/交付/cacheの層、N-ECO-901の再定義要否、没腐コンパス、measurement/privacy、save migration、multiplayer検証を書く
- [ ] ユーザー判断が要る場合は、推奨案つきの決定材料をIssue #289へ提示する。ユーザーがすでに「推奨案で進めてよい」と明示している範囲なら、その委任を証拠として記録する
- [ ] docs/48/01・docs/40・docs/32/38のどこをどう整合させるか決める。正典docsを直接改訂する場合は、明確化か意味変更かを区別する
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #289または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 修正が必要なら最初の修正Issueまたは実装Issueを起票する。チケットレビューを最低2回行う。変更不要ならその理由をIssue #289へ書く
- [ ] Issue #289へ確定コメントを残す。何が確定し、何を対象外へ残したか、次のIssueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。必要ならHG-0108/HG-0202へ参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_content_definitions.py check
  python3 scripts/check_content_definitions.py selftest
  python3 scripts/check_canon_traceability.py
  python3 scripts/check_payload_privacy.py check
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- main/通常エージェントが結論を先取りしない
- 現行実装が個別派生だから「もう決まっている」と扱わない
- docs/48/01を実装都合だけで書き換えない
- 全員一律を選ぶ場合に、未取得断片/素材を誰の状態で計算するか曖昧なままにしない
- 個別targetやpreview deliveryをshared broadcastやmeasurement集計へ漏らさない
- #347のcanon_id帰属を勝手に確定しない
- 既存saveのforecast/preview状態をmigrationなしで捨てない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR

## 7. 検証と品質基準

設計だけなら全件回帰は不要。ただしcontent schema/docs参照/lintへ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込む場合は設計TODOの範囲外なので停止し、実装Issue側で全件通常/再起動回帰を必須にする。

レビューは少なくとも次の観点で1巡ずつ見る。

1. docs/48/01と12-U2-Q2/docs/40の文意
2. N-ECO-901の入力が本質的に個別か共有か
3. multiplayerの配信一体感と個人の読み残し体験（対象と方角ベクトルを分けて見る）
4. 没腐コンパス共通指標
5. save schemaと既存cache/preview migration
6. measurement/privacy
7. VS-46と将来のmultiplayer検証
8. #347との境界
9. 面白さ（次へ行く気配を誰の物語として感じるか）

## 8. 成果物

完了時に少なくとも次があること。

1. 選択入力の層と正典表現の結論を持つdocs更新または設計正本
2. 必要な修正Issueまたは変更不要の根拠
3. Issue #289の確定コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #289の選択入力層、forecast cacheの保存場所、multiplayer時の対象一致/個別派生、N-ECO-901の正典表現を変更しない。明確なbugや検証flakeは、意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
