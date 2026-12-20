# x-high TODO — Issue #347 予告頁variantsの正典帰属確定

> このファイル1つを起点に、ローカルのx-highセッションがIssue #347の正典確認を再開できるようにする。対象は**正典帰属の確定・必要な修正Issue起票まで**であり、mainセッション側で結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #347の予告頁canon_id帰属、preview_pagesの章キー、docs/52のTX-ID配置、canon traceability lint照合方法を変更するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装・正典変更へ進まず停止する。**

例外：previewの表示bug、typo、検証flakeなど、帰属の意味を変えない修正は別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #347へ確定コメントがある
- 発行章・対象章・頁の器の用語が分かれ、TX-ID正本とpreview保存/選択キーが矛盾なく定義されている
- docs/52または新しい設計正本へ、少なくとも「正典帰属」「lint照合方法」「将来章追加時の採番/配置規則」が書かれている
- 変更が必要なら最初の修正Issueまたは実装Issueが起票されている。変更不要なら、その理由と既存lintで十分な根拠が記録されている
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #347は正典解釈・TX-ID taxonomy・content schema・traceability lint・今後の章量産を跨ぐ。2026-12-19確定のx-high設計ゲート対象である。HG-9001のIssue #10記録には「予告頁は発行章側正本」という統合時の記録がある一方、現在のpreview definitionは対象章ファイルへ正典文言を持ち、`PlayerChapterStates` も対象章keyで交付状態を保存する。機能上の差は小さいが、canon_idとlintの照合方法には直接効くため、通常実装の判断で片付けない。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0108
   python3 scripts/handoff_graph.py brief HG-0109
   python3 scripts/handoff_graph.py brief HG-0114
   python3 scripts/handoff_graph.py brief HG-0202
   ```
4. GitHub Issues
   ```bash
   gh issue view 347 --comments
   gh issue view 289 --comments
   gh issue view 343 --comments
   gh issue view 457 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。
5. 正典・設計docs
   - `docs/52_lore_fragments.md` §1.6、§2 TX-01-NOMI02、§10台帳、§11要承認、§12手渡し
   - `docs/48_fusion_elements/01_episode_production.md` の予告頁規格
   - `docs/18_ui_ux_detail.md` §3.1/§3.4/§4.1
   - `docs/38_numeric_tables/04_mobs_economy.md` のN-ECO-901関連
6. 実装・lint
   - `mod/src/main/resources/data/understory/understory_content/preview_pages/*.json`
   - `scripts/check_content_definitions.py` のpreview検査
   - `scripts/check_canon_traceability.py` のpreview variants検査
   - `mod/src/main/java/com/understory/attachment/PlayerChapterStates.java`
   - `mod/src/main/java/com/understory/chapter/ChapterEndingService.java` の`ensureForecastPage`と`previewFor`
   - `work/schema/canonical_text_contract.json`
   - `mod/src/main/java/com/understory/verify/Vs11SchemaVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs46ChapterForecastVerification.java`
7. このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、結論をmainセッションが先取りしないように注意する。

## 1. 現状のずれ

### 1.1 正典側に見える記述

- docs/52の予告頁・方角変種表は `TX-01-NOMI02` へ集約され、「→02/→03/→04」を持つ。表の注記には、→05はTX-02-NOMI02参照とある
- docs/52の各行では `TX-03-NOMI02` が「予告頁→04」、`TX-04-NOMI02` が「予告頁→05」、`TX-05-NOMI02` が「予告頁→終章」として書かれる
- HG-9001のIssue #10統合記録には「予告頁は発行章側正本」とある

### 1.2 実装側に見える形

- `preview_pages/*.json` は対象章ファイル名を持ち、`target_chapter` を持つ
- `chapter02_unread_harbor` と `chapter03_unheld_square` は `canonical_text_ids: ["TX-01-NOMI02"]`
- `chapter04_unchosen_mine` は `TX-03-NOMI02`
- `chapter05_unsung_tower` は `TX-04-NOMI02`
- `final_seat` は `TX-05-NOMI02`
- `PlayerChapterStates.PreviewDelivery` は対象章keyで `written` と `line` を保存する
- `ChapterEndingService.previewFor` には「preview definitionはtarget章側が正本——source chapterへ文言を複写しない」という実装コメントがある
- `work/schema/canonical_text_contract.json` はすでに `preview_shared_direction`（TX-01-NOMI02のtarget別方角variants）と `preview_target`（TX-03/04/05-NOMI02のtarget別本文）を分けている。意図した二軸設計なのか、実装都合でできた混在なのかを読み直す必要がある
- `Vs11SchemaVerification` はchapter04 previewが`TX-03-NOMI02`を持つことを期待する

### 1.3 混ぜてはいけない概念

- **発行章**：その予告を綴じる契機になった章。例：03クリアで04への予告を出すなら発行章は03
- **対象章**：予告が指す次の章。例：04への予告なら対象章は04
- **器・保存キー**：個人の図鑑へどの頁として綴じるか、どの対象の交付済み状態を持つか
- **canon_id正本**：その語り本文をdocs/52でどのTX-IDが権威として持つか

これらは同じ章番号を使うことがあっても、意味は同じではない。

### 1.4 挙動差がないと決めてはいけない具体例

target05は03・04クリア後に解禁される。02/03/04の攻略順は順不同なので、05への予告は02クリア・03クリア・04クリアのどれを最後に終えたかで発火しうる。docs/52は`TX-02-NOMI02`へ「→05（03・04もクリア済み）」を持ち、TX-01-NOMI02備考では→04/→05の実文正本を発行章側（TX-03/TX-04）と読める。一方、現行実装は対象章`chapter05_unsung_tower`のpreviewだけを引き、`TX-04-NOMI02`を使う。つまり「02を最後にクリアして05解禁」では、正典に見えるTX-02-NOMI02と実装のTX-04-NOMI02がずれうる。機能差なしと仮定せず、発行章依存の文が必要なケースとして必ず検証する。


## 2. 目的

Issue #347を、実装や正典修正へ移せる精度まで確定する。対象は次の5つ。

1. 発行章側正本か対象章側正本か、または二軸分離かを決める
2. `canonical_text_ids`・`target_chapter`・`PlayerChapterStates`のkeyがそれぞれ何を意味するかを定義する
3. docs/52の記述と実装コメント/検証のずれを、正典変更・実装変更・lint変更のどれで解消するか決める
4. Chapter 3〜5や今後の章追加で同じずれを再発させない採番・配置規則を決める
5. 必要な修正Issueを起票し、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 第一候補は二軸分離。語りのcanon_idは発行章側または発火契機側を正本とし、previewの配達・保存キーは対象章を正本とする
- ただしdocs/52は「TX-01-NOMI02の方角変種表へ→02/03/04を集約し、→05だけTX-02-NOMI02」と読める一方、後続のTX-03/04/05-NOMI02行は対象章に寄った見出しにも読める。表の文意を厳密に読み直す必要がある
- 現行の対象章keyは、同一対象へ複数の発行章から到達したときに重複綴じを避ける一面では合理的に見える。しかし発行章依存の正典文があるなら、最初に綴じた章以外の正典文を保存できない。canon_id taxonomyと保存意味を分けて評価する必要がある
- 「機能差がない」を理由に現状維持すると、lintが正本を誤って数えるだけでなく、target05解禁時の発行章依存文を落とす可能性が残る
- docs/52側を明確化するだけで済む結論もありうる。実装キー変更ありきで考えない

## 3. 現時点で確定している前提（壊さない骨格）

- 予告頁は各章クリアごとに1頁で、序章はない
- 動的選択はN-ECO-901の淀み指標を使い、方角のみを語り、対象の名を言明しない
- 予告頁は各自の図鑑へ綴じ、対象は共有される。マルチ選択を個別派生か全員一律かはIssue #289の別問題であり、ここで確定しない
- →05の音の断片は本文へ置かず、頁をめくる際の非テキスト演出として扱う解釈が52-U3-Q5で承認済み
- final_seatの頁は通常の方角variantsと別の終章接続として扱う
- 器UIそのもの（Patchouli/自前書物器の最終方針）はIssue #137系のTODO側が持つ。本TODOは器UIを設計しない
- 保存schemaの互換性を軽視しない。もしkey変更が必要でも、migrationか互換読みの検証が必要である

## 4. x-highで必ず詰める未決論点

1. HG-9001の「予告頁は発行章側正本」はどの意味で発行章か。綴じた章、語りを発した章、TX-ID採番章、ファイル配置章のどれか
2. TX-01-NOMI02の方角変種表に→02/03/04を集約した正典意図は何か。語りが共通形式だから集めただけか、canon_idもすべてTX-01へ帰属させたのか
3. なぜ→05だけTX-02-NOMI02固有なのか。05解禁条件が03/04クリア後であることと、TX-ID帰属はどう関係するか
4. TX-03-NOMI02/TX-04-NOMI02/TX-05-NOMI02の行は、対象章側の行か、発行章側の行か。docs/52の見出しと実文の読みを確認する
5. `canonical_text_ids` は対象章ファイルに置くべきか、発行章側のcontentへ移すべきか、または二軸fieldへ分けるべきか
6. `target_chapter` は配達・選択・保存の対象として残すべきか。canon正本と混ぜない命名へ変えるべきか
7. `PlayerChapterStates`のpreview keyを変える必要があるか。変える場合はmigration、unknown field保持、copyOnDeath、read_only witness表示への影響は何か
8. `Vs11SchemaVerification`が`TX-03-NOMI02`を期待する根拠は正しいか。結論により検証の期待をどう変えるか
9. `check_canon_traceability.py`のvariants照合は、どの章キーで正典表と実装を突き合わせるべきか
10. `check_content_definitions.py`はcanon_idの存在だけでなく、帰属の正しさまで検査できるか。static lintで可能な最小規則は何か
11. 動的選択で対象章が同じでも発行章が違うケースを、正典IDと保存状態でどう表すか
12. Chapter 2〜5の実装済みpreviewだけでなく、将来の終章/補助環礁/追加章で同じ規則が使えるか
13. docs/52を修正するのか、注記だけを足すのか、別docsへ taxonomy 正本を作るのか。正典docsの二重正本化を避ける方法は何か
14. 実装変更なしでdocs明確化だけにする場合、どの文をどこへ足せばよいか
15. 実装変更が必要な場合、content schema変更となるか。変更なら全件回帰が必要であることを実装Issueへ明記する
16. measurementや字幕/音声が`canonical_text_ids`を使うか。使うなら帰属変更の波及範囲はどこか
17. #289の結論が未定でも、本正典帰属を独立に決められるか。依存があるならどこか
18. 「発行章側正本」「対象章側正本」「二軸分離」「現状維持＋docs明確化」の少なくとも4案を比較する。最終推奨はx-highで決める
19. target05が02/03/04のどの最終クリアでも発火しうる順不同性を、canon_id・本文・保存状態・検証でどう扱うか。特にTX-02-NOMI02の→05行が実装contractへ存在しない現状を正典不足・実装不足・docs解釈のどれと判断するか
20. `preview_shared_direction`と`preview_target`の二種類が既にcontractへある意味。これを正規設計として採用するなら命名とlint規則をどうするか

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #347の結論を作る
- [ ] 選択肢比較、推奨案、発行章/対象章/器/保存キーの用語、TX-ID正本、lint照合方法、将来章追加規則を書く
- [ ] docs/52または設計正本へ反映方法を決める。正典docsを直接改訂する場合は、変更が taxonomy の明確化か意味変更かを区別する
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #347または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 修正が必要なら最初の修正Issueまたは実装Issueを起票する。チケットレビューを最低2回行う。変更不要ならその理由をIssue #347へ書く
- [ ] Issue #347へ確定コメントを残す。何が確定し、何を対象外へ残したか、次のIssueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。必要ならHG-0109/HG-0114へ参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_content_definitions.py check
  python3 scripts/check_content_definitions.py selftest
  python3 scripts/check_canon_traceability.py
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- main/通常エージェントが結論を先取りしない
- 実装コードやcontent schemaを、このTODOの結論前に変えない
- docs/52の表記ゆれを根拠なしに書き換えない
- preview保存keyやcanon_idを変える場合にmigration/旧save互換を忘れない
- Patchouli/自前書物器の器UI設計へ踏み込まない。必要なら #137 TODO側へ返す
- #289のマルチ選択正典を勝手に確定しない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR

## 7. 検証と品質基準

設計だけなら全件回帰は不要。ただしcontent schema/docs参照/lintへ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込む場合は設計TODOの範囲外なので停止し、実装Issue側で全件通常/再起動回帰を必須にする。

レビューは少なくとも次の観点で1巡ずつ見る。

1. docs/52の文意とTX-ID採番規則
2. 発行章/対象章/器/保存状態の分離
3. Chapter 2〜5と終章の全preview、特に順不同で最後に05解禁される章が変わるケース
4. 将来章追加時の採番
5. content schemaとsave migration
6. canon traceability lintの照合可能性
7. #137/#289との境界
8. 面白さ（ノミの声が章をまたいで一貫するか）

## 8. 成果物

完了時に少なくとも次があること。

1. 正典帰属の結論を持つdocs更新または設計正本
2. 必要な修正Issueまたは変更不要の根拠
3. Issue #347の確定コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #347のcanon_id帰属、preview_pagesの章キー、docs/52のTX-ID配置、traceability lint照合方法を変更しない。表示bugや検証flakeは、意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
