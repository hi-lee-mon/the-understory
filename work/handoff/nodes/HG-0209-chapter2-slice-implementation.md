---
{
  "id": "HG-0209",
  "title": "第2章垂直スライス実装列",
  "type": "workstream",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "C2-01地形基盤からC2-09音/演出/measurement/性能最終polishまで完了。第2章垂直スライス実装列は完了し、正式stem音楽基盤はIssue #399、実client計測はHG-0111へ引き継ぐ",
  "priority": 120,
  "issues": [
    372,
    373,
    374,
    379,
    385,
    388,
    391,
    393,
    395,
    397,
    400,
    140
  ],
  "refs": [
    "docs/79_chapter02_slice_implementation_plan.md",
    "docs/34_chapter_plots/02_unread_harbor.md",
    "docs/16_structures_dungeons.md",
    "docs/38_numeric_tables/03_bosses.md",
    "docs/38_numeric_tables/04_mobs_economy.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "depends_on",
      "target": "HG-0108"
    },
    {
      "rel": "implements",
      "target": "HG-0200"
    }
  ]
}
---

# 第2章垂直スライス実装列

## 現在有効な前提
- C2-01は実装済みで、地形feature、港biome/地表材、navigation route、月の林→港接続、VS-52、全件回帰まで揃った。
- C2-02は実装済みで、港構造・座礁船piece・gate foundation・VS-53・全件回帰まで揃った。詳細はHG-0318。
- C2-03は実装済みで、END/lore/素材/宝箱、章アフィニティ配達、gate連携、VS-54まで揃った。詳細はHG-0319。
- C2-04は実装済みで、開封・共有霧cell・N-MOB-003・素材drop・VS-55まで揃った。詳細はHG-0320。
- C2-05は実装済みで、3幕boss、wave供給、boss供給手紙、貨物室封鎖、F11配送、intermission/restart、VS-56まで揃った。詳細はHG-0321。
- C2-06は実装済みで、結末綴じ、選択別世界差分、灯台守救出/移転、手紙屋開放、SER/NOMI/村報、VS-57まで揃った。詳細はHG-0322。
- C2-07は実装済みで、返信台帳、救出前投函の遅延返信、1日/FIFO、誤配、保存寿命/privacy、VS-58まで揃った。詳細はHG-0323。
- C2-08は実装済みで、boss報酬ORIGIN、羅針盤attunement、アフィニティ配達物案内、再取得、返信素材識別、VS-59まで揃った。詳細はHG-0324。
- C2-09は実装済みで、Chapter2正典音、港ambient/theme02交代、measurement trigger/scene、VS-60、client性能matrix補助行まで揃った。詳細はHG-0325。
- #373は完了し、地形常時生成・共有結末record判定・未クリア時コンテンツ非活性の共通ゲートがdocs/13 §4へ確定した。
- #374は完了し、`personal_instance`・`acquiredBy`正本・旧`taken_by` migrationがC2-03へ使える状態になった。

## 残リスク
- R-57は返信台帳についてclosed。将来の住人便が同じ保存境界を外れた場合は復活させる。R-55は#373、R-56は#374、R-59は#356で解消済み。
- R-58の初到達pop-in/tick負荷はwatching。実clientの見え方とworldgen移行判断は未完了。
- R-60の章アフィニティ展示集積はwatching。容量規則を緩めず、開封・mob・boss報酬を追加した実clientのentity負荷と可読性を見る。
- R-61のtheme02品質/無音寄りboss戦はwatching。正式stem基盤とboss曲はIssue #399で解く。
- 地形・構造物・開封・ボスを1Issueへ結合するとレビュー不能になるため、docs/79のC2分割を崩さない。

## 次の行動
- 第2章実装列は完了したため、次はIssue #399の章横断音楽stem基盤を熟考する。実client性能計測はHG-0111のユーザー手動計測を待ち、自動起動しない。

## 要点

C2-01は地形・バイオーム・地表材・navigation route・環礁間接続の基盤。これがないと構造物・開封・ボス・結末の配置点を検証できない。C2-02以降はdocs/79の分割どおり、構造物、個別層/アフィニティ/配置、霧/開封/N-MOB-003、船ボス、結末/救出、返信、報酬、音/演出/マルチ/性能の順で進め、C2-09まで完了した。chapter02は音・演出・measurement・server性能sceneまで含む垂直スライスとしてplayableになった。次の主線は章横断音楽stem基盤で、実client最終確認はHG-0111へ残る。

## C2-01完了記録（2026-12-17）

- 地形feature `path` / `ellipse_flat` / `ellipse_rise` / `basin` を配置JSONへ追加し、Chapter 2はJavaの場所名分岐なしで生成する。
- `unread_harbor` biome、layout biome holder codec、港の地表材、navigation route 3件、月の林→港banked接続を実装した。
- 遠景はduplicateなdistant layoutを足さず、slice layout上の`view_landmark` anchorを正本にする。
- VS-52 pass=50 fail=0。全件通常回帰42件ALL PASS、全件再起動回帰3件ALL PASS、fast/standard gate PASS。
- 接続開始点はIssue例示の北東端より西へ寄せた。例示座標は摘み取りの丘の外周壁へ入り、中心線が70付近まで登って歩行不能になるため。arenaを壊さない西側土手を採用した。

## #373完了記録（2026-12-17）

- 第2〜4章共通ゲートをdocs/13 §4へ確定した。地形は常時生成し、解放判定は共有結末recordだけを見る。
- 未クリア時はコンテンツ非活性＋環境抑制＋「まだ読めない」応答とし、不可視壁・強制送還を使わない。
- Chapter 2適用と検証観点をdocs/79 §5.2/§14、マルチ混在をdocs/32 §6へ反映した。詳細はHG-0315。

## #374完了記録（2026-12-17）

- `personal_instance`を導入し、Chapter 1 END01〜04を未取得者全員が拾える個別取得へ修正した。
- 取得の正本は`ContentPlacementData.acquiredBy`で、旧`taken_by`はlazy migrationし、既存entity/componentもcanonical configureで昇格する。
- VS-16 pass=36 fail=0、VS-37 verify pass=48 fail=0、全件通常回帰42件・再起動回帰3件ALL PASS、fast/standard gate PASS。
- 詳細はHG-0314とPR #377を参照する。

## C2-02完了記録（2026-12-18）

- 港構造12件、座礁船4piece、deterministic NBT、`HarborStructureBuilder`、`ChapterGateService`、VS-53を実装した。
- VS-53 `pass=116 fail=0`、piece materialize p95 11.01ms。全件通常回帰43件・全件再起動回帰4件ALL PASS。
- #356の保存停止hangはPR #383で解消して統合した。詳細はHG-0317とHG-0318を参照する。

## C2-03完了記録（2026-12-18）

- END/lore/素材/宝箱/environment_textを配置し、章アフィニティ配達を倉庫・貨物山・郵便受けへ実装した。
- VS-54 `pass=49 fail=0`、全件通常回帰44件・全件再起動回帰5件ALL PASS、fast/standard gate PASS。
- forecastの素材source消費と正典分類を修正し、再起動永続化はVS-37でundelivered/materialized/picked・`acquiredBy`・loot開封・delivery recordまで確認した。
- 詳細はHG-0319とPR #386を参照する。

## C2-04完了記録（2026-12-18）

- 開封行為、共有霧cell、N-MOB-003、素材drop、forecast source、sound/measurement、VS-55を実装した。
- VS-55 `pass=42 fail=0`、VS-55 restart `pass=7 fail=0`。全件通常回帰45件・全件再起動回帰6件ALL PASS、fast/standard gate PASS。
- authored手紙は`personal_instance`、mob由来静止手紙は共有の一点物。boss供給手紙はC2-05で別modeへ分ける。
- VS-28の再起動entity preload flakeも検証ハーネス側で修正し、D192へ記録した。詳細はHG-0320とPR #390を参照する。

## C2-05完了記録（2026-12-18）

- 3幕boss、wave供給、boss供給手紙、貨物室封鎖、F11配送、intermission/restart、measurement、VS-56を実装した。
- VS-56 `pass=71 fail=0`、restart `pass=6 fail=0`、restart_f11 `pass=2 fail=0`。全件通常回帰46件・全件再起動回帰7件ALL PASS、fast/standard gate PASS。
- 実装レビューでD193〜D200を追加した。詳細はHG-0321とPR #392を参照する。

## C2-06完了記録（2026-12-19）

- 結末綴じ、選択別世界差分、灯台守救出/移転、手紙屋開放、SER/NOMI/村報、measurement、VS-57を実装した。
- VS-57 `pass=86 fail=0`、restart `pass=4 fail=0`、measurement `pass=92 fail=0`。全件通常回帰47件・全件再起動回帰8件ALL PASS、fast/standard gate PASS。
- 一度きりdisplayはdeterministic UUIDでrestart後の複製を防ぎ、SER01/NOMI01/SER02/次章予告の順序競合をpost-clear対話pendingで分離した。
- 実装レビューでD201〜D215を追加した。詳細はHG-0322とPR #394を参照する。

## C2-07完了記録（2026-12-19）

- 返信台帳、救出前投函の遅延返信、1日/FIFO、誤配、保存寿命/privacy、VS-58を実装した。
- VS-58 `pass=40 fail=0`、restart `pass=6 fail=0`、measurement `pass=43 fail=0`。全件通常回帰48件・全件再起動回帰9件ALL PASS、fast/standard gate PASS。
- L1 postは9×2へ拡張し、旧9件world migration、招待状配送優先、満杯時queued、expired非消費、空owner非生成まで検証した。
- 実装レビューでD216〜D220を追加した。詳細はHG-0323とPR #396を参照する。

## C2-08完了記録（2026-12-19）

- boss報酬ORIGIN、羅針盤attunement、アフィニティ配達物案内、type2予約/type3実装、再取得、返信素材識別、VS-59を実装した。
- VS-59 `pass=36 fail=0`、restart `pass=6 fail=0`、measurement `pass=38 fail=0`。全件通常回帰49件・全件再起動回帰10件ALL PASS、fast/standard gate PASS。
- 初回通知は一度きり対話の後ろへ送り、target選択はattunementなし・他人所有・activeなし・160B外fallback・custody枯渇まで検証した。
- 実装レビューでD221〜D225を追加した。詳細はHG-0324とPR #398を参照する。

## C2-09完了記録（2026-12-19）

- Chapter2正典9音と`music.theme.02`を生成/登録し、既存6音をmono化、音台帳lint、港ambient/theme02交代、共有汽笛、定位paper.drift、measurement scene、VS-60を実装した。
- VS-60 `pass=49 fail=0`、restart first `pass=1 fail=0` / restart `pass=3 fail=0`、measurement `pass=66 fail=0`。全件通常回帰50件・全件再起動回帰11件ALL PASS、fast/standard gate PASS。
- 正式なstem boss曲は単発実装せずIssue #399へ送り、座礁船戦の音楽抑制は暫定措置として明示した。実装レビューでD226〜D232を追加し、VS-35再起動flakeはD192どおり検証側で修正した。
- 詳細はHG-0325とPR-C209を参照する。

## C2-02起票記録（2026-12-18）

- C2-02はIssue #379として起票済み。既存materialize基盤＋大型構造の物理分割＋deterministic NBTを推奨案とし、正式worldgen移行は将来refactorへ分けた。
- gate抑制帯のデータ境界と共有結末record判定だけをC2-02へ入れ、開封・拾得・mob・bossのactivation抑制はC2-03以降へ接続する。
- #380を先に直す理由は、C2-02が構造kind追加でcontent registry contractを触り、現行CIでは`ContentRegistries.java`の監視漏れとmain push証跡欠落があるため。
