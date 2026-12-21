# x-high TODO — Issue #557 実client探索playtest発見の体験設計論点10件

> このファイル1つを起点に、ローカルのx-highセッションがIssue #557の設計を再開できるようにする。対象は**10論点の正典照合と設計判断の確定まで**である。mainセッション側で論点の結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

対象Issue: #557（改善メモ批次——triageはIssue #556）
作成: 2026-12-21（実client探索プレイテスト2回分の振り分け結果）

## 0.0 他エージェント向け停止ゲート

**このファイルに挙がる10論点（招待状の転移儀式・初回導線・boss開封教示・wipe復帰提示・配達中の敵性・phase転換演出・金床改名の同一性）へ関わる正典文面・教示仕様・敵性ルールを変更するエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら該当の設計変更へ進まず停止する。**

例外：誤字修正やlint修正など意味を変えない変更は別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #557へ設計確定コメントがある
- 10論点それぞれについて、実装する/しない/文面調整のみ、の判断と根拠（正典参照付き）が記録されている
- 実装する論点は個別の実装Issueが起票されている

## このTODOの使い方

x-highセッションへこのファイルのpathを渡す。以下10件はすべて**初見体験の教示・導線・正典解釈**に関わる設計論点で、実装判断の前に正典（docs/）との照合が要る。1件ずつ完了させても、まとめて1つの体験設計パッケージとして扱ってもよい。設計が確定したものから個別の実装Issueを起票する。

## 論点1: 招待状TX-00-LET01のloreと身体操作のずれ（緊急度: 高）

- 観測: loreは「中に入って蓋を閉める」と案内するが、実操作は素手右クリックで即転移。物理的な進入・蓋操作は存在しない。BD-00-001の小幕身体操作とのずれ。
- 転移FX（暗転・4連音・90tick）自体は次元差し替えを跨ぐ段階再生で実装済みで実機確認済み。
- 論点: lore文面を実操作へ合わせるか、身体操作（進入→蓋を閉める）を実装するか。正典の転移儀式の解釈を含む。
- 参照: `mod/src/main/java/com/understory/client/TransferFxClient.java`、`mod/src/main/java/com/understory/trashbin/L2TrashBinBlock.java`

## 論点2: スポーン〜最初の「捨てる」までの導線（緊急度: 高）

- 観測: 新規worldスポーン直後にMOD固有の導線がなく、初見は通常Minecraftの採集へ流れる。招待状到着まで空白（L1レシピ解禁は#550で部分的に緩和済み——板材入手でレシピ本へ出るようになった）。
- 論点: 非言語誘導の正典意図と照合し、初回の捨てる行為へ至る導線の設計確認。正典は「教えすぎない」方針か。

## 論点3: boss戦の開封操作の教え方

- 観測: 「動くものは敵、止まったものは読める」は明快だが、右クリックで読む・静止が要る・被弾で中断される・何通読むかは伝わらず、chat一行で消える。F11の2段interaction自体は機能していた。
- 論点: 正典の教示設計（どこまで教えるか）との照合。

## 論点4: wipe後の復帰提示

- 観測: boss戦で死亡するとintermission化と甲板への復帰方角が提示されず、通常の死亡画面と村リスポーンだけ。初見では失敗終了かどうか分からない。
- 論点: 復帰提示を環境導線でやるか語りでやるか。

## 論点5: 配達フェーズ（DELIVERABLE）中の敵性

- 観測: P2完了後の最終配達の静かな段階で、残存/再出現したunread characterがplayerを接触死させた。
- コード事実（2026-12-21調査）: `enterP3Open`は`clearCombatActors`でarena+4以内のcharacterを`beginScatter`へ送り、投射物は消す。scatter状態は接触攻撃しない。しかしambient個体の敵性停止条件`shouldStopHostility`は霧晴れのみを見てboss状態を見ないため、(a)クリア時にarena+4の外にいた個体、(b)配達中に新規出現/流入した個体はFLYINGのまま接触攻撃する。配達者死亡は`reconcileF11`で貨物へ戻る設計済み——つまり配達中の死亡は設計が織り込み済みの可能性がある。
- 論点: 配達中の緊張（港の敵性は残る）は正典の意図か、それとも配達は静かな幕であるべきか。**正典解釈が必要な core 論点**。
- 参照: `UnreadShipEncounterService.enterP3Open/clearCombatActors`、`UnreadCharacterSwarmService.shouldStopHostility`、`UnreadCharacterEntity.tickFlying`

## 論点6: P1→P2転換の読み取り

- 観測: boss bar減少以外からphase転換が読み取れず、進んだのか壊れたのか判断しにくい。
- 論点: phase転換の幕/補助表示の要否（P3の開場演出はある——P1→P2にも要るか）。

## 論点7: vanilla金床での改名と死亡保持

- 観測: vanilla金床で命名済み拾得物を改名すると登録key（customName含有）が変わり、図鑑で再綴じするまで死亡保持が外れる。命名台経路はonTakeで自動再登録されるがvanilla金床は傍路。
- 論点: 正典意図（名＝同一性なら妥当か）の確認か、金床改名時の案内/再登録導線が要るか。

## 論点8: 発見補助の発光輪郭の距離意図（正典確認——Issue #561実装時に記録）

- 経緯: docs/14 §3 U1-Q3のトークン仕様（発光＋微粒子2チャネル必須）は呈示の定義で描画距離を定めないと解釈し、main側で距離cap（半径24＋ヒステリシス6）を実装済み（#561）。
- 論点: 「無制限の壁透過輪郭こそが発見補助の意図だったか」の正典確認。意図が無制限なら距離capの再検討、意図が近傍支援なら現状追認。正典解釈なのでx-highで確定する。
- 参照: `SalvageObjectEntity`（GLOW_RADIUS）、`docs/14_items_crafting.md` §3

## 論点9: item tooltipへ操作説明を載せる方針の正典確認（Issue #562実装時に記録）

- 経緯: #562でbin itemへ「一度にまとめて入る」の操作説明tooltipを載せた。非言語導線の正典と照合し、操作の事前期待をitem tooltipで教える方針の可否を確認する論点。
- main側の判断（暫定）: 操作事実のみで投入先や仕掛けを匂わせない文に限定すれば正典の非言語導線へ抵触しない——この暫定解釈の確認。
- 参照: `BinBlockItem`、`docs/45_nonverbal_guidance.md`

## 論点10: moving lettersの殺傷圧と初見の回避可否（緊急度: 中——C類メモ2026-12-21数値確定版）

- 観測（boss戦playtest）: moving lettersの殺傷圧が高く、静止読み取りと相まって初見は予告を学ぶ前に死にやすい印象。
- コード事実（2026-12-21監査——音あり環境での再現確認を数値監査へ転換）:
  - contact_damage 2.0（1ハート）/hit、個体毎cooldown 20tick。group 5〜8体（molder+2）が同時襲来——理論上は接触継続で毎秒複数hit、無装甲20hpは数秒で死ぬ
  - 速度: homing 0.16〜0.19/tick＋clamp 0.28/tick（≈5.6 b/s＝player sprint速度と同じ）。徒歩（4.3 b/s）では逃げ切れず、sprintでやっと比肩——港はcargo mazeで直線逃げも難しい
  - hp 8/体——木剣（4）で2発。5〜8体の群れを捌きながらの戦闘は初見装備では重い
  - 音telegraph: MOB_LETTERS_SWARMがhostile飛行中4秒毎に再生される（音量0.38〜0.52）——接近の空間音警告は**存在する**。ただし接触攻撃自体にwind-upや個別予告音はなく、命中は即時
- 論点: この殺傷圧は正典の意図する緊張か。初見が「予告を学ぶ前に死ぬ」のを防ぐ余地（初回遭遇の群れサイズ段階・接触前の接近音・ダメージ前の予備動作）を設計に入れるか。論点5（配達中の敵性）と同じ港の敵性体系なので、併せて決めると一貫する。
- 参照: `UnreadCharacterEntity.tickFlying`、`chapter_fog_rules.json`（mob節）、`UnreadCharacterSwarmService`

## 完了条件

- 各論点について正典照合済みの設計判断（実装する/しない/文面調整のみ）が記録され、実装するものは個別Issue化される
- `XHIGH_DESIGN_STATUS: COMPLETE` へ更新
