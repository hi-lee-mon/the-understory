# STATE.md — 引き継ぎブリーフ（生成ビュー）

<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

最終更新：2026-12-19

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
- [HG-0100](work/handoff/nodes/HG-0100-audit-2026-12-13-program.md) 第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する
- [HG-0113](work/handoff/nodes/HG-0113-asset-pipeline-integrity.md) 生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる（Issue #409）
- [HG-0339](work/handoff/nodes/HG-0339-s207-xhigh-design-todo.md) S2-07書物/図鑑器の保存設計をx-highが安全に再開・着地できるよう自己完結TODOを整備した（Issue #137/#173/#174/#175/#430、PR #431）
- [HG-0340](work/handoff/nodes/HG-0340-village-delivery-xhigh-design-todo.md) TX-VIL-LET04の村宛48h配達をx-highが設計できるよう自己完結TODOを整備した（Issue #362/#432、PR #433）
- [HG-0343](work/handoff/nodes/HG-0343-carry-provenance-xhigh-design-todo.md) Issue #139の携行証明/復路フィルタ設計をx-highへ渡す自己完結TODOを整備する（Issue #139/#439、PR #440）
- [HG-0341](work/handoff/nodes/HG-0341-xhigh-design-todo-guard.md) #399 TODOをmainへ揃え、x-high設計TODOの索引・status・完了証拠をfast gateで検査する（Issue #434、PR #435）
- [HG-0201](work/handoff/nodes/HG-0201-s207-suspended-design.md) S2-07設計はブランチ保存済み。x-highが現行mainへ安全に着地するための自己完結TODOを整備済み（Issue #137/#173/#174/#175）

## 次に進める順序
1. [HG-0112](work/handoff/nodes/HG-0112-release-security-package.md) 公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える
2. [HG-0205](work/handoff/nodes/HG-0205-s2-remaining-followups.md) S2-08/09/13とN-DEV-301/N-ECO-301は監査フォロー後に順序再評価する。S2-09はx-high TODO待ち、S2-07とは分けて追跡する（Issue #138/#139/#157/#160/#171）
3. [HG-0203](work/handoff/nodes/HG-0203-future-workstreams.md) 音楽生成アプリ連携と宣伝Webサイトは将来ワークストリーム。公開・音制作フェーズまで優先しない（Issue #26/#27）
4. [HG-0204](work/handoff/nodes/HG-0204-txlf-lore-residual.md) Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる（Issue #179）
5. [HG-0208](work/handoff/nodes/HG-0208-legacy-state-approval-cleanup.md) 旧STATEに残る再設計方向の承認待ち表記や旧Issueクローズ判断を、現在有効な未決事項と陳腐化した記録へ分ける

## 未決事項・ブロック中
- [HG-0111](work/handoff/nodes/HG-0111-client-performance-verification.md) 手動計測packは整備済み。必須24行の実client計測はユーザー実施待ち（Issue #364、PR #365）
- [HG-0207](work/handoff/nodes/HG-0207-github-security-settings.md) dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionは所有者がGitHub設定で有効化する必要がある
- [HG-0202](work/handoff/nodes/HG-0202-approval-waiting-designs.md) Issue #39の没mob/没構造設計は要承認27件が残り、#289の予告頁マルチ選択もユーザー判断待ち。承認なしに正典確定や実装方針の確定へ進めない（Issue #39/#289）
- [HG-0206](work/handoff/nodes/HG-0206-environment-approval-waiting.md) 実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない

## 直近の変更
- [HG-0342](work/handoff/nodes/HG-0342-measurement-foreign-spatial-index.md) measurement foreign discoveryの毎tick全件scanを、prime意味を保つ構造世代cacheと中心cell indexへ置き換える（Issue #436、PR #437）
- [HG-0338](work/handoff/nodes/HG-0338-chapter2-initial-fog-clear.md) Chapter 2初期霧のgate clearがcell中心へ0件だった問題を、gate実幅データ・active cell検証・中心ヒットlintで修正した（Issue #428、PR #429）
- [HG-0337](work/handoff/nodes/HG-0337-startup-cpu-reduction.md) startup smokeだけcontrolled flat worldとC1限定JITで実行し、workers=2比較でCPU 70.3%削減を確認した（Issue #358/#421、PR #422/#423）
- [HG-0336](work/handoff/nodes/HG-0336-dependency-update-verification.md) ModDev 2.0.150とGradle 9.9.4を採用し、dependency verification metadataのclean再生成・Gradle本体checksum固定・fast gateの失敗伝播を固定する（Issue #419、PR #420）
- [HG-0335](work/handoff/nodes/HG-0335-measurement-registration-boundary.md) measurement実装class同梱を現行アルファ期の正式判断とし、公開buildではlistener/network/client登録を持たない hardened inclusion を固定する（Issue #415、PR #418）
- [HG-0334](work/handoff/nodes/HG-0334-verification-harness-separation.md) 公開jarからverify classと検証専用contentを外し、built jarだけの起動smokeとabsence lintで製品分離を固定する（Issue #413、PR #414）
- [HG-0333](work/handoff/nodes/HG-0333-release-package-metadata.md) 公開jarの版数・命名・mods metadata・LICENSE/第三者表記を正典へ揃え、build済みjar検査をfast/standard gateへ接続する（Issue #411、PR #412）
- [HG-0332](work/handoff/nodes/HG-0332-generated-asset-provenance.md) 生成assetの作者・入力・出力をmanifestへ集約し、Ogg正規化とCI toolchain pinで再生成byte一致を機械確認する（Issue #409、PR #410）
- [HG-0331](work/handoff/nodes/HG-0331-review-checklist-sync-guard.md) checkbox本文と更新記録のIDを双方向lintで同期し、review_context抽出の静かな欠落を防ぐ（Issue #406、PR #408）
- [HG-0330](work/handoff/nodes/HG-0330-pure-unit-test-foundation.md) server/bootstrapなしのJUnit層で保存schema migration・unknown field保全・配置ID migration・配置索引/座標解決・転移FX時間軸を秒単位に検証する（Issue #340/#426、PR #407/#427）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
