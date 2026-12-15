# STATE.md — 引き継ぎブリーフ（生成ビュー）

<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

最終更新：2026-12-15

## 使い方
- 正本は `work/handoff/nodes/` のノード群。STATE.md は読みやすい生成ビュー。
- セッション開始時はこのファイルを読み、担当範囲に関係するノードだけを `work/handoff/INDEX.md` から辿る。node詳細を開く前に `python3 scripts/handoff_graph.py brief HG-0108` で固定3項目を読める。
- セッション終了時はノードを追加/更新し、`python3 scripts/handoff_graph.py generate` を実行してSTATEと索引を再生成し、`check`/`selftest` を通す。

## 現在のフェーズ
- [HG-0002](work/handoff/nodes/HG-0002-current-phase.md) Phase 1の垂直スライス実装中。監査の土台修正はhandoff graph schema v2まで完了し、次は章量産基盤HG-0108を優先する

## プロジェクト概要
- [HG-0001](work/handoff/nodes/HG-0001-project-overview.md) The Understoryは「棄てられたものの国」を舞台にするNeoForge次元MOD。章=配信エピソード、捨てる文法、個別/共有層、非言語誘導が柱

## 常時参照
- [HG-0003](work/handoff/nodes/HG-0003-operating-rules.md) AGENTS.mdのスクラム運用、レビューchecklist、改善メモ、リスク受入を使う。設計判断は推奨案つきで行う
- [HG-0004](work/handoff/nodes/HG-0004-verification-commands.md) 共通検証は scripts/run-verification-gate.sh fast/standard/full。個別調査は VERIFY=vsXX や run-vs-regression.sh を使う
- [HG-0005](work/handoff/nodes/HG-0005-risk-register-pointer.md) リスクの正本はdocs/42。Issue完了時・Phase境界・週次自己点検で受入/更新する
- [HG-0006](work/handoff/nodes/HG-0006-phase-boundary-risk-review.md) Phase移行や垂直スライス段境界ではdocs/42を全行棚卸しし、ブロッキング有無と残存リスクをユーザーへ提示する

## 現在の作業
- [HG-0100](work/handoff/nodes/HG-0100-audit-2026-12-13-program.md) 第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する
- [HG-0108](work/handoff/nodes/HG-0108-chapter-production-base.md) 章schema v2・共通章状態・結末adapter/effect・村書物/予告・宝箱lootを7実装Issueで整え、第2章をデータ追加中心で作れるようにする（Issue #281/#282/#283/#284/#285/#286/#287/#288/#289/#140、PR #290/#291/#292/#293/#294/#295/#296/#297/#298/#299/#300/#301）

## 次に進める順序
1. [HG-0109](work/handoff/nodes/HG-0109-traceability-accessibility-ux.md) 正典IDトレーサビリティ、docs/63コンフィグ、UI/UX事前レビューとshader検証を量産前に整える
2. [HG-0110](work/handoff/nodes/HG-0110-multiplayer-owner-privacy-pattern.md) 所有者限定データ・容器・UIを追加するたびに穴が出ないよう、同期/操作/描画の雛形とlintを作る
3. [HG-0111](work/handoff/nodes/HG-0111-client-performance-verification.md) FPS/frame time/VRAM/実体数とshader 3系統+Distant Horizonsの検証行列を作る
4. [HG-0112](work/handoff/nodes/HG-0112-release-security-package.md) 公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える
5. [HG-0113](work/handoff/nodes/HG-0113-asset-pipeline-integrity.md) 生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる
6. [HG-0201](work/handoff/nodes/HG-0201-s207-suspended-design.md) S2-07設計はブランチ保存済み。監査フォロー後に、checklist以外の設計本体を安全に分解して戻る（Issue #137/#173/#174/#175）
7. [HG-0205](work/handoff/nodes/HG-0205-s2-remaining-followups.md) S2-08/09/13とN-DEV-301/N-ECO-301は監査フォロー後に順序再評価する。S2-07とは分けて追跡する（Issue #138/#139/#157/#160/#171）
8. [HG-0203](work/handoff/nodes/HG-0203-future-workstreams.md) 音楽生成アプリ連携と宣伝Webサイトは将来ワークストリーム。公開・音制作フェーズまで優先しない（Issue #26/#27）
9. [HG-0204](work/handoff/nodes/HG-0204-txlf-lore-residual.md) Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる（Issue #179）
10. [HG-0208](work/handoff/nodes/HG-0208-legacy-state-approval-cleanup.md) 旧STATEに残る再設計方向の承認待ち表記や旧Issueクローズ判断を、現在有効な未決事項と陳腐化した記録へ分ける

## 未決事項・ブロック中
- [HG-0200](work/handoff/nodes/HG-0200-chapter2-gate.md) Issue #140の第2章設計は、章量産基盤ができるまで開始しない（Issue #140）
- [HG-0207](work/handoff/nodes/HG-0207-github-security-settings.md) dependency alerts・Dependabot security updates・private vulnerability reportingはAPI権限不足のため所有者がGitHub設定で有効化する必要がある
- [HG-0202](work/handoff/nodes/HG-0202-approval-waiting-designs.md) Issue #39の没mob/没構造設計は要承認27件が残り、#289の予告頁マルチ選択もユーザー判断待ち。承認なしに正典確定や実装方針の確定へ進めない（Issue #39/#289）
- [HG-0206](work/handoff/nodes/HG-0206-environment-approval-waiting.md) 実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない

## 直近の変更
- [HG-0305](work/handoff/nodes/HG-0305-handoff-node-quickread.md) schema v2とbrief/selftestを導入し、全node先頭から前提・残リスク・次行動だけを読めるようにした（Issue #278、PR #279）
- [HG-0304](work/handoff/nodes/HG-0304-measurement-event-contract.md) 48 eventのdata field契約を機械可読化し、fast gate・measurement runtime fixture・posthoc appendで実装語彙と集計consumerのずれを止める（Issue #275、PR #276）
- [HG-0303](work/handoff/nodes/HG-0303-verification-gates.md) 検証をfast/standard/fullへ分け、CIはstandard相当を1コマンドで実行する。fullは明示選択した長時間回帰とする（Issue #272、PR #273）
- [HG-0302](work/handoff/nodes/HG-0302-handoff-graph-implementation.md) STATE肥大化を止めるため、ノード正本・生成STATE/INDEX・validate/generate/check scriptを導入した（Issue #180、PR #181）
- [HG-0107](work/handoff/nodes/HG-0107-measurement-jsonl-logger.md) Issue #244〜#252 HG-0107a〜hとNAV-01が完了。48 event計測とcontract fixtureを土台に、次は章量産基盤へ進む（Issue #243/#244/#245/#246/#247/#248/#249/#250/#251/#252、PR #253/#254/#256/#258/#260/#262/#264/#266/#268/#270）
- [HG-0106](work/handoff/nodes/HG-0106-persistent-data-lifecycle.md) heap統計・discardHistory ring・placement世代圧縮・canonical graceful degradation・terminal truth compressionを完了した（Issue #225/#226/#227/#228/#229/#230、PR #231/#232/#234/#236/#238/#241）
- [HG-0105](work/handoff/nodes/HG-0105-placement-indexing.md) 配置index化・検証配置分離・本番配置ID migrationを完了し、配置台帳の全件走査とID混在を解消した（Issue #214/#215/#216/#217、PR #218/#219/#221/#223）
- [HG-0301](work/handoff/nodes/HG-0301-review-checklist-repair.md) S2-07設計に混ざっていた再発防止項目の本文復元をPR #178でmainへ分離マージした（Issue #177、PR #178）
- [HG-0300](work/handoff/nodes/HG-0300-issue-triage-2026-12-13.md) 長期滞留Issueを完了・常時・将来・判断待ちへ分類し、14件をクローズ。TX-LF残件はIssue #179へ分離（Issue #33/#179）
- [HG-0104](work/handoff/nodes/HG-0104-persistent-entity-lifecycle.md) 共通基盤・拾得表示・固定NPC/待ちぼうけの獣・環境物語・foreign表示を移行し、hidden/chunk再読込/次元往復/再起動の回帰を固定した（Issue #201/#202/#203/#204、PR #205/#206/#210/#212）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
