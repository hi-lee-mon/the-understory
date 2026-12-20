# Issue #507 改善メモ残件棚卸しの監査メモ

## 目的と判断

`work/scrum/improvement_memos.md` に残っていた未対応4件を、後続Issue・現在の検証資産・x-high設計ゲートへ照らして仕分けた。目的は古い「未対応」表示を消すことではなく、次に触るべき所有者を誤らないことである。runtime game logic・正典本文・save schema・content registry・measurement contractは変更しない。

## 棚卸し結果

- 公開jar検証コード分離はIssue #413 / PR #414 / HG-0334で完了済み。現在のbuilt jar `understory-1.21.1-0.2.0.jar` で `com/understory/verify/` entriesと `placements_test` / `chapters_test` / `lore_pages_test` は0件だったため `[対応済]` へ変更した。
- 複数クライアント音声分離は `[方針決定]`。OSの音声波形をclient別へ分ける仕組みは作らず、音の意味をplayer別へ見る第一手段を `VerificationPlayers` のserver側sound packet記録とする。実音波形そのものが必要な場合だけ、後続でOSシンク分離を検討する。
- shader ON不安定確認は `[方針決定]`。低速VM向けの単独再現改善はせず、公開前の章統合プレイテストとHG-0111の実client shader matrixで確認する。HG-0111の制約どおり、エージェントは実client計測を自律実行しない。
- 巨大service分割は `[方針決定]`。`MeasurementService` / `MeasurementGameplayService` はx-highのmeasurement物理除去設計が決まるまで分割しない。`ForeignChunkService` だけIssue #508で地形/worldgen捕捉の第一段分離を行う。

## 実装レビュー1回目

初回メモ更新ではserver側sound packetを使う検証を「VS-24/26/60など4件」と書いていた。実際に `soundPacketCount` を使うのは `VerificationPlayers` 本体を除くとVS-24/57/60の3件だった。メモとIssue #507本文の両方を修正した。こうした件数の楽観は、所有者判断の根拠を強く見せすぎるため重要である。

## 実装レビュー2回目

shader ONの所有者を「章統合プレイテスト」とだけ書くと、実client matrixとの関係が曖昧だった。`work/shader_matrix/` とHG-0111を確認し、所有者を「公開前の章統合プレイテストとHG-0111の実client shader matrix」へ明確化した。あわせて、エージェントが実client計測を自律実行しない制約をメモへ残した。S2-05系の演出確認を性能matrixへ今すぐ足すことはしない。攻撃予備・結末暗転などは単なるteleport sceneではなく進行演出を伴うため、測定行の設計が別途必要である。

## 実装レビュー3回目

公開jarメモはsourceSet分離そのものではなく公開jarからの除外で解決したが、メモ本文の問題は「公開jarへ検証コードが同梱される構造」なので `[対応済]` で妥当と判断した。巨大serviceの行数はメモ記載時から増えているが、履歴行の旧数値は当時の記録として残し、棚卸し節へ現行値（MeasurementService 1686行、MeasurementGameplayService 1438行、ForeignChunkService 1413行）を記録した。最後に `[未対応]` 行が0件であることを確認した。クリティカル指摘なし。

## review checklist通過

主な確認はC5/C14、D14/D15/D16/D17/D18/D97/D120、E31、U3/U6。docs/work文書だけの変更であり、runtime・表示asset・保存schema・network payload・正典本文へ触れていない。新しい指摘型は見つからなかったためchecklist追加はしない。

## 検証

- built jar確認: `com/understory/verify/` entries 0件、検証専用content 0件
- `grep -c '^- \[未対応\]' work/scrum/improvement_memos.md` = 0
- handoff graph generate/check/selftest PASS（103 nodes, 0 warnings）
- `python3 scripts/review_context.py --git-base origin/main` PASS。coreとprocess-handoffの対象項目を確認した
- fast gate PASS（`/tmp/gate_fast_memo507.log`）
- standard gate PASS（`/tmp/gate_standard_memo507.log`。asset再生成一致・build・公開package artifact・公開build gate・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV auditまでPASS）

## 全件回帰の判断

runtime game logic・codec/schema必須項目・保存schema・measurement contract・content registryを変更しないdocs/work文書だけの変更なので、全件通常/再起動回帰は不要と判断する。fast/standard gateで検査する。

## 残リスク

- server側sound packet記録は音の意味と宛先を検証できるが、実音の音量バランスやOS出力の混ざり方までは証明しない。
- shader ON4件は依然として実client確認待ちである。`[方針決定]` は解決済みではなく、実施主体と判断を固定した状態である。
- `ForeignChunkService` の分割はIssue #508の未完作業であり、メモの方針決定だけで巨大さは解消していない。

## PR

- PR #509
