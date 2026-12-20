# x-high TODO — Issue #239 装置置き直し時の個別記憶同一性

> このファイル1つを起点に、ローカルのx-highセッションがIssue #239の正典確認を再開できるようにする。対象は**装置同一性と個別記憶の属し方の確定・必要な修正Issue起票まで**であり、mainセッション側で結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

## 0.0 他エージェント向け停止ゲート

**Issue #239の装置同一性、`deviceKey` 契約、個別記憶容量の主体、置き直し/破壊/移設/upgrade時の記憶引き継ぎ、docs/23・docs/75の正典表現を変更するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら実装・正典変更へ進まず停止する。**

例外：degradation・hidden実体reconcile・保存migrationの明確なbugで、装置同一性の意味を変えない修正は別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #239へ確定コメントがある
- 装置同一性の採用案がユーザー承認または明示的な委任へ沿って確定している
- 物理箱・場所へ開いた流れの口・所有者・投入者・名づけ版・L1/L2/L3の役割が分かれて定義されている
- 置き直し、移設、破壊、L1→L2、通常版→名づけ版、所有者変更、他人投入、degrade/custody/closedの境界が書かれている
- docs/23またはdocs/75のどこをどう整合させるかが書かれている
- 変更が必要なら最初の修正Issueまたは実装Issueが起票されている。変更不要なら、その理由と既存実装/検証で十分な根拠が記録されている
- handoff nodeが更新され、generate/check/selftestが通っている

## 0.1 なぜx-highへ渡すのか

Issue #239は正典解釈・save schema・multiplayerの所有/投入・容量・将来のL3処理場を跨ぐ。2026-12-19確定のx-high設計ゲート対象である。現行実装は `dimension|pos|deviceType` を装置キーにするが、これはHG-0106d当時の暫定維持であり、docs/23 §8.6の「中身」やdocs/75 §3.5の「箱個体IDの要否」を確定したものではない。ユーザー判断が要る正典変更をmainセッションや実装都合で先取りしない。

## 0. まず読むもの（順番厳守）

1. `AGENTS.md`
2. `STATE.md`
3. 次のhandoff brief
   ```bash
   python3 scripts/handoff_graph.py brief HG-0106
   python3 scripts/handoff_graph.py brief HG-0108
   python3 scripts/handoff_graph.py brief HG-0205
   ```
4. GitHub Issues
   ```bash
   gh issue view 239 --comments
   gh issue view 462 --comments
   gh pr view 238 --comments
   gh issue view 227 --comments
   ```
   `gh` がquotaで止まる場合はbuiltin git toolsでIssue本文とコメントを読む。
5. 正典・設計docs
   - `docs/23_discard_grammar.md` §7〜§9（双方向ポスト、装置体系、共通仕様、multiplayer）
   - `docs/75_vertical_slice_implementation_design.md` §3.5・§3.17
   - `docs/38_numeric_tables/02_gear_devices.md` §3.6系（装置・名づけ版・容量）
   - `docs/32_system_specs.md` §6（個別層/共有層）
   - `docs/30_adr/0004_story_state_model.md`
   - `docs/30_adr/0007_save_state_sync.md`
6. 実装・検証
   - `mod/src/main/java/com/understory/discard/OriginDeliveryService.java`
   - `mod/src/main/java/com/understory/discard/OriginDeliveryData.java`
   - `mod/src/main/java/com/understory/trashbin/L1TrashBinService.java`
   - `mod/src/main/java/com/understory/trashbin/L1TrashBinBlock.java`
   - `mod/src/main/java/com/understory/trashbin/L1TrashBinBlockEntity.java`
   - `mod/src/main/java/com/understory/trashbin/L2TrashBinBlockEntity.java`
   - `mod/src/main/java/com/understory/verify/Vs18OriginDeliveryVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs36SaveSchemaVerification.java`
   - `mod/src/main/java/com/understory/verify/Vs37RestartPersistenceVerification.java`
7. このTODOがmainへ入った後の状態を起点にする。

## 1. 正典と現行実装

### 1.1 正典に確定している部分

- 投入は即転送で、個別記憶だけが装置ごとの上限を持つ
- 超過分は古い物から流れが弱まり、個別性を失って集約漂着へ縮退する
- L1=64・L2=256、名づけ版は基準値×2。docs/23 §8.2では名づけ版は定着度・章アフィニティ配達精度・住人の記憶が上がる
- 装置を壊すと「中身」は全てその場で国へ転送される
- ゴミ箱は設置者/所有者へ紐付く一方、捨てた物は投入した人へ紐付く。他人のゴミ箱へ入れた物は入れた人の捨て場へ届く
- docs/75 §3.5では、現実側L2の個体同一性は暫定で「同じ所有者のL2が同じ座標にあること」を生存判定とし、「後続で箱個体IDの要否を確定」と残っている

### 1.2 正典で未確定な部分

- 「中身」に、まだ国へ実体化していない個別記憶や、返信ポスト内の物理itemだけでなく、degraded/custody/closedの記録意味まで含めるか
- 装置が物理の箱そのものなのか、その場所へ開いた流れの口なのか
- 置き直し・移設・L1→L2・通常版→名づけ版で、同じ装置とみなすか
- 所有者が変わる置き直しで、流れの記憶が前の所有者/装置へ残るか
- L3処理場でも同じ同一性規則を使うか

### 1.3 現行実装

- `OriginDeliveryService.deviceKey` は `dimension|pos|deviceType`
- ownerはdeviceKeyへ入らない。namedDeviceもdeviceKeyへ入らない
- 容量は投入時の `deviceType` と `namedDevice` から計算する。L1=64、L2=256、名づけ版は倍
- `OriginDeliveryData.countForDevice` はactive-in-flow（`undelivered/materialized`）の個数だけを数え、custody/closedでは容量を解放する
- 容量超過では同じdeviceKeyの古いactive memoryを個数単位でdegradeする
- L1/L2 block entityはownerとnamedDeviceを持つ。設置者がownerになり、custom nameつき装置アイテムの設置でnamedDeviceが立つ
- ポスト開封はowner制限があるが、投入自体は他人もでき、投入物は投入者の記憶として扱われる
- 破壊時はポスト内の物理itemを国側へ転送する。`OriginDeliveryData` の個別記憶は物理インベントリではないため、この転送処理では特別に扱っていない

つまり現行実装は「同じ場所・同じ装置種なら同じ流れ」に近い。ただしこれは暫定実装であり、正典確認の確定ではない。

## 2. 目的

Issue #239を、実装や正典修正へ移せる精度まで確定する。対象は次の6つ。

1. 置き直し時に同じ装置とみなす条件を決める
2. 物理箱・場所へ開いた流れ・所有者・投入者のどれが個別記憶容量の主体かを決める
3. L1/L2/L3と名づけ版のupgrade/置換で記憶をどう扱うかを決める
4. 破壊時の「中身」と active/custody/closed/degraded の関係を決める
5. 容量リセット抜け道と、通常の移設・改装操作の両立を決める
6. 必要な修正Issueを起票し、main/通常エージェントが実装できる状態にする

## 2.5 現在の決定案（x-highが検証・修正する初期仮説）

この節は確定でなく、x-highが反証・修正してよい初期仮説である。

- 第一候補は「同じ次元・同じ位置・同じ装置種なら同じ流れの口」。個別記憶は物理箱の中身ではなく、その場所へ接続した流れが覚えている情報と読む
- ただし所有者や投入者をdevice identityへ入れるかは別問題。他人投入を正典が認める以上、投入者単位へ分けると装置容量の意味が変わる可能性がある
- L1→L2はdeviceTypeが変わるため、現行では別装置である。より大きな口へのupgradeとして記憶を引くか、新しい流れとして空から始めるかは未決
- 通常版→名づけ版は同じ装置種だが名づけで定着度が上がる。同じ流れを強めると読むのが自然だが、容量だけ現在値で倍になる現行が正しいかは未確定
- 破壊時の「中身」は少なくともポスト内の物理itemを含む。個別記憶まで国へ即転送するかは別に定義が必要である

## 3. 現時点で確定している前提（壊さない骨格）

- 投入は即転送である
- 個別記憶は装置ごとに上限を持ち、超過は古い物から集約漂着へ graceful に縮退する
- 名づけ版の個別記憶上限は基準値×2である
- 他人のゴミ箱へ入れた物は投入した人の捨て場へ届く
- ゴミ箱は設置者/所有者へ紐付き、ワールド内で所有者が見える
- `OriginDeliveryData` は共有層の配達台帳であり、個人層へitem snapshot本体を持たない。ここでの「個別記憶」は保存層が個別という意味ではなく、由来物の個体性をowner単位で失わない gameplay 意味である
- active/custody/closedでfull snapshotの持ち方と容量計上が違う
- 現行の `dimension|pos|deviceType` は暫定であり、正典確認の結論によっては変更されうる

## 4. x-highで必ず詰める未決論点

1. 個別記憶容量の主体は物理箱、場所へ開いた流れ、装置所有者、投入者、あるいはその組合せのどれか
2. `deviceKey` にownerを入れるべきか。他人投入を認める正典と、設置者所有表示の両方とどう整合するか
3. 同じ位置・同じ装置種で所有者だけ変わる置き直しで、過去の流れを引き継ぐか
4. 同じ所有者が箱を壊して同じ位置へ置き直した場合と、別プレイヤーが同じ位置へ置いた場合を分けるか
5. 1ブロックだけずらす移設は新しい流れか。プレイヤーが普通の移設として感じる操作と容量リセット抜け道をどう区別するか
6. L1→L2へ置き換えた場合、同じ口の大型化か、別装置か。記憶を引くなら容量差と保存migrationをどうするか
7. L2→L1への縮小を許すか。容量が下がる場合に即degradeするか、既存記憶を保持して新規投入だけ止めるか
8. 通常版→名づけ版は同じ流れの強化か、新しい装置か。名づけで容量×2になる正典とどう整合するか
9. 名づけ版→通常版へ戻る場合、容量低下をどう処理するか。即degrade・猶予・禁止のどれが正典に近いか
10. 名づけは装置アイテムのcustom name、名札を使う正規レシピ、名付けの台での儀式のどれを正本とするか。現行の最小実装と将来の正規昇格操作を分けるか
11. 他人投入と容量の競合。同じ装置へ他人が大量投入すると、正典どおり投入者の捨て場へ届く一方で、装置共有のactive memory容量を消費し、先住者の記憶をdegradeしうる。これは協力的な流れの混線か、グリーフィング抜け道か
12. docs/23 §8.6の「中身」はポスト内物理itemだけか、未配達のactive memoryも含むか
13. 破壊時にactive memoryを国へ即実体化すると、キューや章アフィニティ配置の意味を壊さないか
14. 破壊時にactive memoryをその場の流れへ残すと、装置がない間も記憶が残ることになる。それは正典の「中身は国へ転送される」と矛盾するか
15. custody（held_for_return/returned_to_owner）は装置容量を解放するが、装置同一性の記録として何を残すべきか
16. degraded/closedのcompact archiveは装置の記憶として読むか、もはや集約漂着の履歴として装置から切れるか
17. `memoryCount = activeMemoryCount + degradedCount + custodyCount` の不変条件は、装置を替えた後も同じrecordへ紐付くべきか
18. 返信ポスト内の物理itemと由来物memoryは同じ「中身」語で扱えるか。器・UI上の見え方は分けるか
19. L3処理場では複数ブロック構造なので、位置キーをどう定義するか。コアブロック・構造origin・投入口のどれが同一性か
20. 処理場の名づけ版は正典3軸の定性効果のみという制約と、容量×2の扱いをどう整合するか
21. 容量リセットを防ぐため、置き直し前の記憶を新装置へ転送する・古い記憶をdegradeする・同じ流れとして引き継ぐ、のどれが主題に合うか
22. 過去saveで既に `dimension|pos|deviceType` へ保存されたrecordを、新しいidentity規則へmigrationできるか。ownerや箱個体IDを新keyへ足す場合、既存recordには復元材料がない可能性がある。legacy keyを維持するか、一度だけ位置/装置種で引き継ぐか、救済不能と判断するかを決める
23. VS-18/VS-36/VS-37のどのfixtureを変更または追加すべきか
24. 「同じ流れとして引き継ぐ」「新しい装置として分ける」「破壊時に強制転送して空から始める」「位置+所有者+装置種」「位置+装置種+名づけ有無」「upgrade時だけ引き継ぐ」の少なくとも6案を比較する。最終推奨はx-highで決める

## 5. やること（TODO）

- [ ] 上記の正典と実装を読み、Issue #239の結論材料を作る
- [ ] 選択肢比較、推奨案、物理箱/流れ/所有者/投入者/名づけ版/装置種の定義、破壊・移設・upgrade・degrade境界、save migration、検証fixtureを書く
- [ ] ユーザー判断が要る場合は、推奨案つきの決定材料をIssue #239へ提示する。ユーザーがすでに「推奨案で進めてよい」と明示している範囲なら、その委任を証拠として記録する
- [ ] docs/23またはdocs/75のどこをどう整合させるか決める。正典docsを直接改訂する場合は、明確化か意味変更かを区別する
- [ ] `work/scrum/review_checklist.md` を最後に通し、設計レビュー結果をIssue #239または設計監査メモへ残す。新しい指摘の型があればchecklistへ追記する
- [ ] 修正が必要なら最初の修正Issueまたは実装Issueを起票する。チケットレビューを最低3回行い、3回目でもクリティカルでなければ実装へ進める運用を明記する。変更不要ならその理由をIssue #239へ書く
- [ ] Issue #239へ確定コメントを残す。何が確定し、何を対象外へ残したか、次のIssueは何かを書く
- [ ] 設計が完了したら、このファイル先頭の `XHIGH_DESIGN_STATUS` を `COMPLETE` へ変え、完了日と証拠を書く。未完のまま実装エージェントへ渡さない
- [ ] handoff nodeを追加または更新する。必要ならHG-0106/HG-0205へ参照を足す
- [ ] 次のコマンドを通す
  ```bash
  python3 scripts/handoff_graph.py generate
  python3 scripts/handoff_graph.py check
  python3 scripts/handoff_graph.py selftest
  python3 scripts/check_content_definitions.py check
  python3 scripts/check_content_definitions.py selftest
  python3 scripts/check_save_schema.py check
  scripts/run-verification-gate.sh fast
  ```
- [ ] 明示pathだけcommitしてpushする

## 6. やってはいけないこと

- main/通常エージェントが結論を先取りしない
- 現行 `deviceKey` が実装済みだから「もう決まっている」と扱わない
- docs/23の「中身」を物理itemだけと決め打ちしない
- 容量リセット抜け道だけを見て、通常の移設や改装を不便にしない
- 所有者・投入者・device memory容量の主体を混同しない
- 名づけ版の容量×2を単なる数値ボーナスとして扱い、物語化の資格という正典意味を落とさない
- L3処理場まで同じkey規則を無条件で広げない
- 既存saveの配達recordをmigrationなしで捨てない
- `git add -A` を使わない
- Slackを使わない
- ADRを直接書き換えない。覆す場合は新ADR

## 7. 検証と品質基準

設計だけなら全件回帰は不要。ただしcontent schema/docs参照/lintへ触れた場合は対応lintを必須とする。codec/schema必須項目・保存schema・measurement contract・runtime game logicへ踏み込む場合は設計TODOの範囲外なので停止し、実装Issue側で全件通常/再起動回帰を必須にする。

レビューは少なくとも次の観点で1巡ずつ見る。

1. docs/23 §8.6の「中身」の文意
2. docs/75 §3.5/§3.17の暫定実装と正式化予定
3. 物理箱か流れの口かという物語意味
4. multiplayerの所有者/投入者と、他人投入による容量圧迫
5. L1/L2/名づけ版/L3のupgrade関係
6. active/custody/closed/degradedの容量計上
7. save schema migrationと既存record互換
8. 容量リセット抜け道と通常操作の両立
9. 面白さ（箱を壊す・運ぶ・名付ける行為に意味が出るか）

## 8. 成果物

完了時に少なくとも次があること。

1. 装置同一性と個別記憶の属し方を確定したdocs更新または設計正本
2. 必要な修正Issueまたは変更不要の根拠
3. Issue #239の確定コメント
4. このTODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了日・証拠
5. 新規または更新済みhandoff node
6. `STATE.md` 再生成結果
7. 必要なら設計レビュー監査メモ（`work/audits/` 配下、即commit）

## 9. mainセッションへの申し送り

main/通常エージェントは、このTODOが `COMPLETE` になるまでIssue #239の装置同一性、`deviceKey` 契約、置き直し/破壊/移設/upgrade時の記憶引き継ぎ、docs/23・docs/75の正典表現を変更しない。明確なbugや検証flakeは、意味を変えずに別Issueへ分けてよい。設計本体へ踏み込む修正はx-highへ返す。
