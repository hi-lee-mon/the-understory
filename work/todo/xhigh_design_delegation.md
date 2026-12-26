# x-high設計委譲と実装停止ゲート

> 2026-12-19 ユーザー確定。大きい設計はx-highで行い、実装はmain/通常エージェントが行う。x-high設計が未完の対象へ、他エージェントが実装着手して事故るのを防ぐ。

## 1. 役割分担

| 作業 | 担当 |
|---|---|
| 章横断基盤・新規システム・正典解釈・multiplayer/save/schema/measurementを跨ぐ設計 | x-high |
| 実装Issue分割・受入条件作成・設計レビュー | x-high |
| 小さい実装判断・bug修正・検証flake修正 | main/通常エージェント |
| 実装・全件回帰・PR/マージ | main/通常エージェント |
| 最終横断レビュー | 必要なときだけMax |

Maxは設計者ではなく、重要設計の最終レビューだけに使う。設計反復はx-highで行う。


## 1.5 どれからx-highへ渡すか

複数のx-high設計TODOがあるときは `work/todo/xhigh_queue.md` を見る。推奨順・衝突しやすいlane・コピー用promptだけを置き、設計の中身はここへ書かない。ローカルx-highへはqueue内のコピー用promptをそのまま渡せば、先頭INCOMPLETEを1件だけ選んで開始できる。現在の完了状況は `python3 scripts/check_xhigh_design_todos.py queue-status` で確認する。

## 2. x-high設計TODOの必須項目

x-highへ渡す設計には `work/todo/xhigh_<topic>.md` を作り、少なくとも次を入れる。

```text
XHIGH_DESIGN_STATUS: INCOMPLETE
XHIGH_DESIGN_COMPLETED_AT:
XHIGH_DESIGN_EVIDENCE:
```

あわせて次を自己完結で書く。

1. 目的と完了条件
2. 読む順番（STATE・handoff・Issue・正典・実装参照）
3. 現在の決定案
4. x-highが詰める未決論点
5. やってはいけないこと
6. 検証コマンド
7. 成果物
8. handoff更新手順

## 3. 実装着手前の停止ゲート

実装エージェントは、対象Issueにx-high設計TODOが紐付いている場合、実装へ入る前にそのTODOを開いて `XHIGH_DESIGN_STATUS` を確認する。

- `COMPLETE` なら実装へ進んでよい
- `INCOMPLETE`・空欄・TODO不明なら実装へ進まず停止する
- 停止したエージェントは、x-high設計を起動するか、ユーザーへ「x-high設計未完のため実装へ進めない」と報告する
- 例外はユーザーの明示指示だけ。エージェントが勝手に免除しない

`COMPLETE` への変更はx-high設計セッションだけが行う。完了時は少なくとも次を満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

1. 元Issueへ設計完了コメントがある
2. 設計正本docsが実装境界・受入条件・検証方法を持つ
3. 正典docs/ADRとの整合が取れている
4. 最初の実装Issueが起票されている
5. handoff nodeが更新され、generate/check/selftestが通っている

## 4. 現在の適用例

- Issue #399: `work/todo/xhigh_music_infrastructure_399.md`
- Issue #137: `work/todo/xhigh_book_ui_patchouli_137.md`
- Issue #362: `work/todo/xhigh_village_delivery_362.md`
- Issue #139: `work/todo/xhigh_carry_provenance_139.md`
- Issue #171: `work/todo/xhigh_base_interior_common_bin_171.md`
- Issue #157: `work/todo/xhigh_salvage_forge_crafting_157.md`
- Issue #160: `work/todo/xhigh_loot_chest_design_160.md`
- Issue #350: `work/todo/xhigh_stagnation_redelivery_350.md`
- Issue #347: `work/todo/xhigh_forecast_page_canon_347.md`
- Issue #289: `work/todo/xhigh_forecast_multiplayer_selection_289.md`
- Issue #239: `work/todo/xhigh_device_memory_identity_239.md`
- Issue #354: `work/todo/xhigh_villager_aftermath_spawn_354.md`
- Issue #474: `work/todo/xhigh_measurement_physical_removal_474.md`
- Issue #179: `work/todo/xhigh_txlf_lore_landing_179.md`
- Issue #557: `work/todo/xhigh_playtest_experience_design_557.md`
- Issue #576: `work/todo/xhigh_lettershop_discoverability_576.md`
- Issue #607: `work/todo/xhigh_harbor_water_crossing_607.md`

## 5. 新しい設計をx-highへ渡すとき

1. このファイルの必須項目に従って `work/todo/xhigh_<topic>.md` を作る
2. 対象IssueへTODOのpathとブランチをコメントする
3. handoff nodeへ設計中状態を登録する
4. x-highへはTODOのpathを渡す
5. 設計完了までは実装Issueへ着手しない
