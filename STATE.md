# STATE.md — 引き継ぎブリーフ（生成ビュー）

<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

最終更新：2026-12-20

## 使い方
- 正本は `work/handoff/nodes/` のノード群。STATE.md は読みやすい生成ビュー。
- セッション開始時はこのファイルを読み、担当範囲に関係するノードだけを `work/handoff/INDEX.md` から辿る。node詳細を開く前に `python3 scripts/handoff_graph.py brief HG-0108` で固定3項目を読める。
- セッション終了時はノードを追加/更新し、`python3 scripts/handoff_graph.py generate` を実行してSTATEと索引を再生成し、`check`/`selftest` を通す。

## 現在のフェーズ
- [HG-0002](work/handoff/nodes/HG-0002-current-phase.md) Phase 1の垂直スライス実装中。第2章はC2-09音/演出/measurement/性能最終polishまで完了し、次はIssue #399の章横断音楽stem基盤設計

## プロジェクト概要
- [HG-0001](work/handoff/nodes/HG-0001-project-overview.md) The Understoryは「棄てられたものの国」を舞台にするNeoForge次元MOD。章=配信エピソード、捨てる文法、個別/共有層、非言語誘導が柱

## 常時参照
- [HG-0003](work/handoff/nodes/HG-0003-operating-rules.md) AGENTS.mdのスクラム運用、レビューchecklist、改善メモ、リスク受入、x-high設計停止ゲートを使う。設計判断は推奨案つきで行う
- [HG-0004](work/handoff/nodes/HG-0004-verification-commands.md) 共通検証は scripts/run-verification-gate.sh fast/standard/full。純粋ロジックtestはGradle testでserverなし実行。VS回帰はjava直接起動が既定。ローカル要件はbash 5+とJava 21
- [HG-0005](work/handoff/nodes/HG-0005-risk-register-pointer.md) リスクの正本はdocs/42。Issue完了時・Phase境界・週次自己点検で受入/更新する
- [HG-0006](work/handoff/nodes/HG-0006-phase-boundary-risk-review.md) Phase移行や垂直スライス段境界ではdocs/42を全行棚卸しし、ブロッキング有無と残存リスクをユーザーへ提示する

## 現在の作業
- [HG-0376](work/handoff/nodes/HG-0376-reproducible-release-jar.md) 公開jarを同一source・同一toolchainでbyte再現できるようarchive設定と再build比較をstandard gateへ入れる（Issue #517、PR #518）
- [HG-0100](work/handoff/nodes/HG-0100-audit-2026-12-13-program.md) 第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する
- [HG-0113](work/handoff/nodes/HG-0113-asset-pipeline-integrity.md) 生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる（Issue #409/#511/#513）
- [HG-0339](work/handoff/nodes/HG-0339-s207-xhigh-design-todo.md) S2-07書物/図鑑器の保存設計をx-highが安全に再開・着地できるよう自己完結TODOを整備した（Issue #137/#173/#174/#175/#430、PR #431）
- [HG-0340](work/handoff/nodes/HG-0340-village-delivery-xhigh-design-todo.md) TX-VIL-LET04の村宛48h配達をx-highが設計できるよう自己完結TODOを整備した（Issue #362/#432、PR #433）
- [HG-0341](work/handoff/nodes/HG-0341-xhigh-design-todo-guard.md) #399 TODOをmainへ揃え、x-high設計TODOの索引・status・完了証拠をfast gateで検査する（Issue #434、PR #435）
- [HG-0201](work/handoff/nodes/HG-0201-s207-suspended-design.md) S2-07設計はブランチ保存済み。x-highが現行mainへ安全に着地するための自己完結TODOを整備済み（Issue #137/#173/#174/#175）

## 次に進める順序
1. [HG-0112](work/handoff/nodes/HG-0112-release-security-package.md) 公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える
2. [HG-0205](work/handoff/nodes/HG-0205-s2-remaining-followups.md) S2-08はHG-0359で完了。S2-09/13とN-DEV-301/N-ECO-301はx-high TODO待ち、S2-07とは分けて追跡する（Issue #139/#157/#160/#171）
3. [HG-0203](work/handoff/nodes/HG-0203-future-workstreams.md) 音楽生成アプリ連携と宣伝Webサイトは将来ワークストリーム。公開・音制作フェーズまで優先しない（Issue #26/#27）
4. [HG-0204](work/handoff/nodes/HG-0204-txlf-lore-residual.md) Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる（Issue #179/#471）

## 未決事項・ブロック中
- [HG-0111](work/handoff/nodes/HG-0111-client-performance-verification.md) 手動計測packは整備済み。必須24行の実client計測はユーザー実施待ち（Issue #364、PR #365）
- [HG-0207](work/handoff/nodes/HG-0207-github-security-settings.md) dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionは所有者がGitHub設定で有効化する必要がある
- [HG-0202](work/handoff/nodes/HG-0202-approval-waiting-designs.md) Issue #39の没mob/没構造設計は要承認27件が残り、#289の予告頁マルチ選択もユーザー判断待ち。承認なしに正典確定や実装方針の確定へ進めない（Issue #39/#289）
- [HG-0206](work/handoff/nodes/HG-0206-environment-approval-waiting.md) 実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない

## 直近の変更
- [HG-0375](work/handoff/nodes/HG-0375-font-harfbuzz-guard.md) font生成のoptional HarfBuzz差分をfast/standard検証で固定する（Issue #515、PR #516）
- [HG-0374](work/handoff/nodes/HG-0374-deterministic-font-generation.md) Rounded M+派生fontの入力分離・sha256固定・deterministic save・generated manifest登録を行う（Issue #513、PR #514）
- [HG-0373](work/handoff/nodes/HG-0373-static-asset-integrity.md) 生成対象外assetをstatic manifestへ分類し、全asset coverageとblockstates/model/font参照をfast gateで確認する（Issue #511、PR #512）
- [HG-0372](work/handoff/nodes/HG-0372-foreign-terrain-split.md) ForeignChunkServiceから地形生成・worldgen捕捉・地表scanをForeignSiteTerrainServiceへ分離し、公開APIとgameplay意味を保つ（Issue #508、PR #510）
- [HG-0371](work/handoff/nodes/HG-0371-improvement-memo-inventory.md) 改善メモ未対応4件を対応済/方針決定へ仕分け、公開jar分離の完了・音声/shader/巨大serviceの所有者を固定する（Issue #507、PR #509）
- [HG-0370](work/handoff/nodes/HG-0370-moonlit-floor-inscription.md) 祠の床刻印だけを立て看板から床面へ寝かせた永続TextDisplay系entityへ移し、旧生成看板は台帳位置だけ移行除去する（Issue #505、PR #506）
- [HG-0369](work/handoff/nodes/HG-0369-moonlit-core-hitbox.md) 小島の核だけrenderer倍率と同じentity hitboxへ揃え、clientも同期済み表示品componentから追随する（Issue #503、PR #504）
- [HG-0368](work/handoff/nodes/HG-0368-carry-visual-polish.md) 名付けの台を低い祭壇の独自model/当たり/選択形へし、携行品4種を形で分かれる専用textureへした（Issue #501、PR #502）
- [HG-0367](work/handoff/nodes/HG-0367-xhigh-branch-freshness.md) 継続ブランチ指定TODOでは設計前にそのブランチへmainを取り込む手順をqueueとlintへ固定した（Issue #499、PR #500）
- [HG-0366](work/handoff/nodes/HG-0366-review-context-process-scope.md) work/todo・work/audits・work/design・docs/42をprocess-handoff reviewへ届く境界へ揃えた（Issue #497、PR #498）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
