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
- [HG-0337](work/handoff/nodes/HG-0337-startup-cpu-reduction.md) startup smokeだけcontrolled flat worldとC1限定JITへ切り替える設計を確定し、実装はIssue #421で行う（Issue #358/#421、PR #422）
- [HG-0100](work/handoff/nodes/HG-0100-audit-2026-12-13-program.md) 第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する
- [HG-0113](work/handoff/nodes/HG-0113-asset-pipeline-integrity.md) 生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる（Issue #409）

## 次に進める順序
1. [HG-0112](work/handoff/nodes/HG-0112-release-security-package.md) 公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える
2. [HG-0201](work/handoff/nodes/HG-0201-s207-suspended-design.md) S2-07設計はブランチ保存済み。監査フォロー後に、checklist以外の設計本体を安全に分解して戻る（Issue #137/#173/#174/#175）
3. [HG-0205](work/handoff/nodes/HG-0205-s2-remaining-followups.md) S2-08/09/13とN-DEV-301/N-ECO-301は監査フォロー後に順序再評価する。S2-07とは分けて追跡する（Issue #138/#139/#157/#160/#171）
4. [HG-0203](work/handoff/nodes/HG-0203-future-workstreams.md) 音楽生成アプリ連携と宣伝Webサイトは将来ワークストリーム。公開・音制作フェーズまで優先しない（Issue #26/#27）
5. [HG-0204](work/handoff/nodes/HG-0204-txlf-lore-residual.md) Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる（Issue #179）
6. [HG-0208](work/handoff/nodes/HG-0208-legacy-state-approval-cleanup.md) 旧STATEに残る再設計方向の承認待ち表記や旧Issueクローズ判断を、現在有効な未決事項と陳腐化した記録へ分ける

## 未決事項・ブロック中
- [HG-0111](work/handoff/nodes/HG-0111-client-performance-verification.md) 手動計測packは整備済み。必須24行の実client計測はユーザー実施待ち（Issue #364、PR #365）
- [HG-0207](work/handoff/nodes/HG-0207-github-security-settings.md) dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionは所有者がGitHub設定で有効化する必要がある
- [HG-0202](work/handoff/nodes/HG-0202-approval-waiting-designs.md) Issue #39の没mob/没構造設計は要承認27件が残り、#289の予告頁マルチ選択もユーザー判断待ち。承認なしに正典確定や実装方針の確定へ進めない（Issue #39/#289）
- [HG-0206](work/handoff/nodes/HG-0206-environment-approval-waiting.md) 実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない

## 直近の変更
- [HG-0336](work/handoff/nodes/HG-0336-dependency-update-verification.md) ModDev 2.0.150とGradle 9.9.4を採用し、dependency verification metadataのclean再生成・Gradle本体checksum固定・fast gateの失敗伝播を固定する（Issue #419、PR #420）
- [HG-0335](work/handoff/nodes/HG-0335-measurement-registration-boundary.md) measurement実装class同梱を現行アルファ期の正式判断とし、公開buildではlistener/network/client登録を持たない hardened inclusion を固定する（Issue #415、PR #418）
- [HG-0334](work/handoff/nodes/HG-0334-verification-harness-separation.md) 公開jarからverify classと検証専用contentを外し、built jarだけの起動smokeとabsence lintで製品分離を固定する（Issue #413、PR #414）
- [HG-0333](work/handoff/nodes/HG-0333-release-package-metadata.md) 公開jarの版数・命名・mods metadata・LICENSE/第三者表記を正典へ揃え、build済みjar検査をfast/standard gateへ接続する（Issue #411、PR #412）
- [HG-0332](work/handoff/nodes/HG-0332-generated-asset-provenance.md) 生成assetの作者・入力・出力をmanifestへ集約し、Ogg正規化とCI toolchain pinで再生成byte一致を機械確認する（Issue #409、PR #410）
- [HG-0331](work/handoff/nodes/HG-0331-review-checklist-sync-guard.md) checkbox本文と更新記録のIDを双方向lintで同期し、review_context抽出の静かな欠落を防ぐ（Issue #406、PR #408）
- [HG-0330](work/handoff/nodes/HG-0330-pure-unit-test-foundation.md) server/bootstrapなしのJUnit層で保存schema migrationとunknown field保全を秒単位に検証する（Issue #340、PR #407）
- [HG-0329](work/handoff/nodes/HG-0329-shutdown-async-settle.md) generation claim 0だけでなく生成task・保存・queue・lightingの静穏を確認してから検証serverを止める（Issue #404、PR #405）
- [HG-0328](work/handoff/nodes/HG-0328-ticktask-delay-inventory.md) 検証のTickTask delayをVerificationTickSchedulerへ置き換え、実待機と現在tick continuationを分けた（Issue #389、PR #403）
- [HG-0327](work/handoff/nodes/HG-0327-vs22-village-entity-section-wait.md) VS-22は村lifecycle監査域をentity-tickingへ明示し、entity section準備完了まで検証開始を待つ（Issue #382、PR #402）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
