# Issue #426 配置・migration・転移FX純粋ロジックtest 実装レビュー（2026-12-19）

## チケットレビュー

### 第1レビュー
- 音楽stem設計はx-high委譲中なので、本Issueは正典解釈や新規体験設計へ踏み込まない範囲へ限定する必要がある。配置ID migration・配置索引・座標解決・転移FX時間軸は既存挙動の固定であり、ゲーム設計ではないと判断した。
- 対象を巨大service分割へ広げるとmeasurement/multiplayer/saveを跨ぐ設計になりうる。今回は純粋ロジックtestだけへ絞り、service分割は別Issueとした。

### 第2レビュー
- 単体testがserver/world/bootstrapへ寄るとIssue #340の高速層の意味がなくなる。追加testはMinecraft registry bootstrapを呼ばず、`ResourceLocation`とrecordだけで組み立てることを受入条件へ明示した。
- 本番実装を変えないことを優先し、test作成で見つかった挙動の違和感をその場で「修正」しない。仕様判断が必要なら別Issueへ分ける。

### 第3レビュー
- migration表の件数や一意性はclass初期化でも検査されるが、testはcanonicalize/deterministicGameplayKeyの利用者視点を見る必要がある。件数だけでなく往復読み替えと対象外IDを入れた。
- 転移FXは定数を写すだけにならないよう、方向による意味差（FOVの縮小/拡大・粒子上下・音程）と時間曲線の立ち上がり/平坦/余韻を確認する。

## 実装レビュー

### 第1レビューで見つかった問題
1. 初回testでoverlay alphaを `0x08` と期待し、fog full intensityを `0.08` と期待していた。実装はalpha `0xD8`、full intensity `0.12` で、こちらがVS-27の意図（濃い転調overlay・fullでも完全な闇へしない）と一致する。productionではなくtest期待を修正した。
2. `PlacementIndexTest` が `PlacementPositionsTest` 内のstatic helperへ隠れ依存していた。test同士の結合を避けるため `PlacementTestFixtures` へ分け、null terrainではなく `TerrainParameters.DEFAULT` を使うようにした。
3. horizontal areaの断言がcontainsAllだけで、余分な配置が混ざっても通りうる弱さがあった。exact一致へ直し、dimension跨ぎでtype/subject/chunkが漏れないtestを追加した。

### 第2レビュー
- `PlacementIndex` のchunk計算は負座標で `Math.floorDiv` が効くことを確認した。`-1` はchunk `-1`、`-17` はchunk `-2` であり、直感とずれやすい境界を固定できている。
- `PlacementPositions` は直接座標とanchorの両方指定/両方欠落をemptyへ返す。データlint側の責務と混ぜず、pure resolverの契約として固定した。
- `PlacementIdMigration` はnull/emptyを空文字へ正規化する現行契約を変えていない。testはその挙動を固定するだけで、本番挙動は変えていない。

### checklist通過
- C2/C4/E1/E2：testは実装を呼び、positive/negative両方を持つ。空振りの常時true断言はない。
- E3/D234：server起動やGameTestへ寄せず、pure unit test層へ留めた。`scripts/gradle-run.sh test` は2秒で終わり、configuration cache reuseでも実行された。
- D74：ID renameはcanonicalizeとdeterministicGameplayKeyの両方向で確認し、対象外IDまで固定した。
- D236/D240以降の運用型：新規checklist項目は不要と判断した。今回のtest期待取り違えは実装修正へ走らずtestを直した一般レビューで、特有の再発型ではない。

## 検証

- `scripts/gradle-run.sh test` PASS。31件すべてPASS（既存12件＋新規19件）。configuration cache reuseありでも2秒で実走。
- `scripts/run-verification-gate.sh fast` PASS。
- `scripts/run-verification-gate.sh standard` PASS。asset再生成一致・Gradle build・公開package artifact・公開build gate・本番smoke・built jar smoke・controlled-flat/C1 startup smoke・VS-37再起動・OSV direct 0件まで確認。

## 本番挙動への影響

- production source・save schema・content registry・measurement境界の変更なし。testファイルのみ。
