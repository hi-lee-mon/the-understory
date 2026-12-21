# STATE.md — 引き継ぎブリーフ（生成ビュー）

<!-- GENERATED FILE: do not edit directly. Edit or add a node in work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

最終更新：2026-12-21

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
- [HG-0399](work/handoff/nodes/HG-0399-crafting-death-loss-investigation.md) 作業台UI入力品が死亡時に消失する観測を精密再現し、bugではなく遺留物配置位置と確認位置のずれによるartifactと確定。vanilla CraftingMenu経路の回帰fixtureをVS-04へ追加し全経路を固定（Issue #587）
- [HG-0400](work/handoff/nodes/HG-0400-ending-visibility.md) epilogue visual（色の回帰）が予告頁UIへ隠れる問題を交付遅延で解消し、予告頁の初回表示を本文頁直開きへ、結末選択hintを対応ボタン直下へ修正。epilogue再生完了まで書物が開かないことをVS-26で固定（Issue #591）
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
- [HG-0398](work/handoff/nodes/HG-0398-gui-texture-canvas.md) vanilla blitの256x256 canvas仮定に合わせcontainer textureをpaddingし、拾得鍛錬台・名付けの台の装飾枠とスロットのずれを解消。gui texture layoutlintで再発を防ぐ（Issue #584、PR #586）
- [HG-0397](work/handoff/nodes/HG-0397-transfer-landing-safety.md) 転移着地後に頭部が窒息材へ埋まっていたら近傍の安全な空きへ再配置するpost-transfer検査を全転移経路へ入れ、初見窒息死の症状クラスを潰す（Issue #581、PR #583）
- [HG-0396](work/handoff/nodes/HG-0396-handoff-merge-driver.md) STATE.md/INDEX.mdのmerge conflictをmerge driver（conflict消去）とpost-merge hook（正しい再生成commit）の二段構成で自動解消する（Issue #579、PR #580）
- [HG-0395](work/handoff/nodes/HG-0395-water-crossing.md) 浜→月の森のbanked_bridge_flow土手を幅員拡大・嵩上げ・専用表面材で歩行維持できる渡りへ直し、正規ルート上の溺死を解消する（Issue #575、PR #577）
- [HG-0394](work/handoff/nodes/HG-0394-bin-insert-feedback.md) ゴミ箱の一括投入が初見で事故に見えないよう、tooltip事前期待・個数スケールの音/粒子feedbackで納得感を作る（Issue #562、PR #573）
- [HG-0393](work/handoff/nodes/HG-0393-glow-density.md) SalvageObjectEntityの無条件発光を距離cap（半径24・ヒステリシス6）へ変え、月の林39件同時発光の密度混乱を解消する（Issue #561、PR #571）
- [HG-0392](work/handoff/nodes/HG-0392-elder-placement.md) 月見翁の初期配置がカートグラフィーテーブルと樽へゼロクリアランスで挟まれ視覚埋没していた問題を、配置を小屋中央へ移して解消し、VS-23でクリアランスを構造固定する（Issue #560、PR #569）
- [HG-0391](work/handoff/nodes/HG-0391-font-readability.md) 歪み演出フォントfadedで描かれていた警告/hint/カウントをbodyへ切替え、oversampleを3.0へ上げて描画を鮮明化する（Issue #559、PR #567）
- [HG-0390](work/handoff/nodes/HG-0390-f11-visibility.md) boss戦P3で貨物室開放に気づけない問題を、封じられていた戸口（blockade位置）での開場粒子とF11在庫中の間欠粒子で解消する（Issue #558、PR #565）
- [HG-0389](work/handoff/nodes/HG-0389-memo-triage.md) 実client探索2回分の改善メモ17件をA:x-high(7)/B:main実装(6メモ→5Issue)/C:再現確認(2)/D:自然進行再検証(2)へ振り分け、B類をIssue #558-#562へ展開した（Issue #556/#557/#558/#559/#560/#561/#562、PR #563）

## 大きい履歴アーカイブ
- [HG-9001](work/handoff/nodes/HG-9001-state-2026-12-13.md) 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ

## 検証
- 構造検証：`python3 scripts/handoff_graph.py validate`
- 生成物一致：`python3 scripts/handoff_graph.py check`
- 先頭3項目selftest：`python3 scripts/handoff_graph.py selftest`
