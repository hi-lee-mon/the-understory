# x-high TODO — Issue #139 携行証明と復路フィルタ由来判定の設計完成

> このファイル1つを起点に、ローカルのx-highセッションがIssue #139の設計を再開できるようにする。対象は**設計完成・実装Issue起票まで**であり、実装は行わない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #139の携行証明/復路フィルタ由来判定、およびそれを前提にするIssue #138の携行品UI実装へ着手するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装へ進まず停止する。**停止中は次のどちらかだけを行ってよい。

1. x-high設計セッションへこのTODOを渡して設計を完成させる
2. ユーザーへ「x-high設計未完のため実装へ進めない」と報告する

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #139へ設計完了コメントがある
- 設計正本docsが、選択肢比較・推奨案・正典変更要否・保存/同期方式・multiplayer境界・UI/説明責任・検証方法・実装分割を持つ
- 正典docs/ADRとの整合が取れている
- 最初の実装Issueが起票され、チケットレビュー済みである
- handoff nodeが更新され、generate/check/selftestが通っている

このゲートは「設計前に実装へ進んで手戻りする」ことを防ぐ運用停止線であり、ビルド失敗ではない。実装エージェントが勝手に緩めない。例外はユーザー明示指示だけ。

## 0.1 なぜx-highへ渡すのか

携行証明は、正典の「拾い直された物だけが外に出られる」を物品の身分証明へ落とす設計である。正典解釈、save schema、component/tag設計、拾得図鑑、復路フィルタ、死亡/残置、エンダーチェスト、入れ子容器、multiplayer所有権、UI説明責任を同時に決める必要がある。局所実装から始めると、現実持込品まで国由来扱いする不便を残すか、逆にエンダーチェスト/入れ子/クラフト変換で国の物を無制限に持ち出す抜け道を作りやすい。2026-12-19確定のx-high設計ゲート対象である。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0205
   python3 scripts/handoff_graph.py brief HG-0110
   python3 scripts/handoff_graph.py brief HG-0104
   python3 scripts/handoff_graph.py brief HG-0342
   ```
4. GitHub Issues
   ```bash
   gh issue view 139 --comments
   gh issue view 138 --comments
   gh issue view 137 --comments
   gh issue view 173 --comments
   gh issue view 174 --comments
   gh issue view 175 --comments
   gh issue view 33 --comments
   gh issue view 439 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。未読コメントを推測しない。
5. 正典
   - `docs/32_system_specs.md` §1（持ち帰り境目）・§2（死亡/没腐）・§6（multiplayer層）
   - `docs/23_discard_grammar.md` §5.1（転移と荷物）・§7（返礼経路）・§9（multiplayer仕様/帰属原則）
   - `docs/14_items_crafting.md` 拾得の携行品・登録/鑑定に関する行
   - `docs/38_numeric_tables/01_items.md` §2.4 N-ITEM-051〜054
   - `docs/38_numeric_tables/02_gear_devices.md` N-GEAR-010
   - `docs/75_vertical_slice_implementation_design.md` §3.5・§3.9・§3.27
   - `docs/30_adr/0004_story_state_model.md`
   - `docs/30_adr/0007_save_state_sync.md`
   - `docs/30_adr/0008_multiplayer.md`
6. 現行実装
   - `mod/src/main/java/com/understory/transfer/CarrySchema.java`
   - `mod/src/main/java/com/understory/transfer/CarryFilter.java`
   - `mod/src/main/java/com/understory/transfer/CarryInteractionGuard.java`
   - `mod/src/main/java/com/understory/transfer/PortableContainerSyncService.java`
   - `mod/src/main/java/com/understory/transfer/PortableContainerCapacitySync.java`
   - `mod/src/main/java/com/understory/transfer/TransferService.java`
   - `mod/src/main/java/com/understory/transfer/DeathLossCalculator.java`
   - `mod/src/main/java/com/understory/transfer/StrandedItemsBlockEntity.java`
   - `mod/src/main/java/com/understory/item/UnderstoryDataComponents.java`
   - `mod/src/main/java/com/understory/item/OriginData.java`
   - `mod/src/main/java/com/understory/registry/SalvageRegistryService.java`
   - `mod/src/main/java/com/understory/attachment/PlayerDiscards.java`
   - `mod/src/main/resources/data/understory/tags/item/carry/unprocessed_salvage.json`
   - `mod/src/main/resources/data/understory/tags/item/carry/portable_container.json`
   - `mod/src/main/java/com/understory/verify/Vs05CarryFilterVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs23MoonForestVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs28EndToEndVerification.java`

## 1. 作業ブランチ

- 推奨ブランチ: `devin/<timestamp>-carry-provenance-139-design`
- mainの最新から作る。実装ブランチは作らない。
- このTODOがmainへ入った後の状態を起点にする。TODO自体を編集する場合は、設計完了時の状態と証拠だけを更新し、設計本文はTODOへ長文複写しない。

## 2. 目的

Issue #139の設計を、実装へ移せる精度まで完成させる。対象は次の5つ。

1. 現実から持ち込んだ同種バニラ品と、国で拾った未登録・未加工の拾得物を区別する方式を決める
2. 容器・入れ子・エンダーチェスト・死亡/残置・クラフト/加工をまたぐ保存と失効の規則を決める。docs/75 §3.9が「携行資材を戻せるようにするかは別途設計判断」と残す論点へ答える
3. プレイヤーの不便と抜け道防止のバランスを、UI/説明責任まで含めて決める
4. 静的禁止維持を続けた場合の明確なデメリット許容と、携行証明を追加した場合の正典変更要否を分ける
5. 実装Issue分割と最初の実装Issueを作り、main/通常エージェントが実装できる状態にする

## 3. 現時点で確定している前提（設計の壊さない骨格）

- 正典の基本原則は「拾い直された物だけが外に出られる」。アイテム種別ではなく拾い直し状態で引く
- 拾得の携行品は「未加工品の関税」。容量が効く対象は未登録・未加工の収め物だけで、登録済み拾得物は通常持ち物として自由に持ち出せる
- 汎用建材・生き物・未浄化の没腐汚染物は不可区分であり、携行証明で合法化するものではない
- 復路拒否品は消滅させず、国側の口の足下へ由来保持の残置物として留まる
- 往路の持ち込み自体は自由。復路だけをフィルタする
- 帰れない状態を作らない。復路フィルタの変更で村共同箱フォールバックを壊さない
- 個人の拾得図鑑登録は個別層、世界の結末/村は共有層。携行証明がこの層分けを曖昧にしない
- S1は静的不可区分を維持したまま自然経路が完走できることがVS-28で確認済み。現状を壊滅的な不便と決めつけず、デメリットを正確に評価する
- `salvage_registered` は旧検証用状態で、現在の本物判定は `SalvageRegistryService` と `PlayerDiscards.registeredSalvageKeys` 側にある
- 現在の `unprocessed_salvage` タグには `minecraft:flint`・`minecraft:paper` などバニラ品も入る。単にタグだけでは現実持込品と国側拾得品を区別できない
- 現行実装は汎用バニラ品へ携行証明を持たない。`ORIGIN`・`SALVAGE_OBJECT`・mod namespaceのどれも無い同種バニラ品は、現実持込品と国側拾得品を見分けられず、通常品として復路を通る。つまり現行は「国側拾得品の無証明持ち出しを防ぐ」よりも「証明が付いた拾得実体だけを器容量へ計上する」実装に近い
- `OriginData` は「誰が・どこで・何を捨てたか」の由来表示用であり、そのまま携行証明と同一視しない
- `SALVAGE_OBJECT` は配置IDを持つ拾得実体の証明に近いが、国で加工/採取/生成された全物品を網羅するかは未設計
- vanilla bundleはMC 1.21.1でサバイバルレシピを持たないという正典側の整理がある。UI互換判断はこの前提を無視しない
- 検証用の成分を本番仕様へ無断昇格しない。検証用状態と本物の登録/由来状態は分ける

## 4. x-highで必ず詰める未決論点

次を現行main基準で深く詰める。Issue本文の受入条件をそのまま実装メモへ写すだけにしない。

1. 携行証明を追加するか、正典の静的不可区分を現行実装へ厳密化して維持するか。両者の中間（証明がある種だけ例外的に通す）も含め、推奨案と棄却案の理由を明確にする
2. 「現実から持ち込んだ個体」を証明するとは、item stackへのcomponent付与か、プレイヤー側台帳か、両方か、別方式か
3. 証明の単位はstackか、個体か、個数か。分割・合体・スタック結合でどうなるか
4. 証明の付与タイミング。初回ログイン、現実側インベントリ走査、国への往路転移、コンテナ開封、pickupのどれが必要か
5. 導入時点で既に国へいるsaveや、証明導入前の既存saveをどうmigrationするか。現実側/国側どちらにいる時に導入されても破綻しないか
6. 証明componentを持つ同種品と持たない同種品がスタックを分かれることの不便を許容するか。表示/並べ替え/倉庫整理へどう説明するか
7. アイテムを消費・耐久消費・修理・命名・クラフト・精錬・加工したとき、証明は継承するか消えるか。素材変換で国の物へ証明が伝染しないか
8. 現実でblockとして置いてから回収した物、国でblockとして置いてから回収した物で、証明が保持・喪失・変化する境界。block化でcomponentが落ちることを証明洗浄へ使えないか
9. ドロップ・死亡・没腐遺留物・復路残置物をまたぐ保持方法。死亡custodyとStrandedItemsBlockEntityへ同じ証明を保存できるか
10. エンダーチェストを抜け道にしない現行規則を保ったまま、証明済み現実持込品だけを通すにはどうするか
11. vanilla bundle、shulker box、拾得の携行品、入れ子容器で証明を再帰的に見る境界。他mod容器は対象にするか、未知容器を安全側へ倒すか
12. ホッパー・item frame・armor stand・chest・barrelなど、インベントリ外へ一時退避して証明を失わせる/保持する抜け道をどう扱うか
13. 他プレイヤーへアイテムを渡したとき、証明は物に付くのか所持者に付くのか。マルチでの贈与・回収・すり替えをどう扱うか
14. 他人が捨てた物を拾って返す遊びと矛盾しないか。`OriginData`の所有者由来と携行証明の意味を混ぜないか
15. 国側で拾得した物に`SALVAGE_OBJECT`が付かない経路はあるか。mob drop、宝箱、クラフト、採取、住人報酬、C2配達物、沒素材加工を網羅できるか
16. 未登録・未加工の収め物かどうかを、タグ・由来・配置ID・mod namespace・登録台帳のどの組合せで判定するのが正しいか
17. `isInherentSalvageItem` のmod namespace特例は残すか。バニラ同種品だけを証明対象にすればよいか
18. 復路フィルタで容量計上する単位は現行どおり個数か。証明導入後も器容量の意味を変えないか
19. 証明済み現実品を携行品へ入れたとき、容量を消費するか。消費すると不便、消費しないと国品との区別を内部で厳密に要する
20. GUI右クリックの部分収納・拒否・bundle互換をどうするか。Issue #138へ渡す前提条件を明確にする
21. プレイヤーへ残置理由をどう見せるか。ツールチップ、携行品UI、警告音、system chat、書き方ガイドのどれを使うか
22. 「現実から持ち込んだ同種品が残置される」現行の不便をどの程度許容するか。S1自然経路で実害がないことを過小評価しない
23. 抜け道防止を強めすぎて通常の冒険持ち物（食料・道具・武器）まで残置しないか。静的不可区分タグの対象を精査する
24. 検証方法。VS-05/VS-28を拡張するか、新規VSを作るか。restart、エンダーチェスト、入れ子、スタック分割、craft変換、multiplayer受け渡しをどう確認するか
25. pure unit test化できる判定とserver検証が必要な判定の境界
26. save schema/attachment/componentを変える場合、unknown field保全と全件回帰要件をどうするか
27. measurement/privacyへ影響するか。携行証明そのものを測る必要はあるか、持ち出し失敗だけを見るか
28. componentや台帳を大量の通常物品へ付ける場合のsave size/network sync/client tooltip cost。性能劣化をどう測り、許容上限をどう決めるか
29. 実装分割。最初にcomponent/台帳を入れるか、UI説明を先にするか、復路フィルタ本体から入れるか
30. Issue #138との依存。UI完成は#139のどの部分まで必要か、逆にUIなしで#139を実装できるか
31. Issue #137/#173系の拾得図鑑器と登録UIへ先行依存しないか。図鑑未完でも成立する設計にするか
32. 正典変更が必要な場合、どのdocs/ADRをどう改訂するか。ADRは直接書き換えず新ADRが必要か判断する
33. 選択肢比較に少なくとも「静的不可区分の厳密維持」「stack component証明」「個体/フィンガープリント台帳」「ハイブリッド」を入れる。最終推奨はx-highで決める

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #139の設計を行う
- [ ] 設計正本の置き場所を決める。推奨候補は新設docsまたはdocs/75のS2後続節。正典横断性が強い場合は独立docsを検討する
- [ ] 少なくとも選択肢比較、推奨案、正典変更要否、証明方式、保存/同期方式、migration、容器/エンダーチェスト/死亡/残置/クラフト規則、multiplayer、UI説明責任、検証、実装分割を設計へ書く
- [ ] 正典引用を実ファイルで確認する。特にdocs/32 §1.2、docs/23 §5.1、docs/14、docs/38/01 §2.4、docs/75 §3.9/§3.27
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #139または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 最初の実装Issueを起票する。チケットレビューを最低2回行い、3回目でも指摘が残る場合はクリティカルでなければ実装へ進める注記を入れる
- [ ] 必要なら後続Issue分割案もIssue #139コメントまたは設計正本へ書く
- [ ] Issue #139へ設計完了コメントを残す。何が確定し、何を対象外へ残したか、次の実装Issueは何かを書く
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
- Issue #138のUI実装を同時に始めない
- 携行証明を単なるアイテムタグ追加で済ませない。静的品目では現実持込品と国側拾得品を区別できない
- 検証用componentを本物の携行証明へ無断昇格しない
- `OriginData`の意味を握り潰さない。誰が捨てたかと、現実から持ち込んだかは別情報として扱う
- 国の資源持ち出しを緩めない。汎用建材・生き物・未浄化没腐物の不可区分を弱めない
- エンダーチェストや入れ子容器を無視しない
- プレイヤーへ理由を説明しない残置を増やさない
- Issue #137/#173/#174/#175やIssue #399の設計を横取りしない。必要な連携点だけを書く
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR
- measurement契約やsave schemaを設計TODO段階で変更しない

## 7. 検証と品質基準

設計だけなので全件回帰は不要。ただしcontent schema/docs参照へ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込んだ場合は設計TODOの範囲外なので停止し、mainセッションへ戻す。

レビューは発見件数よりも深さを優先する。少なくとも次の観点で1巡ずつ見る。

1. 正典適合
2. 現実持込品と国側拾得品の区別可能性
3. stack分割/合併/変換の一意性
4. 入れ子・エンダーチェスト・死亡・残置
5. save/schema/migration/unknown fields
6. multiplayer受け渡しと表示個別化
7. プレイヤー説明責任・UI負荷
8. 既存save互換
9. 実装分割と検証可能性
10. 面白さ（拾い直しの重みが増すか、不便な税関で終わらないか）

## 8. 成果物

完了時に少なくとも次があること。

1. 設計正本docs
2. 最初の実装Issue
3. Issue #139の設計完了コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #139および携行証明前提のIssue #138実装へ着手しない。設計中に見つかった実装上のbugや検証flakeだけは、設計を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
