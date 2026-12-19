# 77. 保存データschema棚卸し

<!-- GENERATED FILE: python3 scripts/check_save_schema.py generate -->

正本は `work/schema/save_schema_inventory.json`。このMarkdownは生成ビューなので直接編集しない。
schema_versionは保存データ容器ごとの版であり、プロジェクト全体で同じ番号へ揃えるものではない。追加フィールドは旧データで既定値へ読み替え、破壊的変更は同版の移行手続きを用意する（ADR-0007）。

最終更新: 2026-12-19

## SavedData

| class | data name | layer | schema | status | 責務 |
|---|---|---|---:|---|---|
| `BinBindingsData` | `understory_bin_bindings` | shared | 1 | versioned | 現実側ゴミ箱と国側の口の1対1紐付、同一箱再利用、開いた口の台帳 |
| `ChapterProgressData` | `understory_chapter_progress` | shared | 3 | versioned | 章IDごとの結末・binder/witness/blackoutとeffect state mapを保持する共有進行台帳。stagnation入力は保存しない |
| `ContentPlacementData` | `understory_content_placements` | shared | 6 | versioned | コンテンツ配置の実体化状態、配置schema、座標スナップショット、巡回実体の撃破終端、discard object世代ceiling |
| `DeathCustodyData` | `understory_death_custody` | personal_indexed_shared | 1 | versioned | 死亡時に預けられた個人インベントリと選択スロット |
| `ForeignWorldData` | `understory_foreign_world` | shared | 2 | versioned | 異物チャンクの地点、縁の地、フェイク覆いの共有world状態 |
| `LetterReplyData` | `understory_letter_replies` | personal_indexed_shared | 1 | versioned | C2-07返信待ち行列。owner UUID・投稿時刻・題名/署名・28字以内の引用・fingerprint・配送状態だけを保持し、active 64件/ownerとterminal最新32件/ownerへ圧縮する |
| `MolderEconomyData` | `understory_molder_economy` | shared | 2 | versioned | 没腐度経済に関わる素材の精・獣の記録と攻撃履歴 |
| `MoonWolfData` | `understory_moon_wolf` | shared | 1 | versioned | 月欠狼の共有戦闘状態、体力、参加者、討伐結果 |
| `MoonlightCycleData` | `understory_moonlight_cycle` | shared | 2 | versioned | 月齢・満月窓・転相状態など月周期の共有進行 |
| `OriginDeliveryData` | `understory_origin_deliveries` | shared | 3 | versioned | 由来物のactive snapshot、配達lifecycle、post-pickup compact archive、device/status/owner索引、owner×item degrade集計 |
| `SharedChronicleData` | `understory_chronicle` | shared | 1 | versioned | 章結末や世界の出来事を残す共有ワールド記録 |
| `SharedWorldStateData` | `understory_shared_world_state` | shared | 1 | versioned | 捨て場・共同区画など共有worldの割当と開通状態 |
| `SmallEncounterData` | `understory_small_encounter` | shared | 2 | versioned | 小遭遇の共有側実体状態と中断時体力 |
| `TwiceDiscardedData` | `understory_twice_discarded` | shared | 2 | versioned | 二度棄て・特大物の座行き記録。canonical individual memoryはdedupしたfull snapshot、普通のガラクタはowner×item種類×量集計 |
| `UnreadHarborFogData` | `understory_unread_harbor_fog` | shared | 1 | versioned | 第2章読まれなかった港の共有霧cell初期化・clear bit・全開放終端・mob由来静止手紙cap台帳 |
| `UnreadShipEncounterData` | `understory_unread_ship_encounter` | shared | 1 | versioned | 第2章座礁船bossのstate/paused state、装甲進行とrequirement cache、参加者、wave timing/seed、intermission開始・最後の巻き戻しphase、boss供給手紙ledger、F11 carriage、報酬pendingを保持。再起動後は絶対tickへ依存せずstateから再構成する |
| `VillageCommonDiscardData` | `understory_village_common_discard` | shared | 1 | versioned | 共同の捨て場へ預けられた物の所有者別貢献量。通常ガラクタの集約分類別累積・実物配送量・生成済み集約景観位置を保持し、集約後も由来を残す |
| `VillageOperationData` | `understory_village_operation` | shared | 1 | versioned | 村運用ループの施設利用回数と日次状態 |
| `VillageProgressData` | `understory_village_progress` | shared | 2 | versioned | 村から見たcanonical章IDごとの完了者と完了時刻の共有台帳 |
| `VillageReportData` | `understory_village_reports` | shared | 1 | versioned | 村報号数・種別・章ID・triggerと発行時title/headline/body snapshotを保持する共有ledger |

## Player attachments

| key | type | schema | storage | sync | copyOnDeath | status | 責務 |
|---|---|---:|---|---|---|---|---|
| `player_chapter01` | PlayerChapter01State | 2 | typed_nbt_serializer | none | true | legacy_migration_only | 旧第1章個別stateの読込専用migration source。新規読み書きはplayer_chapter_statesへ行う |
| `player_chapter_states` | PlayerChapterStates | 2 | typed_nbt_serializer | none | true | stable | 章IDごとの最終頁・結末・registry/forecast・preview delivery・hookと配置ID keyed interaction state。v2で個別forecast cache（target+fingerprint）をrootへ追加 |
| `player_discards` | PlayerDiscards | 5 | typed_codec | owner_only | true | stable | 捨て場生成、個人没腐度、発見済み異物、投棄直近32件ring/生涯統計、ロア取得、拾得登録、招待状状態 |
| `player_foreign_leftovers` | PlayerForeignLeftoversState | 1 | typed_nbt_serializer | none | true | stable | 異物片道で届かなかった品の個人残置レコード |
| `player_measurement` | PlayerMeasurementState | 3 | typed_nbt_serializer | none | true | stable | 計測イベントのsession/再起動跨ぎdedup、島訪問回数/現在島、異物発見dedup、捨て場初視認dedup、綴じUI開閉状態 |
| `player_molder` | PlayerMolderState | 2 | typed_nbt_serializer | none | true | stable | 没腐度の増減時計、閾値表示状態、アイテム没腐化進行、章IDごとの回復済み集合 |
| `player_nomi` | PlayerNomiState | 2 | typed_nbt_serializer | none | true | stable | ノミの出会い、命名、正典zone迷子判定/trigger/発火回数/回復via、嗅ぎ分け、salvage記録、異物片道の個人進行 |
| `player_prologue` | PlayerPrologueState | 1 | typed_nbt_serializer | none | true | stable | 序章の小選択、命名機会、初回帰還の個人進行 |
| `player_small_encounter` | PlayerSmallEncounterState | 2 | typed_nbt_serializer | none | true | stable | 没腐の塊・月下の小試練など小遭遇の個人結果と窪地別記録 |
| `player_village` | PlayerVillageState | 2 | typed_nbt_serializer | none | true | stable | 村初到達、手記受取、固定NPC対話・名を持たない住人との面識の個人進行 |

## raw attachment例外の扱い

`raw_typed_record_pending` は型付きrecord化が未完了の例外である。新規raw attachmentを増やさない。やむを得ず追加する場合は、先に個別Issueで型付きrecord化計画を作り、`raw_exception_reason` に期限付きの理由を書く。

## 運用メモ

- HG-0107h: measurement JSONLはworld saveデータではなく運用/解析成果物。session/再起動跨ぎdedupや島訪問などの最小状態だけをplayer_measurement schema v3へ保持し、イベントログ本体はSavedData/attachment schemaへ入れない。
- HG-0107hでは保存schemaの追加・版上げはない。event catalog・集計fixture・公開build marker検査はワールド互換性ではなくCI/運用gateとして管理する。

## 静的スキャン結果

- SavedData検出数: 20
- attachment検出数: 10
