# 週次リスク点検監査 — 2026-12-20

対象: docs/42 §3.1 P1〜P8。前回の週次点検票がなく、2026-11-30の境界レビューから7日を超えているため実施した。

## 使用した証拠

- `python3 scripts/process_metrics.py --sample 30 --json`
  - closeout/handoff系: 11/30件（36.7%）
  - Devin Review実施: 0件 / skip緑: 30件 / missing: 0件
  - handoff quick行違反: 0件
- `gh api .../status`：PR #487の `Devin Review` SUCCESS descriptionは `Full review skipped: trial expired and no credits remaining`
- x-high TODO 14件はすべて `XHIGH_DESIGN_STATUS: INCOMPLETE`
- Issue #13はclosed。Chapter 1/2の次元・boss・構造・measurement・再起動回帰はHG-0002/HG-0321/HG-0325どおり実装済み
- fast/standard gateではLICENSE・asset provenance・measurement release gate・merge readiness selftestが通る
- Modrinth `Super Sargasso Sea`（2026-10-25公開）: `The land of the lost, a dimension where everything ever lost is found`。despawnしたitemが見つかる次元、構造物/dungeon探索を持つ

## 判定サマリ

| 区分 | 行 | 判定 |
|---|---|---|
| 発火 | R-31 | Issue #39の要承認27件と#289が長期間未裁。ただしHG-0202でblocked分離済みで、mainの並行工程は止まっていない。`watching`→`mitigating`へ更新する |
| 発火 | R-54 | Devin Review実施0件・skip緑30/30件、closeout/handoff系36.7%、merge readinessの実施証跡がPR運用へ安定して載っていない。既存の`mitigating`を維持し、PR本文のレビュー証跡をCIで機械確認する追加緩和が必要 |
| 発火 | R-30 | `Super Sargasso Sea` が「失われた物が集まる次元」を先行公開している。本作の複合独自性は残るが、「失われた物の次元」だけを売り文句にはできない。`watching`→`mitigating`へ更新し、docs/21/docs/23/docs/43の説明重心を更新する |
| 再評価 | R-03 | Issue #13 closed、Chapter 1/2の次元・地形・生成・再起動検証が実装済み。技術不確実性は低下したためP2→P1、10・赤→5・黄へ下げる。将来の大型構造/性能はR-58/R-16で監視する |
| 再評価 | R-07 | Chapter 1/2でboss encounter、GeckoLib/アニメーション、演出基盤が実装済み。P2→P1、8・黄→4・緑へ下げる。感情山場の音楽リスクはR-61で監視する |
| close | R-10 | Issue #13がclosedで、遅延時の並走切替という前提が消えた。リスク源の除去としてcloseする |
| 再評価 | R-23 | root LICENSE、第三者表記、font/GeckoLib同梱、built jar lintがfast/standard gateへ入った。P2→P1、6・黄→3・緑へ下げる。公開操作は残るため監視は続ける |
| 新規行 | R-65 | x-high設計TODOへ14件が集中し、全部がINCOMPLETEのままだとmainの実装列が細る。設計処理能力への依存として行化する |

## 対象行ごとの発火確認

| 行 | 判定 | 理由 |
|---|---|---|
| R-01 | 未発火 | 範囲外候補はIssue/x-high TODOへ分けられ、無記録の追加拡張は見つからなかった。赤のまま監視する |
| R-02 | 未発火 | L1/L2外部測定は未実施で、不合格・致命傷・判定保留の入力がまだない |
| R-03 | 未発火・再評価 | 遅延や生成閾値超過の新規兆候はなく、Issue #13とChapter 1/2実装で技術前提はかなり証明された |
| R-05 | 未発火 | 個別層privacy、measurement匿名化、再起動回帰は通っている。新規機能が増えるたびに必要な監視なのでclosedにしない |
| R-07 | 未発火・再評価 | jarJar/GeckoLibとboss/演出基盤の実装済み証拠があり、技術リスクは低下した |
| R-08 | 未発火 | real client multiplayerの±100ms計測は未実施だが、欠測やT-5/T-7不合格も出ていない |
| R-09 | 未発火 | 文量は増えているが、仮文ラインを超えた滞留や2領域連続の工数超過証拠はない |
| R-10 | close | Issue #13完了により監視対象の遅延状態が消えた |
| R-11 | 未発火 | 仕上げは個別Issueへ分けられ、無記録の「あと一押し」常態化は見つからなかった |
| R-12 | 未発火 | multiplayer設計の矛盾を含む新規実装要望は見つからなかった |
| R-13 | 未発火 | handoff quick違反0件。今回の点検でも、引き継ぎへ残っていない完了作業は見つからなかった |
| R-14 | 未発火 | Phase 1→2境界ではない。次回境界で全行棚卸しが必要 |
| R-15 | 未発火 | 実client計測待ちやx-high待ちは hidden な暫定値ではなく、HG-0111/HG-0202/TODOで追跡されている |
| R-16 | 未発火 | schema/content registry/handoff lintがfast gateへ入っている。巨大service分割は改善余地だが新規発火ではない |
| R-17 | 未発火 | 条件付き正典改訂の部分反映は見つからなかった |
| R-18 | 未発火 | measurement contract、catalog、VS-60が整備済み。公開build分離も確認済み |
| R-19 | 未発火 | 外部playtestの不合格ラウンドがまだない |
| R-34 | 未発火 | L2募集開始前。募集4週前・応募2週・補充枠の条件はまだ発生していない |
| R-35 | 未発火 | Chapter 1/2の現行音は実装済みで、LICENSES-AUDIOとasset manifestはlint済み。全量制作と正式stemはR-61/Issue #399側 |
| R-36 | 未発火 | 有償化・単一プラットフォーム化・公式誤認・本体同梱の検討はない |
| R-38 | 未発火 | クローズド素材の外部流出は観測していない |
| R-39 | 未発火 | 外部playtestは未実施。内部実機で見つかった迷子/視認性問題は個別修正済み |
| R-40 | 未発火 | L2/L3募集工程が未開始で、早期化の遅延事由はまだ発生していない |
| R-21 | 未発火 | 募集未開始。Issue #17未整備も開始前なので発火条件にまだ達していない |
| R-22 | 未発火 | 収益化の検討・提案・打診は見つからなかった |
| R-23 | 未発火・再評価 | 既存トリガーは公開工程未達も含めて発火していない。機械化済みのため確率を下げる |
| R-25 | 未発火 | JEI/Patchouli/GeckoLibの断絶・破壊的変更の告知は確認しなかった |
| R-27 | 未発火 | L3未実施。配信モードの外部実測はこれから |
| R-28 | 未発火 | 同意管理対象の外部参加者データはまだない。measurementの公開buildguardは通っている |
| R-29 | 未発火 | 公開後ではなく、配信者交渉も未開始 |
| R-30 | 発火 | Super Sargasso Seaが主題近接の「lost things dimension」として公開済み。重複分析をdocs/21へ追加する |
| R-31 | 発火 | #39/#289の未裁が2週間を超えている。ただし作業停止ではなくblocked分離できている |
| R-32 | 未発火 | ツール断絶や利用条件変更の告知は確認しなかった。Gradle/dependency verificationは更新済み |
| R-33 | 未発火 | Modrinth/CurseForgeのポリシー変更告知は確認しなかった |
| R-45 | 未発火 | OSVはdirect 0件・推移的30件の現状維持。公開サーバー運用は未開始 |
| R-54 | 発火 | process metricsの2条件が発火。Devin Review skip緑をレビュー証跡にしない追加緩和が必要 |
| R-58 | 未発火 | VS-53で構造piece負荷は測定済み。実client pop-inはHG-0111の計測待ちで、悪化証拠はない |

## R-30の重複分析と推奨

`Super Sargasso Sea` と重なるのは「失われた物が集まる次元」「アイテムが実際にそこへ集まる」「構造物探索」である。重ならないのは「自分が捨てた物の個別由来」「ゴミ箱へ捨てる文法」「個別層/共有層」「章立ての連続ドラマ」「届ける・返信・結末を綴じる選択」「配信用の章構造」である。

推奨は、方向転換しない。設計内の独自性表現は「lost items dimension」一般ではなく「個別記憶を持つ捨て物が章立て物語と返信/結末へ接続される複合」へ絞る。公開説明は核心除外を守るため、「捨てた物と物語がつながる連続ドラマ型の次元MOD」までの表層表現に留める。docs/21/docs/23/docs/43を今回更新した。

## 新規行 R-65

x-high設計TODOが14件あり、すべてINCOMPLETE。mainセッションは実装を止めずに技術基盤・工程改善を進められるが、Chapter量産やS2残件の本体はx-high完了へ強く依存している。これは一時的な滞留ではなく、設計処理能力への構造依存なのでR-65として監視する。

## 週次点検票への記録方針

- R-03/R-07/R-23のスコアを下げる
- R-10をcloseする
- R-31をmitigatingへ更新する
- R-54は状態をmitigatingのまま維持し、発火内容と追加緩和を行へ追記する
- R-30は状態をmitigatingへ遷移し、発火内容と推奨対処を行へ追記する
- R-65を追加する
- 週次点検票RV-2026-12-20-17を追加する

## 残リスク

- 今回の巡回は公開Web検索1クエリ中心で、SNS/Modrinth新着の全件監視ではない。
- Devin Review quotaを戻すかどうかはユーザー側の予算判断。repo側では「skip緑をレビュー証跡にしない」機械化を優先する。
- x-high TODOの完了はユーザーのローカルx-high運用待ちであり、main側で代行しない。

## 点検PRのレビュー記録

- 1回目：R-30が発火したのに`watching`のままだった点、R-65の深刻度内訳とスコアの不整合を修正した。
- 2回目：R-65追加直後に発火するトリガー②を「7日間改善しない」条件へ修正し、起票直後の誤発火を防いだ。
- 3回目：docs/43へ個別記憶・返信/結末を公開説明へ出すような表現を入れていた点を、核心除外を守る表層表現へ修正した。
- checklist照合：D134（緑status混同）・C13（証拠と主張の分離）・D244/D245（gameplay境界と実測根拠）を確認。新しい繰り返し型はなく、checklist追記は不要と判断した。
