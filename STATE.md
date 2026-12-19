# STATE.md — 引き継ぎブリーフ（生成ビュー）

<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

最終更新：2026-12-19

## 使い方
- 正本は `work/handoff/nodes/` のノード群。STATE.md は読みやすい生成ビュー。
- セッション開始時はこのファイルを読み、担当範囲に関係するノードだけを `work/handoff/INDEX.md` から辿る。node詳細を開く前に `python3 scripts/handoff_graph.py brief HG-0108` で固定3項目を読める。
- セッション終了時はノードを追加/更新し、`python3 scripts/handoff_graph.py generate` を実行してSTATEと索引を再生成し、`check`/`selftest` を通す。

## 現在のフェーズ
- [HG-0002](work/handoff/nodes/HG-0002-current-phase.md) Phase 1の垂直スライス実装中。第2章C2-08報酬/羅針盤強化/素材経済まで完了し、次はC2-09音/演出/measurement/性能の最終polish

## プロジェクト概要
- [HG-0001](work/handoff/nodes/HG-0001-project-overview.md) The Understoryは「棄てられたものの国」を舞台にするNeoForge次元MOD。章=配信エピソード、捨てる文法、個別/共有層、非言語誘導が柱

## 常時参照
- [HG-0003](work/handoff/nodes/HG-0003-operating-rules.md) AGENTS.mdのスクラム運用、レビューchecklist、改善メモ、リスク受入を使う。設計判断は推奨案つきで行う
- [HG-0004](work/handoff/nodes/HG-0004-verification-commands.md) 共通検証は scripts/run-verification-gate.sh fast/standard/full。VS回帰はjava直接起動が既定。ローカル要件はbash 5+とJava 21
- [HG-0005](work/handoff/nodes/HG-0005-risk-register-pointer.md) リスクの正本はdocs/42。Issue完了時・Phase境界・週次自己点検で受入/更新する
- [HG-0006](work/handoff/nodes/HG-0006-phase-boundary-risk-review.md) Phase移行や垂直スライス段境界ではdocs/42を全行棚卸しし、ブロッキング有無と残存リスクをユーザーへ提示する

## 現在の作業
- [HG-0100](work/handoff/nodes/HG-0100-audit-2026-12-13-program.md) 第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する
- [HG-0209](work/handoff/nodes/HG-0209-chapter2-slice-implementation.md) C2-01地形基盤・#373共通ゲート設計・#374 personal_instance修正・C2-02港構造生成・C2-03配置/配達・C2-04開封/霧/mob・C2-05 boss・C2-06結末/救出/村の手紙屋・C2-07返信/誤配・C2-08報酬/羅針盤強化/素材経済が完了。次はC2-09音/演出/measurement/性能の最終polish（Issue #372/#373/#374/#379/#385/#388/#391/#393/#395/#397/#140）

## 次に進める順序
1. [HG-0112](work/handoff/nodes/HG-0112-release-security-package.md) 公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える
2. [HG-0113](work/handoff/nodes/HG-0113-asset-pipeline-integrity.md) 生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる
3. [HG-0201](work/handoff/nodes/HG-0201-s207-suspended-design.md) S2-07設計はブランチ保存済み。監査フォロー後に、checklist以外の設計本体を安全に分解して戻る（Issue #137/#173/#174/#175）
4. [HG-0205](work/handoff/nodes/HG-0205-s2-remaining-followups.md) S2-08/09/13とN-DEV-301/N-ECO-301は監査フォロー後に順序再評価する。S2-07とは分けて追跡する（Issue #138/#139/#157/#160/#171）
5. [HG-0203](work/handoff/nodes/HG-0203-future-workstreams.md) 音楽生成アプリ連携と宣伝Webサイトは将来ワークストリーム。公開・音制作フェーズまで優先しない（Issue #26/#27）
6. [HG-0204](work/handoff/nodes/HG-0204-txlf-lore-residual.md) Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる（Issue #179）
7. [HG-0208](work/handoff/nodes/HG-0208-legacy-state-approval-cleanup.md) 旧STATEに残る再設計方向の承認待ち表記や旧Issueクローズ判断を、現在有効な未決事項と陳腐化した記録へ分ける

## 未決事項・ブロック中
- [HG-0111](work/handoff/nodes/HG-0111-client-performance-verification.md) 手動計測packは整備済み。必須24行の実client計測はユーザー実施待ち（Issue #364、PR #365）
- [HG-0207](work/handoff/nodes/HG-0207-github-security-settings.md) dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionは所有者がGitHub設定で有効化する必要がある
- [HG-0202](work/handoff/nodes/HG-0202-approval-waiting-designs.md) Issue #39の没mob/没構造設計は要承認27件が残り、#289の予告頁マルチ選択もユーザー判断待ち。承認なしに正典確定や実装方針の確定へ進めない（Issue #39/#289）
- [HG-0206](work/handoff/nodes/HG-0206-environment-approval-waiting.md) 実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない

## 直近の変更
- [HG-0324](work/handoff/nodes/HG-0324-chapter2-rewards-compass-economy.md) C2-08のboss報酬ORIGIN、羅針盤attunement、アフィニティ配達物案内、再取得、返信素材識別、VS-59を実装。次はC2-09音/演出/性能/最終polish（Issue #397、PR #398）
- [HG-0323](work/handoff/nodes/HG-0323-chapter2-letter-replies.md) C2-07の返信台帳、救出前投函の遅延返信、1日/FIFO、誤配、保存寿命/privacy、VS-58を実装。次はC2-08報酬/羅針盤強化/素材経済（Issue #395、PR #396）
- [HG-0322](work/handoff/nodes/HG-0322-chapter2-ending-letter-office.md) C2-06の結末綴じ、選択別世界差分、灯台守救出/移転、手紙屋開放、SER/NOMI/村報、VS-57を実装。次はC2-07返信/誤配/保存寿命（Issue #393、PR #394）
- [HG-0321](work/handoff/nodes/HG-0321-chapter2-unread-ship-boss.md) C2-05の3幕boss、wave供給、boss供給手紙、貨物室封鎖、F11配送、intermission/restart、VS-56を実装。全件回帰まで完了し、次はC2-06結末/救出/手紙屋（Issue #391、PR #392）
- [HG-0320](work/handoff/nodes/HG-0320-chapter2-letter-fog.md) C2-04の開封行為、共有霧cell、N-MOB-003、素材drop、VS-55を実装。全件回帰まで完了し、次はC2-05船ボス（Issue #388、PR #390）
- [HG-0319](work/handoff/nodes/HG-0319-chapter2-content-delivery.md) C2-03のEND/lore/素材/宝箱配置と章アフィニティ配達を実装。VS-54/全件回帰まで完了し、C2-04はHG-0320で完了した（Issue #385、PR #386）
- [HG-0318](work/handoff/nodes/HG-0318-chapter2-harbor-structures.md) C2-02の港・灯台・座礁船構造とgate foundationを実装。VS-53/全件回帰まで完了し、worldgen移行はR-58で監視（Issue #379/#356、PR #384）
- [HG-0317](work/handoff/nodes/HG-0317-verification-shutdown-settle.md) 検証serverの停止要求がchunk generation claimの解放を待ち、VS-28型の保存停止hangを防ぐ（Issue #356、PR #383）
- [HG-0316](work/handoff/nodes/HG-0316-schema-regression-evidence.md) main pushでもcommit関連PRまたはmerge件名からPR本文を解決し、schema変更の全件回帰証跡を検査する。ContentRegistries.javaも監視対象（Issue #380、PR #381）
- [HG-0315](work/handoff/nodes/HG-0315-free-chapter-access-gate.md) Issue #373のゲート設計はdocs/13 §4へ確定。地形常時生成・共有結末record判定・未クリア時コンテンツ非活性の共通ルール（Issue #373/#140）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
