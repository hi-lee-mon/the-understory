# STATE.md — 引き継ぎブリーフ（生成ビュー）

<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

最終更新：2026-12-26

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
- [HG-0414](work/handoff/nodes/HG-0414-music-direction-infrastructure.md) docs/80の音楽基盤——server意味状態directionとclient MusicDirector再生ミキシング。旧AmbientAudioService音楽直送経路を廃止（Issue #636）
- [HG-0415](work/handoff/nodes/HG-0415-boss01-stems-outro.md) boss01のintro/loop/outro stem化とserver outro runtime——開戦intro・復帰loop・完了outroの物語構造（Issue #639）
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
- [HG-0326](work/handoff/nodes/HG-0326-music-infrastructure-design.md) Issue #399の設計をx-highで完成。docs/80が実装正本、MUS-01〜06へ分割しMUS-01をIssue #636として起票。server意味状態/client再生ミキシング分離を確定（Issue #399/#636）
- [HG-0413](work/handoff/nodes/HG-0413-moonlight-service-split.md) 月光環境service680行をfacade＋4責務クラス（beast/roots/streaks/cycle）へ分割——公開APIとgameplay不変（Issue #633、PR #634）
- [HG-0412](work/handoff/nodes/HG-0412-heap-service-split.md) heap service837行をfacade＋4責務クラス（plots/aggregates/signs/physical-objects）へ分割——公開APIとgameplay不変（Issue #629、PR #631）
- [HG-0411](work/handoff/nodes/HG-0411-moonwolf-service-split.md) 月欠狼service817行をfacade＋3責務クラス（combat/reward/elder）へ分割——公開APIとgameplay不変（Issue #626、PR #628）
- [HG-0410](work/handoff/nodes/HG-0410-delivery-service-split.md) 配達service907行をfacade＋2責務クラス（targeting/reconcile）へ分割——公開APIとgameplay不変（Issue #621、PR #624）
- [HG-0409](work/handoff/nodes/HG-0409-placement-service-split.md) placement1015行をfacade＋5責務クラス（拾得物/環境文字/NPC/構造物/封じた手紙）へ分割——公開APIとgameplay不変（Issue #620、PR #622）
- [HG-0408](work/handoff/nodes/HG-0408-island-skeleton-split.md) 島骨格1238行をfacade＋4責務クラス（noise数学/汎用feature/漂着浜/月の森）へ分割——公開APIと地形生成結果は不変（Issue #617、PR #618）
- [HG-0407](work/handoff/nodes/HG-0407-nomi-service-split.md) ノミサービス1066行をfacade＋3責務クラス（lost-guidance/rescue/entity-lifecycle）へ分割——公開APIとgameplay不変（Issue #614、PR #615）
- [HG-0406](work/handoff/nodes/HG-0406-encounter-service-split.md) 座礁船bossサービス1470行をfacade＋4責務クラス（assault/cargo/supply/presentation）へ分割——公開APIとgameplay不変（Issue #611、PR #612）
- [HG-0405](work/handoff/nodes/HG-0405-forecast-gate-multi-chapter.md) chapter02結末の暗転/epilogueが古い予告頁で隠れるbugを修正——窓計算を全章対象へ・交付はtargetにつき1度・交付本文の頁を直接開く（Issue #606、PR #608）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
