# x-high TODO — Issue #137 S2-07書物/図鑑器とPatchouli動的差込の設計着地

> このファイル1つを起点に、ローカルのx-highセッションがS2-07設計を安全に再開できるようにする。対象は**保存済み設計のレビュー・現行mainへの適合・docs着地・実装Issue再確認まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: COMPLETE
> XHIGH_DESIGN_COMPLETED_AT: 2026-12-27
> XHIGH_DESIGN_EVIDENCE: docs/75_vertical_slice_implementation_design.md §3.44（S2-07実装設計——書物/図鑑器とPatchouli動的差込の最終方針）へ着地。Issue #137へ設計完了コメント（旧設計からの訂正3点＋確定事項＋最初の実装Issueは#173）。Issue #173/#174/#175本文を最新設計へ更新済み（参照先§3.44・受入条件・依存関係）。review_checklistへD281/D282を追記。最初の実装Issue＝#173（S2-07a）

## 0.0 他エージェント向け停止ゲート

**Issue #173/#174/#175の実装へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**停止中は次のどちらかだけを行ってよい。

1. x-high設計セッションへこのTODOを渡して設計を完成させる
2. ユーザーへ「x-high設計未完のため実装へ進めない」と報告する

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #137へ設計完了コメントがある
- `docs/75_vertical_slice_implementation_design.md` へS2-07設計本体（旧保存ブランチの§3.36相当）が現行main基準で着地している
- `docs/18_ui_ux_detail.md`・`docs/20_art_ui_design_system.md`・`docs/46_distribution_research.md`・`docs/48_fusion_elements/02_narrative_forms.md` との矛盾がない
- Issue #173/#174/#175の本文が最新設計へ合わせて更新されている。分割自体を変えるなら新しい依存関係も明記されている
- handoff nodeが更新され、generate/check/selftestが通っている

このゲートは「設計前に実装へ進んで手戻りする」ことを防ぐ運用停止線であり、ビルド失敗ではない。実装エージェントが勝手に緩めない。例外はユーザー明示指示だけ。

## 0.1 なぜx-highへ渡すのか

S2-07は、書物器・Patchouli compat・実績ロック・個別/共有状態同期・fallback・multiplayer表示・save/schema・正典解釈を跨ぐ章横断基盤である。main/通常エージェントが実装詳細から逆算して設計すると、Patchouliと自前器の器割当、個人秘密、未読表示、fallback品質を部分的に壊しやすい。2026-12-19のユーザー確定どおり、こうした設計はx-highで深く詰める。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0201
   python3 scripts/handoff_graph.py brief HG-0003
   python3 scripts/handoff_graph.py brief HG-0325
   python3 scripts/handoff_graph.py brief HG-0322
   python3 scripts/handoff_graph.py brief HG-0323
   python3 scripts/handoff_graph.py brief HG-0324
   ```
4. GitHub Issues
   ```bash
   gh issue view 137 --comments
   gh issue view 173 --comments
   gh issue view 174 --comments
   gh issue view 175 --comments
   gh issue view 171 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 保存済み設計ブランチの差分
   ```bash
   git fetch origin main devin/1797134592-s207-design
   git diff origin/main...origin/devin/1797134592-s207-design -- docs/75_vertical_slice_implementation_design.md
   git diff origin/main...origin/devin/1797134592-s207-design --stat
   ```
   重要：`--stat` に出る `work/scrum/review_checklist.md` と `work/scrum/improvement_memos.md` は過去にmainへ分離済みの修復を含む可能性がある。**設計本体として必要なのは `docs/75_vertical_slice_implementation_design.md` の `### 3.36 S2-07 ...` だけ**であり、保存ブランチをそのままmergeしない。
6. 正典
   - `docs/18_ui_ux_detail.md` §3.1・§3.2・§3.3・§3.4・§3.7・§5.9・§7（特に拾得図鑑・拾い人の手記・書物構造・欠頁/未読・村報・予告頁）
   - `docs/20_art_ui_design_system.md` §6（書物UIを含む器/装丁の正典）
   - `docs/46_distribution_research.md` §3（D-2 Patchouli採用）
   - `docs/48_fusion_elements/02_narrative_forms.md` §4.2〜§4.4
   - `docs/32_system_specs.md` §6・§9
   - `docs/40_vertical_slice_plan.md` §4.1・§5.2.2
7. 現行実装
   - `mod/src/main/java/com/understory/village/VillageBookService.java`
   - `mod/src/main/java/com/understory/client/UnderstoryBookScreen.java`
   - `mod/src/main/java/com/understory/client/BookReadingClientHooks.java`
   - `mod/src/main/java/com/understory/network/OpenBookPayload.java`
   - `mod/src/main/java/com/understory/nomi/NomiService.java`
   - `mod/src/main/resources/data/understory/patchouli_books/salvage_guide/book.json`
   - `mod/src/main/resources/assets/understory/patchouli_books/salvage_guide/en_us/`
   - `mod/src/main/templates/META-INF/neoforge.mods.toml` のPatchouli soft dependency宣言
   - `mod/src/main/java/com/understory/verify/Vs22VillageCoreVerification.java` の図鑑検証
   - `mod/src/main/java/com/understory/verify/Vs26ChapterEndingVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs57Chapter2EndingVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs58LetterReplyVerification.java`

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-s207-design-landing`
- mainの最新から作る。旧ブランチ `devin/1797134592-s207-design` は参照用であり、直接rebaseやmergeをしない。
- mainが進んでいるため、`docs/75_vertical_slice_implementation_design.md` の同じ場所へ機械的にpatch適用せず、`### 3.35` の直後・`### 3.37` の直前へ設計本体を手作業で再構成して入れる。

## 2. 目的

Issue #137のS2-07設計を、実装へ移せる精度で現行mainへ着地させる。具体的には次の4つ。

1. 保存ブランチにあった§3.36設計を、第2章実装後の現行mainへ矛盾なく適合させる
2. `salvage_guide` 雛形と正典ID `hiroi_zukan`、Patchouli/fallback/自前手記の器分担、実績ロック、動的差込、未読・欠頁、直接着陸の設計を確定する
3. Issue #173/#174/#175の分割と受入条件が最新設計に合うかレビューし、不足ならIssue本文を更新する
4. x-high設計ゲートを `COMPLETE` にし、main/通常エージェントが実装へ進める状態にする

## 3. 保存済み設計の要点（壊さず検証する）

以下は旧ブランチ `devin/1797134592-s207-design` に保存された設計の骨格である。まずこれを現行正典・現行実装へ照らし、浅い追認をしない。

- 最終方針は**役割分担型ハイブリッド**。拾得図鑑はPatchouli導入環境でPatchouliを第一の器にし、拾い人の手記・形式別ファクシミリ・所有者限定書物・Patchouli未導入fallbackは自前書物器に残す。手持ちの断片や写しはバニラBookViewScreenを使う
- 全面Patchouli化・全面自前化・バニラ中心集約のいずれも不採用
- 拾得図鑑の正典IDは `hiroi_zukan`。現行 `salvage_guide` 雛形は最終形ではなく撤去/移行対象
- 節は8節：拾得物項／あなたが捨てたもの／予告頁／結末の記録／村報／失われた物語／再戦頁／綴じ片目録
- 未収集項は実名を漏らさず、`拾えていない頁 01` のような通し番号を一覧へ出す。`secret` で完全に隠す案は空きの数が消えるため主方式にしない
- 解禁チャネルは実績一本化。通知を出さない進行制御用実績でPatchouli lockを開く
- Patchouli動的差込は `IComponentProcessor` と本人同期済み `PlayerDiscards` を使う。無限長リストにせず固定行数＋「ほかN件」へ畳む
- 章結末・村報・予告頁など共有進行はclientへ未同期なので、`GuidebookSharedStatePayload`（仮称）で秘密でない共有層だけを小さく送る
- Patchouli APIとprocessorはcompat層へ隔離し、`ModList` 判定なしに通常クラスから直接参照しない
- fallbackは簡易表示にしない。8節・解禁状態・予告頁直接着陸・村報/結末/個人投棄記録を端到端で開く
- 静態lore本文は `lore_pages` を正本にし、Patchouli entriesとfallback用中間データを同じ生成スクリプトから作る
- 新規キー・新規基本操作を足さない。開く・頁送り・節選択・閉じるだけに留める
- 新規綴じ・追記があった場合だけ個別層の未着地キューへ積み、図鑑を開いた時に `openBookEntry` で着陸する。自動表示へ戻さない
- 図鑑アイテムは住人交付を主経路、製作を副経路。Patchouli導入時は `patchouli:book` コンポーネント、未導入時は同名・同一書物スキン族の自前アイテム
- 手記は自前器。欠頁・未読・形式別装丁・写し・所有者限定表示を担う
- 実装分割は #173静態構造/交付/ロック基盤、#174動的節/fallback端到端、#175手記/書物スキン族装丁完成
- 検証はPatchouli導入/未導入両系、実績lock、個人投棄記録、未着地キュー直接着陸、他人の所有者限定書物不可読、写し汚染なし、VS-16/22/26/28/31/35系の回帰を含む
- processorは毎tick・ワールド走査・チャンク走査をしない。共有状態payloadは変化時とログイン時だけ送る

## 4. x-highで必ず詰める未決論点

次を現行main基準で再検証する。旧設計をそのまま正しいと仮定しない。

1. 第2章実装後の結末・返信・遅れた返信・誤配データが、旧設計の `GuidebookSharedStatePayload`（仮称）で足りるか。特にC2-06/C2-07で増えた結末表示・返信状態・郵便導線を村報/結末節/予告頁へどう写すか
2. `salvage_guide` から `hiroi_zukan` へのID移行で、既存ワールドや既存配布物に互換性問題があるか。図鑑がまだ正式交付されていないことを確認し、必要なら互換aliasを残すか決める
3. `assets/understory/patchouli_books` と `data/understory/patchouli_books` の配置がPatchouli 1.21.1/NeoForgeの現行仕様と一致するか。docs/18の記載だけで判断しない
4. 実績lockで「項名だけ番号・中身は実名」を再現できるか。Patchouliのlocked entry表示が実際にentry名を出すのか、`secret` とlockの併用で何が見えるのかをAPI・実装・必要なら小さな検証で確認する
5. `IComponentProcessor` がclient側だけで評価される前提が現行Patchouli APIで正しいか。processorで動的アイテム/実体IDを安全に表示できる範囲を確かめる
6. `PlayerDiscards` がclientへどこまで同期されるか。他人情報を出さない証明と、processorが参照できるデータの正確な境界を書く
7. `GuidebookSharedStatePayload`（仮称）がpayload privacy分類に合うか。SHARED/PERSONALどちらか、含めるフィールド、送信タイミング、restart時再送を決める
8. 未着地キューを個別層へ保存する場合、save schema/migrationが必要か。measurement/進行saveへ混ぜずに済むか
9. 未読状態をPatchouli標準へ寄せる範囲と、個別層で保存する範囲の境界。Patchouli有無を切り替えた場合の矛盾をどこまで許容するか
10. fallback別冊を「簡易表示」にしない合格ラインを画面単位で定義する。節タブ・項一覧・頁送り・直接着陸・未読表示・空き項表示のどれが必須か
11. 生成スクリプトの正本/生成物の関係。`lore_pages` からPatchouli entriesとfallback中間データを生成する場合、手書き修正禁止・再生成一致lint・C2ロアの扱いを決める
12. 村報の正本を `ChapterProgressData`/村進行/村報発行履歴のどこへ置くか。既存VillageBookServiceの雛形と矛盾しないか
13. 予告頁交付の現行実装がChapter1/2でどこまで進んでいるか。C2-06後の現行導線を読み、旧設計の `openBookEntry` 着陸と競合しないか
14. 結末の記録で共有結果と個人関与を合成するとき、他人の結末や未選択側をどこまで見せるか。multiplayerの秘密性と正典を再確認する
15. 「失われた物語節」「再戦頁節」「綴じ片目録」を垂直スライスでどこまで実装するか。8節の器だけ作るのか、内容まで作るのかを #173/#174/#175 の受入条件へ明確化する
16. `docs/75_vertical_slice_implementation_design.md` の§番号が `3.35` から `3.37` へ跳んでいる現状をどう修復するか。旧§3.36をそのまま挿入するか、現行docs構造へ合わせて番号/見出しを改めるか
17. Issue #173が参照する `docs/75 §3.36` が現行mainに存在しない問題を解消する。Issue本文の参照を設計着地後に修正する
18. #173/#174/#175の依存順がまだ正しいか。#175が#174へ依存する根拠が今も強いか。必要なら並行化/再分割する
19. 手記の形式別ファクシミリと幻想文字フォントが、現行book screen/payloadで実現できるか。足りない場合は設計上どの抽象を足すか
20. Patchouli未導入で `patchouli:book` componentを持つアイテムを扱わない方法。アイテム定義・レシピ・交付ロジックを環境ごとに分岐させるか、常に自前アイテム＋compat開放にするか
21. `openBookEntry` 呼び出しがPatchouli未導入でclass解決されないことを、コード構造としてどう保証するか。現行 `VillageBookService` のprivate分離で十分か
22. 検証でPatchouli導入/未導入両系をどう回すか。現在の検証runtimeがPatchouliを含むか、含まない場合に何を検証できるかを確認し、必要なら専用検証プロファイルを設計する
23. VS-16/22/26/28/31/35という旧検証指定が、第2章後の現在でも十分か。VS-57/58/59/60系を追加すべきか
24. 音・読み上げBGM（#399）との依存境界。書物open/closeがreading BGMへ渡す `reading_form` と競合しないよう、payload拡張をどちらの設計で所有するか
25. 実装Issueへ入れる受入条件が「正典適合」と「面白さ」を両立しているか。ただの画面実装で終わらせない

## 5. やること（TODO）

- [ ] 旧ブランチ差分から `docs/75_vertical_slice_implementation_design.md` の§3.36相当だけを抽出し、main最新へ手作業で再構成する。`work/scrum` 側の古い差分は混ぜない
- [ ] 現行mainのC2-06/C2-07/C2-08/C2-09実装を読み、結末・返信・村報・予告頁・羅針盤・音演出との整合を取る
- [ ] 正典引用を実ファイルで確認する。特にdocs/18 §3.1/§3.2/§3.3/§3.4/§3.7、docs/20 §6、docs/46 §3、docs/48/02 §4.2〜§4.4
- [ ] Patchouli APIの現行仕様を依存source/javadoc/jarの範囲で確認する。web情報だけに頼らない
- [ ] `docs/75_vertical_slice_implementation_design.md` へ着地する設計本文を、実装Issueにそのまま転記できる粒度で書く。少なくとも器分担・データ正本・生成pipeline・payload/compat境界・save/lock/未読・fallback合格ライン・検証を含める
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #137または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] Issue #173/#174/#175を最新設計へ合わせて更新する。少なくとも参照先・受入条件・依存関係・非対象・検証suiteを直す
- [ ] 必要なら#173/#174/#175の分割を修正する。変更した場合は理由と依存関係を各Issueへ書く
- [ ] Issue #137へ設計完了コメントを残す。何が確定し、旧保存設計から何を変えたか、次の実装Issueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。番号は実行時点で未使用の次番を使い、HG-0201へも着地済み/再開済みであることを反映する
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_content_definitions.py selftest
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- 実装コードを書かない。#173/#174/#175の実装は行わない
- 旧ブランチをそのままmerge/rebaseしない。過去に分離済みのchecklist修復や古いmain差分を巻き込まない
- `salvage_guide` を最終IDとみなさない。正典ID `hiroi_zukan` と現行雛形の差を曖昧にしない
- Patchouliへ手記を載せる設計へ変えない。docs/18/20/46/48の器割当を反故にする場合は新たな正典変更とユーザー承認が必要
- fallbackを「開くだけ」の簡易画面へ下げない
- 個人の投棄履歴や所有者限定本文を他人へ送る設計にしない
- 毎tickのワールド走査・チャンク走査・全件再走査をprocessorへ入れない
- 新規キー操作を前提にしない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- Issue #399の音楽stem設計を横取りしない。reading BGM/payload境界だけ必要最小限で調整する
- #362など別のx-high設計対象を同じPRへ混ぜない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただし `docs/75_vertical_slice_implementation_design.md`・Issue本文・handoff以外へ手を出した場合は、その変更に応じたgateを追加する。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. 正典適合
2. 器割当（Patchouli/自前/バニラ）
3. 個別/共有/他人不可視の情報境界
4. Patchouli API・compat層・未導入環境
5. save/schema/migration
6. multiplayer
7. 未読・欠頁・直接着陸UX
8. 生成pipeline/consistency
9. measurement/performance
10. 実装分割と検証可能性

## 8. 成果物

完了時に少なくとも次があること。

1. `docs/75_vertical_slice_implementation_design.md` のS2-07設計本体
2. 更新済みIssue #173/#174/#175
3. Issue #137の設計完了コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまで #173/#174/#175 へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
