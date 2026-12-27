# Handoff Graph Index

<!-- GENERATED FILE: do not edit directly. Edit work/handoff/nodes/ and run `python3 scripts/handoff_graph.py generate`. -->

正本は `work/handoff/nodes/`。この索引は必要なノードを選ぶための生成ビュー。個別nodeの再開判断は `python3 scripts/handoff_graph.py brief HG-0108` で固定3項目だけを先に読む。

## Active

| ID | type | priority | summary | refs | links |
|---|---|---:|---:|---|---|
| [HG-0001](nodes/HG-0001-project-overview.md) | orientation | 1 | The Understoryは「棄てられたものの国」を舞台にするNeoForge次元MOD。章=配信エピソード、捨てる文法、個別/共有層、非言語誘導が柱 |  | next→HG-0002 |
| [HG-0002](nodes/HG-0002-current-phase.md) | phase | 2 | Phase 1の垂直スライス実装中。第2章はC2-09音/演出/measurement/性能最終polishまで完了し、次はIssue #399の章横断音楽stem基盤設計 |  | references→HG-0001 next→HG-0100 |
| [HG-0003](nodes/HG-0003-operating-rules.md) | workflow | 3 | AGENTS.mdのスクラム運用、レビューchecklist、改善メモ、リスク受入、x-high設計停止ゲートを使う。設計判断は推奨案つきで行う |  | references→HG-0001 |
| [HG-0004](nodes/HG-0004-verification-commands.md) | verification | 4 | 共通検証は scripts/run-verification-gate.sh fast/standard/full。純粋ロジックtestはGradle testでserverなし実行。VS回帰はjava直接起動が既定。ローカル要件はbash 5+とJava 21 |  | references→HG-0003 |
| [HG-0005](nodes/HG-0005-risk-register-pointer.md) | risk | 5 | リスクの正本はdocs/42。Issue完了時・Phase境界・週次自己点検で受入/更新する | Issue #7 | references→HG-0003 |
| [HG-0006](nodes/HG-0006-phase-boundary-risk-review.md) | workflow | 6 | Phase移行や垂直スライス段境界ではdocs/42を全行棚卸しし、ブロッキング有無と残存リスクをユーザーへ提示する | Issue #7 | part_of→HG-0003 references→HG-0005 |
| [HG-0100](nodes/HG-0100-audit-2026-12-13-program.md) | audit | 10 | 第2章量産前の17件の構造問題を、監査レポート末尾の推奨順に従って分割対応する |  | part_of→HG-0002 next→HG-0111 |
| [HG-0113](nodes/HG-0113-asset-pipeline-integrity.md) | verification | 130 | 生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる | Issue #409/#511/#513 | part_of→HG-0100 references→HG-0112 references→HG-0206 references→HG-0373 references→HG-0374 |
| [HG-0339](nodes/HG-0339-s207-xhigh-design-todo.md) | workstream | 140 | S2-07書物/図鑑器の保存設計をx-highが安全に再開・着地できるよう自己完結TODOを整備した | Issue #137/#173/#174/#175/#430、PR #431 | part_of→HG-0201 references→HG-0003 references→HG-0325 |
| [HG-0340](nodes/HG-0340-village-delivery-xhigh-design-todo.md) | workstream | 141 | TX-VIL-LET04の村宛48h配達をx-highが設計できるよう自己完結TODOを整備した | Issue #362/#432、PR #433 | part_of→HG-0205 references→HG-0310 references→HG-0309 references→HG-0323 |
| [HG-0341](nodes/HG-0341-xhigh-design-todo-guard.md) | implementation | 142 | #399 TODOをmainへ揃え、x-high設計TODOの索引・status・完了証拠をfast gateで検査する | Issue #434、PR #435 | part_of→HG-0003 references→HG-0339 references→HG-0340 |

## Pending

| ID | type | priority | summary | refs | links |
|---|---|---:|---:|---|---|
| [HG-0420](nodes/HG-0420-s207-implementation.md) | workstream | 60 | S2-07設計（docs/75 §3.44）の実装。#173構造/交付/ロック→#174動的節/fallback→#175手記装丁の順 | Issue #173/#174/#175 | depends_on→HG-0201 references→HG-0003 |
| [HG-0112](nodes/HG-0112-release-security-package.md) | release | 120 | 公開用jar・依存同梱・署名/配布形態・デバッグ機能の公開漏れを公開前ゲートとして整える |  | part_of→HG-0100 depends_on→HG-0111 next→HG-0113 |
| [HG-0205](nodes/HG-0205-s2-remaining-followups.md) | workstream | 155 | S2-08はHG-0359で完了。S2-09/13とN-DEV-301/N-ECO-301はx-high TODO待ち、S2-07とは分けて追跡する | Issue #139/#157/#160/#171 | part_of→HG-0002 depends_on→HG-0101 references→HG-0201 references→HG-0343 references→HG-0344 references→HG-0345 references→HG-0346 references→HG-0359 |
| [HG-0203](nodes/HG-0203-future-workstreams.md) | workstream | 170 | 音楽生成アプリ連携と宣伝Webサイトは将来ワークストリーム。公開・音制作フェーズまで優先しない | Issue #26/#27 | part_of→HG-0002 depends_on→HG-0112 |
| [HG-0204](nodes/HG-0204-txlf-lore-residual.md) | workstream | 180 | Issue #37から分離したTX-LF系実文はIssue #179で追跡し、次領域ロア実装前にdocs/52へ着地させる | Issue #179/#471 | part_of→HG-0002 references→HG-0200 references→HG-0355 |

## Blocked

| ID | type | priority | summary | refs | links |
|---|---|---:|---:|---|---|
| [HG-0111](nodes/HG-0111-client-performance-verification.md) | verification | 110 | 手動計測packは整備済み。必須24行の実client計測はユーザー実施待ち | Issue #364、PR #365 | part_of→HG-0100 depends_on→HG-0110 next→HG-0112 |
| [HG-0207](nodes/HG-0207-github-security-settings.md) | release | 150 | dependency alerts・Dependabot security updates・private vulnerability reporting・main branch protectionは所有者がGitHub設定で有効化する必要がある |  | part_of→HG-0112 |
| [HG-0202](nodes/HG-0202-approval-waiting-designs.md) | decision | 160 | Issue #39の没mob/没構造設計は要承認27件が残り、#289の予告頁マルチ選択もユーザー判断待ち。承認なしに正典確定や実装方針の確定へ進めない | Issue #39/#289 | part_of→HG-0002 references→HG-0109 |
| [HG-0206](nodes/HG-0206-environment-approval-waiting.md) | decision | 160 | 実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない |  | part_of→HG-0002 references→HG-0004 |

## Completed

| ID | type | priority | summary | refs | links |
|---|---|---:|---:|---|---|
| [HG-0326](nodes/HG-0326-music-infrastructure-design.md) | decision | 1 | Issue #399の設計をx-highで完成。docs/80が実装正本、MUS-01〜06へ分割しMUS-01をIssue #636として起票。server意味状態/client再生ミキシング分離を確定 | Issue #399/#636 | references→HG-0325 references→HG-0209 |
| [HG-0309](nodes/HG-0309-ser10-villager-reactions.md) | implementation | 2 | 村内L1/L2投入へのSER10反応はPR #361で完了。共同箱側はHG-0310/PR #363 | Issue #354/#359/#360、PR #361 | references→HG-0109 |
| [HG-0310](nodes/HG-0310-common-discard-routing.md) | implementation | 2 | 共同箱投入を共同の捨て場へ届ける。LET04の48h村宛配達はIssue #362へ分離 | Issue #354/#360/#362、PR #363 | references→HG-0309 |
| [HG-0311](nodes/HG-0311-ser08-edge-resident-visitor.md) | implementation | 2 | edge_resident_visitorを0〜1の稀滞在として実装。SER08対話・退去・周期またぎ防止まで完了 | Issue #354/#366、PR #367 | references→HG-0309 |
| [HG-0312](nodes/HG-0312-ser09-nameless-resident.md) | implementation | 2 | nameless_residentを聞き役の場の受付として実装。SER09対話・2点巡回・個人面識schema v2まで完了 | Issue #354/#368、PR #369 | references→HG-0309 references→HG-0311 |
| [HG-0313](nodes/HG-0313-ser12-edge-dump-keeper.md) | implementation | 2 | edge_dump_keeperを現実側の共有縁の地へ実装。3日周期の稀滞在・SER12対話・退去/畳み替えまで完了 | Issue #354/#370、PR #371 | references→HG-0311 references→HG-0312 |
| [HG-0314](nodes/HG-0314-ending-fragment-personal-instance.md) | implementation | 2 | personal_instance layerを導入し、Chapter 1 END01〜04を未取得者全員が拾える個別取得へ修正。全件回帰まで完了 | Issue #374/#140、PR #377 | part_of→HG-0209 references→HG-0108 |
| [HG-0315](nodes/HG-0315-free-chapter-access-gate.md) | decision | 2 | Issue #373のゲート設計はdocs/13 §4へ確定。地形常時生成・共有結末record判定・未クリア時コンテンツ非活性の共通ルール | Issue #373/#140 | part_of→HG-0209 |
| [HG-0318](nodes/HG-0318-chapter2-harbor-structures.md) | implementation | 2 | C2-02の港・灯台・座礁船構造とgate foundationを実装。VS-53/全件回帰まで完了し、worldgen移行はR-58で監視 | Issue #379/#356、PR #384 | part_of→HG-0209 implements→HG-0315 references→HG-0317 |
| [HG-0319](nodes/HG-0319-chapter2-content-delivery.md) | implementation | 2 | C2-03のEND/lore/素材/宝箱配置と章アフィニティ配達を実装。VS-54/全件回帰まで完了し、C2-04はHG-0320で完了した | Issue #385、PR #386 | part_of→HG-0209 implements→HG-0315 references→HG-0318 references→HG-0314 |
| [HG-0320](nodes/HG-0320-chapter2-letter-fog.md) | implementation | 2 | C2-04の開封行為、共有霧cell、N-MOB-003、素材drop、VS-55を実装。全件回帰まで完了し、次はC2-05船ボス | Issue #388、PR #390 | part_of→HG-0209 references→HG-0319 implements→HG-0315 |
| [HG-0321](nodes/HG-0321-chapter2-unread-ship-boss.md) | implementation | 2 | C2-05の3幕boss、wave供給、boss供給手紙、貨物室封鎖、F11配送、intermission/restart、VS-56を実装。全件回帰まで完了し、次はC2-06結末/救出/手紙屋 | Issue #391、PR #392 | part_of→HG-0209 references→HG-0320 implements→HG-0315 |
| [HG-0322](nodes/HG-0322-chapter2-ending-letter-office.md) | implementation | 2 | C2-06の結末綴じ、選択別世界差分、灯台守救出/移転、手紙屋開放、SER/NOMI/村報、VS-57を実装。次はC2-07返信/誤配/保存寿命 | Issue #393、PR #394 | part_of→HG-0209 references→HG-0321 implements→HG-0315 |
| [HG-0323](nodes/HG-0323-chapter2-letter-replies.md) | implementation | 2 | C2-07の返信台帳、救出前投函の遅延返信、1日/FIFO、誤配、保存寿命/privacy、VS-58を実装。次はC2-08報酬/羅針盤強化/素材経済 | Issue #395、PR #396 | part_of→HG-0209 references→HG-0322 implements→HG-0315 |
| [HG-0324](nodes/HG-0324-chapter2-rewards-compass-economy.md) | implementation | 2 | C2-08のboss報酬ORIGIN、羅針盤attunement、アフィニティ配達物案内、再取得、返信素材識別、VS-59を実装。次はC2-09音/演出/性能/最終polish | Issue #397、PR #398 | part_of→HG-0209 references→HG-0323 implements→HG-0315 |
| [HG-0325](nodes/HG-0325-chapter2-final-polish.md) | implementation | 2 | C2-09完了。Chapter2 canonical音と港ambient、measurement trigger/scene、VS-60統合検証を実装し、第2章垂直スライス実装列を完了した | Issue #400、PR #401 | part_of→HG-0209 references→HG-0324 implements→HG-0315 |
| [HG-0338](nodes/HG-0338-chapter2-initial-fog-clear.md) | implementation | 2 | Chapter 2初期霧のgate clearがcell中心へ0件だった問題を、gate実幅データ・active cell検証・中心ヒットlintで修正した | Issue #428、PR #429 | references→HG-0320 part_of→HG-0209 |
| [HG-0359](nodes/HG-0359-portable-container-ui-capacity.md) | implementation | 2 | 携行品の容量表示・部分収納・vanilla bundle互換を、共有計上規則で一致させた | Issue #138、PR #485 | part_of→HG-0205 references→HG-0101 |
| [HG-0360](nodes/HG-0360-death-transient-loss.md) | implementation | 2 | 画面を開いたまま国で死んでも、カーソルと2x2クラフト入力が同じ死亡喪失計算へ乗るようにした | Issue #486、PR #487 | references→HG-0359 references→HG-0205 |
| [HG-0361](nodes/HG-0361-weekly-risk-review.md) | audit | 2 | 週次点検でR-30/R-31/R-54の発火、R-03/R-07/R-23の確率低下、R-10 close、R-65追加を記録した | Issue #7、PR #488 | references→HG-0202 references→HG-0112 |
| [HG-0362](nodes/HG-0362-pr-review-evidence.md) | implementation | 2 | standard変更PRで独立/実装レビュー記録またはユーザー承認豁免をCIが確認し、空のmarkerでは通さないようにした | Issue #489、PR #490 | references→HG-0361 references→HG-0207 |
| [HG-0363](nodes/HG-0363-review-evidence-event-payload.md) | implementation | 2 | pr-review-evidence workflowがPR本文をenvへ置かず、GitHub event payloadから読むようにした | Issue #491、PR #492 | references→HG-0362 references→HG-0207 |
| [HG-0364](nodes/HG-0364-xhigh-queue.md) | implementation | 2 | 14件のx-high設計TODOをローカルx-highへ順に渡すため、推奨順・lane・コピー用prompt・queue lintを整備した | Issue #493、PR #494 | references→HG-0361 |
| [HG-0365](nodes/HG-0365-xhigh-queue-bootstrap.md) | implementation | 2 | x-high queueをpath 1つで渡せる起動文書へ強化し、先頭INCOMPLETEを1件だけ選ばせる運用をlintで固定した | Issue #495、PR #496 | references→HG-0364 |
| [HG-0366](nodes/HG-0366-review-context-process-scope.md) | implementation | 2 | work/todo・work/audits・work/design・docs/42をprocess-handoff reviewへ届く境界へ揃えた | Issue #497、PR #498 | references→HG-0365 |
| [HG-0367](nodes/HG-0367-xhigh-branch-freshness.md) | implementation | 2 | 継続ブランチ指定TODOでは設計前にそのブランチへmainを取り込む手順をqueueとlintへ固定した | Issue #499、PR #500 | references→HG-0366 |
| [HG-0368](nodes/HG-0368-carry-visual-polish.md) | implementation | 2 | 名付けの台を低い祭壇の独自model/当たり/選択形へし、携行品4種を形で分かれる専用textureへした | Issue #501、PR #502 | references→HG-0359 |
| [HG-0369](nodes/HG-0369-moonlit-core-hitbox.md) | implementation | 2 | 小島の核だけrenderer倍率と同じentity hitboxへ揃え、clientも同期済み表示品componentから追随する | Issue #503、PR #504 | references→HG-0205 |
| [HG-0370](nodes/HG-0370-moonlit-floor-inscription.md) | implementation | 2 | 祠の床刻印だけを立て看板から床面へ寝かせた永続TextDisplay系entityへ移し、旧生成看板は台帳位置だけ移行除去する | Issue #505、PR #506 | references→HG-0205 references→HG-0369 |
| [HG-0371](nodes/HG-0371-improvement-memo-inventory.md) | audit | 2 | 改善メモ未対応4件を対応済/方針決定へ仕分け、公開jar分離の完了・音声/shader/巨大serviceの所有者を固定する | Issue #507、PR #509 | references→HG-0111 references→HG-0112 |
| [HG-0372](nodes/HG-0372-foreign-terrain-split.md) | implementation | 2 | ForeignChunkServiceから地形生成・worldgen捕捉・地表scanをForeignSiteTerrainServiceへ分離し、公開APIとgameplay意味を保つ | Issue #508、PR #510 | references→HG-0371 |
| [HG-0373](nodes/HG-0373-static-asset-integrity.md) | implementation | 2 | 生成対象外assetをstatic manifestへ分類し、全asset coverageとblockstates/model/font参照をfast gateで確認する | Issue #511、PR #512 | references→HG-0113 |
| [HG-0374](nodes/HG-0374-deterministic-font-generation.md) | implementation | 2 | Rounded M+派生fontの入力分離・sha256固定・deterministic save・generated manifest登録を行う | Issue #513、PR #514 | references→HG-0113 references→HG-0332 references→HG-0373 |
| [HG-0375](nodes/HG-0375-font-harfbuzz-guard.md) | implementation | 2 | font生成のoptional HarfBuzz差分をfast/standard検証で固定する | Issue #515、PR #516 | part_of→HG-0113 references→HG-0374 |
| [HG-0376](nodes/HG-0376-reproducible-release-jar.md) | implementation | 2 | 公開jarを同一source・同一toolchainでbyte再現できるようarchive設定と再build比較をstandard gateへ入れる | Issue #517、PR #518 | part_of→HG-0112 |
| [HG-0377](nodes/HG-0377-release-evidence-repro-gate.md) | implementation | 2 | tag署名用release evidence workflowで署名前にjar byte再現性を確認する | Issue #519、PR #520 | part_of→HG-0112 references→HG-0376 |
| [HG-0378](nodes/HG-0378-release-evidence-public-gates.md) | implementation | 2 | tag署名workflowでmeasurement公開gateとOSV direct依存監査を署名前に確認する | Issue #521、PR #522 | part_of→HG-0112 references→HG-0377 |
| [HG-0379](nodes/HG-0379-release-evidence-gate-record.md) | implementation | 2 | release evidenceへtag CI公開gateの検証コマンドを記録する | Issue #524、PR #525 | part_of→HG-0112 references→HG-0378 |
| [HG-0380](nodes/HG-0380-release-evidence-workflow-run.md) | implementation | 2 | release evidenceへGitHub Actions run情報を記録する | Issue #527、PR #528 | part_of→HG-0112 references→HG-0379 |
| [HG-0381](nodes/HG-0381-release-evidence-reproducible-result.md) | implementation | 2 | release evidenceへjar byte再現性の結果を記録する | Issue #530、PR #531 | part_of→HG-0112 references→HG-0376 references→HG-0380 |
| [HG-0382](nodes/HG-0382-foreign-transfer-split.md) | implementation | 2 | ForeignChunkServiceから転移filter・rollback・残置責務をForeignTransferServiceへ分離する | Issue #535、PR #536 | references→HG-0372 |
| [HG-0383](nodes/HG-0383-foreign-perception-split.md) | implementation | 2 | ForeignChunkServiceから発見者overlay・発見・羅針盤・cue・接触の知覚実装をForeignPerceptionServiceへ分離する | Issue #538、PR #539 | references→HG-0382 |
| [HG-0403](nodes/HG-0403-fallback-core-dedupe.md) | implementation | 2 | チャンク読込窄みでfallback coreが毎tick重複生成され、重複個体の拾得で遭遇完了が発火せずworldが永続softlockへ落ちる連鎖を、重複収束＋isLoadedガードで構造的に防ぐ | Issue #600、PR #602 |  |
| [HG-0414](nodes/HG-0414-music-direction-infrastructure.md) | implementation | 2 | docs/80の音楽基盤——server意味状態directionとclient MusicDirector再生ミキシング。旧AmbientAudioService音楽直送経路を廃止 | Issue #636、PR #638 |  |
| [HG-0415](nodes/HG-0415-boss01-stems-outro.md) | implementation | 2 | boss01のintro/loop/outro stem化とserver outro runtime——開戦intro・復帰loop・完了outroの物語構造 | Issue #639、PR #645 |  |
| [HG-0416](nodes/HG-0416-boss02-stems-ship-connection.md) | implementation | 2 | boss02のintro/loop/outro stem化と座礁船への正式track接続——空track移行形の削除とoutro runtime有効化 | Issue #640、PR #647 |  |
| [HG-0417](nodes/HG-0417-cue-ducking.md) | implementation | 2 | cue（拍子）5件の発火接続とducking config/rules/client engine——boss loopへ混ざらない重要音の増幅層 | Issue #641、PR #649 |  |
| [HG-0418](nodes/HG-0418-reading-bgm.md) | implementation | 2 | reading_form codec・6形式loop・server統一検出・client-local overlay——読書の時間に形式別の音色を持たせる | Issue #642 |  |
| [HG-0419](nodes/HG-0419-silence-multiplayer.md) | implementation | 2 | silence zone実区画接続・blackout restart再構成・複数player個別状態・heartbeat負荷・client echo統合検証 | Issue #643 |  |
| [HG-0316](nodes/HG-0316-schema-regression-evidence.md) | implementation | 3 | main pushでもcommit関連PRまたはmerge件名からPR本文を解決し、schema変更の全件回帰証跡を検査する。ContentRegistries.javaも監視対象 | Issue #380、PR #381 | references→HG-0303 |
| [HG-0327](nodes/HG-0327-vs22-village-entity-section-wait.md) | verification | 3 | VS-22は村lifecycle監査域をentity-tickingへ明示し、entity section準備完了まで検証開始を待つ | Issue #382、PR #402 | references→HG-0308 references→HG-0317 references→HG-0004 |
| [HG-0328](nodes/HG-0328-ticktask-delay-inventory.md) | verification | 3 | 検証のTickTask delayをVerificationTickSchedulerへ置き換え、実待機と現在tick continuationを分けた | Issue #389、PR #403 | references→HG-0308 references→HG-0327 references→HG-0317 references→HG-0004 |
| [HG-0329](nodes/HG-0329-shutdown-async-settle.md) | verification | 3 | generation claim 0だけでなく生成task・保存・queue・lightingの静穏を確認してから検証serverを止める | Issue #404、PR #405 | supersedes→HG-0317 references→HG-0328 references→HG-0308 references→HG-0004 |
| [HG-0330](nodes/HG-0330-pure-unit-test-foundation.md) | verification | 3 | server/bootstrapなしのJUnit層で保存schema migration・unknown field保全・配置ID migration・配置索引/座標解決・転移FX時間軸を秒単位に検証する | Issue #340/#426、PR #407/#427 | references→HG-0004 references→HG-0108 references→HG-0308 |
| [HG-0384](nodes/HG-0384-container-snapshot-helper.md) | implementation | 3 | TransferServiceとForeignTransferServiceで重複していたcontainer退避/復元を共通helper ContainerSnapshots へ集約する | Issue #541、PR #542 | references→HG-0382 |
| [HG-0385](nodes/HG-0385-menu-transient-death-loss.md) | implementation | 3 | 作業台系menuを開いたまま死亡したときtransient入力slotの品が喪失計算をすり抜ける問題を、drain拡張とmayPlace規則で修正する | Issue #544、PR #545 | references→HG-0360 |
| [HG-0386](nodes/HG-0386-dependabot-deps-uptake.md) | implementation | 3 | dependabot PRが構造的にmergeできない問題へ、手動取り込みの運用方針を確立しmoddev 2.0.151とwrapper-validation 6.5.0を取り込む | Issue #547、PR #548 |  |
| [HG-0387](nodes/HG-0387-l1-recipe-unlock.md) | implementation | 3 | 板材入手でvanillaレシピ本へL1ゴミ箱が解禁されるようにし、JEI非依存の初回発見導線を確保する | Issue #550、PR #551 |  |
| [HG-0388](nodes/HG-0388-boss-interaction-hitbox.md) | implementation | 3 | boss戦の開封手紙・F11・核心で表示約1mに対しhitboxが0.18〜0.55しかなく照準が乗っても反応しない問題を、#503と同型に表示spansへ揃えて修正する | Issue #553、PR #554 |  |
| [HG-0389](nodes/HG-0389-memo-triage.md) | workflow | 3 | 実client探索2回分の改善メモ17件をA:x-high(7)/B:main実装(6メモ→5Issue)/C:再現確認(2)/D:自然進行再検証(2)へ振り分け、B類をIssue #558-#562へ展開した | Issue #556/#557/#558/#559/#560/#561/#562、PR #563 |  |
| [HG-0390](nodes/HG-0390-f11-visibility.md) | implementation | 3 | boss戦P3で貨物室開放に気づけない問題を、封じられていた戸口（blockade位置）での開場粒子とF11在庫中の間欠粒子で解消する | Issue #558、PR #565 |  |
| [HG-0391](nodes/HG-0391-font-readability.md) | implementation | 3 | 歪み演出フォントfadedで描かれていた警告/hint/カウントをbodyへ切替え、oversampleを3.0へ上げて描画を鮮明化する | Issue #559、PR #567 |  |
| [HG-0392](nodes/HG-0392-elder-placement.md) | implementation | 3 | 月見翁の初期配置がカートグラフィーテーブルと樽へゼロクリアランスで挟まれ視覚埋没していた問題を、配置を小屋中央へ移して解消し、VS-23でクリアランスを構造固定する | Issue #560、PR #569 |  |
| [HG-0393](nodes/HG-0393-glow-density.md) | implementation | 3 | SalvageObjectEntityの無条件発光を距離cap（半径24・ヒステリシス6）へ変え、月の林39件同時発光の密度混乱を解消する | Issue #561、PR #571 |  |
| [HG-0394](nodes/HG-0394-bin-insert-feedback.md) | implementation | 3 | ゴミ箱の一括投入が初見で事故に見えないよう、tooltip事前期待・個数スケールの音/粒子feedbackで納得感を作る | Issue #562、PR #573 |  |
| [HG-0395](nodes/HG-0395-water-crossing.md) | implementation | 3 | 浜→月の森のbanked_bridge_flow土手を幅員拡大・嵩上げ・専用表面材で歩行維持できる渡りへ直し、正規ルート上の溺死を解消する | Issue #575、PR #577 |  |
| [HG-0396](nodes/HG-0396-handoff-merge-driver.md) | implementation | 3 | STATE.md/INDEX.mdのmerge conflictをmerge driver（conflict消去）とpost-merge hook（正しい再生成commit）の二段構成で自動解消する | Issue #579、PR #580 |  |
| [HG-0397](nodes/HG-0397-transfer-landing-safety.md) | implementation | 3 | 転移着地後に頭部が窒息材へ埋まっていたら近傍の安全な空きへ再配置するpost-transfer検査を全転移経路へ入れ、初見窒息死の症状クラスを潰す | Issue #581、PR #583 |  |
| [HG-0398](nodes/HG-0398-gui-texture-canvas.md) | implementation | 3 | vanilla blitの256x256 canvas仮定に合わせcontainer textureをpaddingし、拾得鍛錬台・名付けの台の装飾枠とスロットのずれを解消。gui texture layoutlintで再発を防ぐ | Issue #584、PR #586 |  |
| [HG-0399](nodes/HG-0399-crafting-death-loss-investigation.md) | implementation | 3 | 作業台UI入力品が死亡時に消失する観測を精密再現し、bugではなく遺留物配置位置と確認位置のずれによるartifactと確定。vanilla CraftingMenu経路の回帰fixtureをVS-04へ追加し全経路を固定 | Issue #587、PR #589 |  |
| [HG-0400](nodes/HG-0400-ending-visibility.md) | implementation | 3 | epilogue visual（色の回帰）が予告頁UIへ隠れる問題を交付遅延で解消し、予告頁の初回表示を本文頁直開きへ、結末選択hintを対応ボタン直下へ修正。epilogue再生完了まで書物が開かないことをVS-26で固定 | Issue #591、PR #592 |  |
| [HG-0401](nodes/HG-0401-supply-letter-spread.md) | implementation | 3 | 供給手紙の着地anchor選択で占有済みを避け、同一座標への重なりで開封済みか分からない問題を解消。全anchor占有時は従来どおり最近接。VS-56で分散を固定 | Issue #594、PR #596 |  |
| [HG-0402](nodes/HG-0402-tool-icons.md) | implementation | 3 | vanilla texture借りだった2アイテムをprocedural生成の専用アイコンへ。鉤は円弧の鉤爪で釣竿と識別可能。実機で識別性を確認済み | Issue #595、PR #597 |  |
| [HG-0404](nodes/HG-0404-hut-patrol-visibility.md) | implementation | 3 | 小屋系施設5種の巡回立ち位置を屋内中央から南ドア屋外の軒の外(z+4)へ。村人が村の通りから見えるようになり、救助した翁や住人の存在が視認できる | Issue #601、PR #604 |  |
| [HG-0405](nodes/HG-0405-forecast-gate-multi-chapter.md) | implementation | 3 | chapter02結末の暗転/epilogueが古い予告頁で隠れるbugを修正——窓計算を全章対象へ・交付はtargetにつき1度・交付本文の頁を直接開く | Issue #606、PR #608 |  |
| [HG-0406](nodes/HG-0406-encounter-service-split.md) | implementation | 3 | 座礁船bossサービス1470行をfacade＋4責務クラス（assault/cargo/supply/presentation）へ分割——公開APIとgameplay不変 | Issue #611、PR #612 |  |
| [HG-0407](nodes/HG-0407-nomi-service-split.md) | implementation | 3 | ノミサービス1066行をfacade＋3責務クラス（lost-guidance/rescue/entity-lifecycle）へ分割——公開APIとgameplay不変 | Issue #614、PR #615 |  |
| [HG-0408](nodes/HG-0408-island-skeleton-split.md) | implementation | 3 | 島骨格1238行をfacade＋4責務クラス（noise数学/汎用feature/漂着浜/月の森）へ分割——公開APIと地形生成結果は不変 | Issue #617、PR #618 |  |
| [HG-0409](nodes/HG-0409-placement-service-split.md) | implementation | 3 | placement1015行をfacade＋5責務クラス（拾得物/環境文字/NPC/構造物/封じた手紙）へ分割——公開APIとgameplay不変 | Issue #620、PR #622 |  |
| [HG-0410](nodes/HG-0410-delivery-service-split.md) | implementation | 3 | 配達service907行をfacade＋2責務クラス（targeting/reconcile）へ分割——公開APIとgameplay不変 | Issue #621、PR #624 |  |
| [HG-0411](nodes/HG-0411-moonwolf-service-split.md) | implementation | 3 | 月欠狼service817行をfacade＋3責務クラス（combat/reward/elder）へ分割——公開APIとgameplay不変 | Issue #626、PR #628 |  |
| [HG-0412](nodes/HG-0412-heap-service-split.md) | implementation | 3 | heap service837行をfacade＋4責務クラス（plots/aggregates/signs/physical-objects）へ分割——公開APIとgameplay不変 | Issue #629、PR #631 |  |
| [HG-0413](nodes/HG-0413-moonlight-service-split.md) | implementation | 3 | 月光環境service680行をfacade＋4責務クラス（beast/roots/streaks/cycle）へ分割——公開APIとgameplay不変 | Issue #633、PR #634 |  |
| [HG-0308](nodes/HG-0308-parallel-vs-regression.md) | implementation | 4 | VS回帰並列化とjava直接起動は完了。startup CPU半減はHG-0337/Issue #421の実装列 | Issue #339/#356/#358/#421、PR #357 | references→HG-0307 references→HG-0004 |
| [HG-0337](nodes/HG-0337-startup-cpu-reduction.md) | implementation | 4 | startup smokeだけcontrolled flat worldとC1限定JITで実行し、workers=2比較でCPU 70.3%削減を確認した | Issue #358/#421、PR #422/#423 | references→HG-0308 references→HG-0303 |
| [HG-0306](nodes/HG-0306-process-improvement-v1.md) | implementation | 5 | merge readiness・CI分類・handoff鮮度・closeout統合で運用負荷とレビュー証跡欠落を減らす | Issue #337 | references→HG-0305 references→HG-0303 |
| [HG-0307](nodes/HG-0307-process-improvement-v2.md) | implementation | 5 | macOSで検証が動かなかった4層を修復しローカル回帰を実証。実装全体レビューと振り返りv2を記録 | Issue #341 | references→HG-0306 references→HG-0004 |
| [HG-0331](nodes/HG-0331-review-checklist-sync-guard.md) | verification | 5 | checkbox本文と更新記録のIDを双方向lintで同期し、review_context抽出の静かな欠落を防ぐ | Issue #406、PR #408 | references→HG-0301 references→HG-0303 references→HG-0306 |
| [HG-0332](nodes/HG-0332-generated-asset-provenance.md) | verification | 5 | 生成assetの作者・入力・出力をmanifestへ集約し、Ogg正規化とCI toolchain pinで再生成byte一致を機械確認する | Issue #409、PR #410 | part_of→HG-0113 references→HG-0112 references→HG-0206 |
| [HG-0333](nodes/HG-0333-release-package-metadata.md) | release | 5 | 公開jarの版数・命名・mods metadata・LICENSE/第三者表記を正典へ揃え、build済みjar検査をfast/standard gateへ接続する | Issue #411、PR #412 | part_of→HG-0112 references→HG-0332 |
| [HG-0334](nodes/HG-0334-verification-harness-separation.md) | release | 5 | 公開jarからverify classと検証専用contentを外し、built jarだけの起動smokeとabsence lintで製品分離を固定する | Issue #413、PR #414 | part_of→HG-0112 references→HG-0333 |
| [HG-0335](nodes/HG-0335-measurement-registration-boundary.md) | release | 5 | measurement実装class同梱を現行アルファ期の正式判断とし、公開buildではlistener/network/client登録を持たない hardened inclusion を固定する | Issue #415、PR #418 | part_of→HG-0112 references→HG-0107 references→HG-0334 |
| [HG-0336](nodes/HG-0336-dependency-update-verification.md) | release | 5 | ModDev 2.0.150とGradle 9.9.4を採用し、dependency verification metadataのclean再生成・Gradle本体checksum固定・fast gateの失敗伝播を固定する | Issue #419、PR #420 | part_of→HG-0112 references→HG-0335 |
| [HG-0101](nodes/HG-0101-operations-stopgap.md) | workstream | 11 | checklist修復・Issue棚卸し・引き継ぎグラフ最小schemaを先に終わらせ、後続作業の土台を整える | Issue #177/#180、PR #178/#181 | part_of→HG-0100 next→HG-0302 next→HG-0102 |
| [HG-0302](nodes/HG-0302-handoff-graph-implementation.md) | implementation | 11 | STATE肥大化を止めるため、ノード正本・生成STATE/INDEX・validate/generate/check scriptを導入した | Issue #180、PR #181 | part_of→HG-0101 verifies→HG-0101 |
| [HG-0304](nodes/HG-0304-measurement-event-contract.md) | verification | 11 | 48 eventのdata field契約を機械可読化し、fast gate・measurement runtime fixture・posthoc appendで実装語彙と集計consumerのずれを止める | Issue #275、PR #276 | part_of→HG-0101 references→HG-0107 references→HG-0303 |
| [HG-0305](nodes/HG-0305-handoff-node-quickread.md) | workflow | 11 | schema v2とbrief/selftestを導入し、全node先頭から前提・残リスク・次行動だけを読めるようにした | Issue #278、PR #279 | part_of→HG-0100 references→HG-0302 next→HG-0108 |
| [HG-0303](nodes/HG-0303-verification-gates.md) | verification | 12 | 検証をfast/standard/fullへ分け、CIはfast-onlyまたはstandardを実行する。standard startup smokeはcontrolled-flat/C1、full normal regressionはnatural/default JIT | Issue #272/#421/#424、PR #273/#423/#425 | part_of→HG-0101 references→HG-0004 |
| [HG-0102](nodes/HG-0102-save-schema-foundation.md) | implementation | 20 | 全保存データのschema_version・移行手続き・raw CompoundTag脱却方針を統一する | Issue #183/#186/#187/#188/#189、PR #184/#190/#192/#194/#196 | part_of→HG-0100 depends_on→HG-0101 next→HG-0103 |
| [HG-0103](nodes/HG-0103-restart-regression.md) | verification | 30 | 正常停止・全dimension保存・同一world再起動・再起動後の永続化読み戻しを通る代表回帰を導入した | Issue #198、PR #199 | part_of→HG-0100 depends_on→HG-0102 verifies→HG-0102 next→HG-0104 |
| [HG-0104](nodes/HG-0104-persistent-entity-lifecycle.md) | implementation | 40 | 共通基盤・拾得表示・固定NPC/待ちぼうけの獣・環境物語・foreign表示を移行し、hidden/chunk再読込/次元往復/再起動の回帰を固定した | Issue #201/#202/#203/#204、PR #205/#206/#210/#212 | part_of→HG-0100 depends_on→HG-0103 next→HG-0105 |
| [HG-0105](nodes/HG-0105-placement-indexing.md) | implementation | 50 | 配置index化・検証配置分離・本番配置ID migrationを完了し、配置台帳の全件走査とID混在を解消した | Issue #214/#215/#216/#217、PR #218/#219/#221/#223 | part_of→HG-0100 depends_on→HG-0104 next→HG-0106 |
| [HG-0106](nodes/HG-0106-persistent-data-lifecycle.md) | implementation | 55 | heap統計・discardHistory ring・placement世代圧縮・canonical graceful degradation・terminal truth compressionを完了した | Issue #225/#226/#227/#228/#229/#230、PR #231/#232/#234/#236/#238/#241 | part_of→HG-0100 depends_on→HG-0105 next→HG-0107 |
| [HG-0107](nodes/HG-0107-measurement-jsonl-logger.md) | implementation | 55 | Issue #244〜#252 HG-0107a〜hとNAV-01が完了。48 event計測とcontract fixtureを土台に、次は章量産基盤へ進む | Issue #243/#244/#245/#246/#247/#248/#249/#250/#251/#252、PR #253/#254/#256/#258/#260/#262/#264/#266/#268/#270 | part_of→HG-0100 depends_on→HG-0106 next→HG-0108 |
| [HG-0108](nodes/HG-0108-chapter-production-base.md) | implementation | 80 | 章schema v2・共通章状態・結末adapter/effect・村書物/予告・宝箱lootが完了し、第2章をデータ追加中心で作れる基盤がある | Issue #281/#282/#283/#284/#285/#286/#287/#288/#289/#140、PR #290/#291/#292/#293/#294/#295/#296/#297/#298/#299/#300/#301/#302/#303 | part_of→HG-0100 depends_on→HG-0107 blocks→HG-0200 next→HG-0109 |
| [HG-0109](nodes/HG-0109-traceability-accessibility-ux.md) | workstream | 90 | 正典IDトレーサビリティ、docs/63コンフィグ、UI/UX事前レビューとshader検証を量産前に整える |  | part_of→HG-0100 depends_on→HG-0108 next→HG-0110 |
| [HG-0114](nodes/HG-0114-chapter1-experience-gap.md) | workstream | 95 | #317/#315/#316は完了。第1章語りの修正列は閉じ、性能検証はHG-0111へ進める | Issue #315/#316/#317 | part_of→HG-0100 depends_on→HG-0109 |
| [HG-0110](nodes/HG-0110-multiplayer-owner-privacy-pattern.md) | implementation | 100 | 所有者限定データ・容器・UIを追加するたびに穴が出ないよう、同期/操作/描画の雛形とlintを作る |  | part_of→HG-0100 depends_on→HG-0109 next→HG-0114 |
| [HG-0209](nodes/HG-0209-chapter2-slice-implementation.md) | workstream | 120 | C2-01地形基盤からC2-09音/演出/measurement/性能最終polishまで完了。第2章垂直スライス実装列は完了し、正式stem音楽基盤はIssue #399、実client計測はHG-0111へ引き継ぐ | Issue #372/#373/#374/#379/#385/#388/#391/#393/#395/#397/#400/#140 | part_of→HG-0002 depends_on→HG-0108 implements→HG-0200 |
| [HG-0348](nodes/HG-0348-release-evidence-generation.md) | implementation | 121 | build済み公開jarからchecksum・公開手順・署名statusを1コマンドで生成し、厳密照合をstandard gateへ組み込む | Issue #453、PR #454 | part_of→HG-0112 |
| [HG-0200](nodes/HG-0200-chapter2-gate.md) | workstream | 140 | Issue #140の第2章垂直スライス設計はdocs/79へ着地し、C2実装列はHG-0209へ移った | Issue #140/#317/#372/#373/#374 | part_of→HG-0100 depends_on→HG-0108 depends_on→HG-0114 next→HG-0209 |
| [HG-0343](nodes/HG-0343-carry-provenance-xhigh-design-todo.md) | implementation | 141 | Issue #139の携行証明/復路フィルタ設計をx-highへ渡す自己完結TODOを整備する | Issue #139/#439、PR #440 | part_of→HG-0205 references→HG-0341 |
| [HG-0344](nodes/HG-0344-base-interior-common-bin-xhigh-design-todo.md) | implementation | 142 | Issue #171の拠点内装/個別発見/共同箱・共同捨て場UI設計をx-highへ渡す自己完結TODOを整備済み | Issue #171/#442、PR #443 | part_of→HG-0205 references→HG-0310 references→HG-0340 |
| [HG-0346](nodes/HG-0346-loot-chest-xhigh-design-todo.md) | implementation | 142 | Issue #160の宝箱戦利品の正典枠構成と生成方式をx-highへ渡す自己完結TODOを整備する | Issue #160/#448、PR #449 | part_of→HG-0205 |
| [HG-0349](nodes/HG-0349-foreign-hotpath-spatial-index.md) | implementation | 142 | foreign/edgeのplayer近傍判定をall-site中心indexへ移し、長期投棄・複数人でもplayer tickの全件scanを避ける | Issue #455、PR #456 | part_of→HG-0003 references→HG-0111 references→HG-0342 |
| [HG-0342](nodes/HG-0342-measurement-foreign-spatial-index.md) | implementation | 143 | measurement foreign discoveryの毎tick全件scanを、prime意味を保つ構造世代cacheと中心cell indexへ置き換える | Issue #436、PR #437 | part_of→HG-0003 references→HG-0111 references→HG-0335 |
| [HG-0345](nodes/HG-0345-salvage-forge-crafting-xhigh-design-todo.md) | implementation | 143 | Issue #157の拾得鍛錬台の正典製作手続をx-highへ渡す自己完結TODOを整備する | Issue #157/#445、PR #446 | part_of→HG-0205 references→HG-0343 |
| [HG-0347](nodes/HG-0347-stagnation-redelivery-xhigh-design-todo.md) | implementation | 143 | Issue #350の届かなかった物が淀みの窪地へ戻る一般規則をx-highへ渡す自己完結TODOを整備する | Issue #350/#451、PR #452 | part_of→HG-0002 references→HG-0319 references→HG-0324 |
| [HG-0353](nodes/HG-0353-villager-aftermath-xhigh-todo.md) | implementation | 143 | Issue #354のSER11原案の守とSER05〜07将来章接続をx-highへ渡す自己完結TODOを整備する | Issue #354/#465、PR #466 | part_of→HG-0002 references→HG-0109 references→HG-0309 references→HG-0310 references→HG-0322 |
| [HG-0350](nodes/HG-0350-forecast-page-canon-xhigh-todo.md) | implementation | 144 | Issue #347の予告頁variants正典帰属をx-highへ渡す自己完結TODOを整備する | Issue #347/#457、PR #458 | part_of→HG-0002 references→HG-0109 references→HG-0114 |
| [HG-0352](nodes/HG-0352-device-memory-identity-xhigh-todo.md) | implementation | 144 | Issue #239の装置置き直し時の個別記憶同一性をx-highへ渡す自己完結TODOを整備する | Issue #239/#462、PR #463 | part_of→HG-0002 references→HG-0106 references→HG-0108 references→HG-0205 |
| [HG-0354](nodes/HG-0354-release-evidence-cosign-ci.md) | implementation | 144 | 公開tag CIでrelease evidenceへcosign keyless署名し、検証済みartifactとして残す | Issue #468、PR #469 | part_of→HG-0112 references→HG-0348 |
| [HG-0351](nodes/HG-0351-forecast-multiplayer-selection-xhigh-todo.md) | implementation | 145 | Issue #289の予告頁マルチ選択正典整合をx-highへ渡す自己完結TODOを整備する | Issue #289/#459、PR #460 | part_of→HG-0002 references→HG-0108 references→HG-0202 references→HG-0350 |
| [HG-0201](nodes/HG-0201-s207-suspended-design.md) | workstream | 150 | S2-07設計はx-highにより現行mainのdocs/75 §3.44へ着地済み。実装はHG-0420で追う | Issue #137/#173/#174/#175 | depends_on→HG-0101 references→HG-0003 references→HG-0420 |
| [HG-0357](nodes/HG-0357-security-policy.md) | release | 178 | SECURITY.mdで脆弱性報告の非公開導線とdocs/76接続lintを整備する | Issue #478、PR #479 | part_of→HG-0112 references→HG-0354 |
| [HG-0356](nodes/HG-0356-measurement-removal-xhigh-todo.md) | release | 179 | Issue #474のmeasurement物理除去設計をx-highへ渡す自己完結TODOを整備する | Issue #474/#475、PR #476 | part_of→HG-0112 references→HG-0335 references→HG-0107 references→HG-0304 |
| [HG-0358](nodes/HG-0358-publication-dry-run.md) | release | 179 | 公開操作をせずにGitHub Releases/Modrinth/CurseForgeの公開実施票draftを生成する | Issue #481、PR #482 | part_of→HG-0112 references→HG-0354 references→HG-0357 |
| [HG-0355](nodes/HG-0355-txlf-lore-xhigh-todo.md) | implementation | 180 | Issue #179のTX-LF系実文着地をx-highへ渡す自己完結TODOを整備する | Issue #179/#471、PR #472 | part_of→HG-0002 implements→HG-0204 references→HG-0200 |
| [HG-0208](nodes/HG-0208-legacy-state-approval-cleanup.md) | decision | 185 | 旧STATEの未決欄5系統を現行有効・別Issue移行・運用前提化へ分類した | Issue #483、PR #484 | part_of→HG-0002 references→HG-9001 references→HG-0300 references→HG-0202 references→HG-0206 references→HG-0207 |
| [HG-0300](nodes/HG-0300-issue-triage-2026-12-13.md) | handoff | 200 | 長期滞留Issueを完了・常時・将来・判断待ちへ分類し、14件をクローズ。TX-LF残件はIssue #179へ分離 | Issue #33/#179 | part_of→HG-0101 |
| [HG-0301](nodes/HG-0301-review-checklist-repair.md) | handoff | 201 | S2-07設計に混ざっていた再発防止項目の本文復元をPR #178でmainへ分離マージした | Issue #177、PR #178 | part_of→HG-0101 |

## Archive

| ID | type | priority | summary | refs | links |
|---|---|---:|---:|---|---|
| [HG-9001](nodes/HG-9001-state-2026-12-13.md) | archive | 9999 | 引き継ぎグラフ導入直前の長大なSTATE.mdをそのまま保存したアーカイブ |  | archived_from→HG-0002 |

## Superseded

| ID | type | priority | summary | refs | links |
|---|---|---:|---:|---|---|
| [HG-0317](nodes/HG-0317-verification-shutdown-settle.md) | implementation | 3 | generation claim待ちを導入した履歴ノード。現行の停止条件はHG-0329 | Issue #356、PR #383 | references→HG-0103 |
