# x-high設計queue

> 2026-12-20作成。ここは**設計の中身を決める場所ではない**。ローカルx-highへ、どのTODOをどの順で渡すかを迷わないための案内だけを置く。個別の正典解釈・設計判断は各TODOとx-highセッションへ委ねる。

## 0. x-highがこのファイルを渡された場合の起動手順

あなたがx-highセッションとしてこのファイルを渡された場合は、次の手順で先頭INCOMPLETEを1件だけ完了して停止してください。

1. `AGENTS.md`・`STATE.md`・`work/todo/xhigh_design_delegation.md` を読み、x-high設計ゲートを復元する。
2. queueを実行する前に、現在branchがmainで未commit変更がないことを確認し、`git fetch origin main` と `git pull --ff-only origin main` で最新化する。最新化できない場合は `queue-status` を信用せず、その旨を報告して停止する。
3. `python3 scripts/check_xhigh_design_todos.py queue-status` を実行し、推奨順の最初のINCOMPLETEを1件だけ選ぶ。INCOMPLETEがなければ設計を開始せず、その旨を報告して停止する。
4. 選んだTODOファイルだけを設計の起点にする。読む順番・禁止事項・停止ゲート・完了条件はそのTODOへ従い、実装はしない。TODOが継続ブランチを指定する場合は、設計へ入る前にそのブランチへmainを取り込み、古い実装参照で判断しない。merge衝突が設計判断を必要とする場合は最初の設計論点として記録して解消し、解消できない場合は `COMPLETE` にせず停止する。
5. 完了時はTODOの `XHIGH_DESIGN_STATUS` を `COMPLETE` にし、完了日・証拠を記録し、元Issueへ設計完了コメントを残す。最初の実装Issueが必要なら起票し、不要ならclose条件を満たす理由をTODOと元Issueへ明記する。
6. handoff nodeを更新し、`python3 scripts/handoff_graph.py generate`・`check`・`selftest` を実行する。完了できない場合は `COMPLETE` にせず、不足しているものと次の再開手順をTODOへ追記する。
7. TODOが別ブランチを指定する場合は、その指示へ従ってよい。完了または中断の変更をcommit/pushし、未commit変更がないならmainへ戻す。未commit変更がある場合は無理に戻さず、次回queue再開前にmainへ戻す必要があると報告する。別ブランチの完了はmainへ入るまでqueue上は未完了なので、PR/mergeが必要なことを報告へ書く。
8. 1件の設計完了または中断報告をしたら停止する。次のTODOへ自動で進まない。

## 1. 使い方

1. ローカルx-highセッションへ、次のpromptをそのまま渡す。pathの差し替えは不要。
2. x-highが完了したら、TODOの `XHIGH_DESIGN_STATUS: COMPLETE`・完了証拠・元Issueコメント・最初の実装Issueまたは「実装不要でcloseできる根拠」を確認する。
3. 完了までは対象Issueをmain側で実装しない。例外はユーザー明示指示だけ。

コピー用prompt：

```text
このリポジトリで work/todo/xhigh_queue.md だけを起点に、x-high設計queueの先頭INCOMPLETEを1件だけ設計完了してください。
実装はしないでください。queue内の「x-highがこのファイルを渡された場合の起動手順」と、選んだTODOファイル内の指示に従ってください。
完了時はTODOの XHIGH_DESIGN_STATUS を COMPLETE にし、完了日・証拠を記録し、元Issueへ設計完了コメントを残してください。最初の実装Issueが必要なら起票し、不要ならclose条件を満たす理由をTODOと元Issueへ明記してください。handoff更新とgenerate/check/selftestも行ってください。
完了後は次のTODOへ進まず停止してください。完了できない場合は COMPLETE にせず、何が足りないかと次の再開手順をTODOへ追記してください。
```

## 2. 単独で1本ずつ回す推奨順

原則は**1本ずつ**。複数x-highを同時に走らせると、結合時にhandoff/STATEや同じ正典表へ衝突しやすい。順番は設計の正解ではなく、詰まっている実装を早くほぐすための運用推奨である。

1. Issue #399: `work/todo/xhigh_music_infrastructure_399.md` — 感情山場と章量産の音楽基盤。R-61へ直接効く独立lane
2. Issue #137: `work/todo/xhigh_book_ui_patchouli_137.md` — Issue #173/#174/#175の3件を止めている書物/図鑑基盤
3. Issue #139: `work/todo/xhigh_carry_provenance_139.md` — S2-08完了後の携行証明・復路フィルタ。S2-09へ直接つながる
4. Issue #171: `work/todo/xhigh_base_interior_common_bin_171.md` — 拠点内装と共同箱/共同捨て場。#139の由来判定と意味が近いので後へ置く
5. Issue #160: `work/todo/xhigh_loot_chest_design_160.md` — 既存loot実装の追認/修正/close判断。経済供給の正本を先に決める
6. Issue #157: `work/todo/xhigh_salvage_forge_crafting_157.md` — 鍛錬台製作コストと素材供給。#160の供給判断を見てから詰める
7. Issue #362: `work/todo/xhigh_village_delivery_362.md` — 村宛48h配達。TX-VIL系の配達意味を先に決める
8. Issue #350: `work/todo/xhigh_stagnation_redelivery_350.md` — 淀み戻りの一般規則。#362の配達意味と衝突しやすいので後へ置く
9. Issue #347: `work/todo/xhigh_forecast_page_canon_347.md` — 予告頁の正典帰属。予告頁系の基準を先に決める
10. Issue #289: `work/todo/xhigh_forecast_multiplayer_selection_289.md` — 予告頁のmultiplayer選択。#347の帰属確定後に進める
11. Issue #354: `work/todo/xhigh_villager_aftermath_spawn_354.md` — TX-VIL後続住人。#362/#350と村・save・content registryが近いので後へ置く
12. Issue #239: `work/todo/xhigh_device_memory_identity_239.md` — 装置記憶の同一性。独立laneだがsave/正典を跨ぐ重い判断
13. Issue #179: `work/todo/xhigh_txlf_lore_landing_179.md` — TX-LF実文着地。実文そのものが成果で、コード側の詰まりを直接解かないので後半へ置く
14. Issue #474: `work/todo/xhigh_measurement_physical_removal_474.md` — measurement物理除去。技術・公開境界laneで、gameplay本体の設計渋滞を優先した後でも遅くない
15. Issue #557: `work/todo/xhigh_playtest_experience_design_557.md` — 実client探索の体験設計論点14件バッチ（初見導線・招待状閾値・boss殺傷圧・村成立の正典的意味など高複数を含む。2026-12-21の再検証で殺傷圧へ実機裏付けが入り垂直スライスの配信可否へ直結する論点となったため、構造laneが一段落したら早めに回すことを推奨）
16. Issue #576: `work/todo/xhigh_lettershop_discoverability_576.md` — 手紙屋開店の発見性（外観識別・羅針盤案内・外向け演出）。#557の非言語導線論点と隣接するので後へ置く
17. Issue #607: `work/todo/xhigh_harbor_water_crossing_607.md` — 港への渡水導線（緊急度高——chapter02主動線で溺死）。#557の非言語導線論点と隣接するので後へ置くが、実害が主動線の死亡なので#576より先でもよい

## 3. 並列で回す場合のlane

並列は推奨しない。やる場合でも、次の同じlane内は同時に進めない。特に同じ正典表・save schema・content registryへ触れるためである。矢印は厳密な設計依存だけでなく、同じ意味領域を二重に決めないための順序づけも含む。

- 携行/拠点lane：#139 → #171
- 経済/制作lane：#160 → #157
- 村/配達lane：#362 → #350、#362 → #354
- 予告頁lane：#347 → #289
- 独立lane：#399、#239、#179、#474
- 導線lane：#557 → #576

独立lane同士なら設計内容は衝突しにくいが、handoff/STATE生成物の結合衝突は残る。並列時はbranchを分け、完了PRを1件ずつmainへ入れてから次を再開する。

## 4. 完了後にmain側が見るもの

- `XHIGH_DESIGN_STATUS: COMPLETE` と完了日・証拠がTODOにある
- 元Issueへ設計完了コメントがある
- 最初の実装Issueが起票されている、または実装不要でcloseする根拠が明記されている
- handoff graphのgenerate/check/selftestが通っている
- main側は実装Issueがある場合はその受入条件だけを見て実装し、x-high未完の別Issueへ横入りしない。実装不要なら元Issueのclose根拠だけを確認する
