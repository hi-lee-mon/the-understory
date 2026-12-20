# Issue #455 foreign hot path中心index化 監査ログ

## 対象棚卸し（実装前）

player近傍で全件scanだった対象：

- `ForeignChunkService.onChunkWatch`
- `shouldSuppressInteraction` / `resendFakeBlock`
- `ensureLeftoverEntities`
- `ensureEdgeCompassOffer`
- `resolveCompassTarget`
- `discoverSharedForeignNear`
- `updateForeignContact`
- `emitForeignCue`
- `ZoneResolver.resolveReality`

全件scanを残す対象と理由：

- `synchronizeRealBlocks`: 近傍にいないsiteを含む全overlayの実ブロック追従が責務
- `processWorldgenStaging`: 全staged siteの生成をserver tickで少しずつ進める責務
- `occupiedSiteCenters`: 新規生成位置の重複回避には全中心が必要
- `MeasurementGameplayService.primeVisibleForeignSites`: structureVersionが変わった時だけvisible集合を再構築する既存のglobal処理。player tick定例ではない

## 実装レビュー第1回

指摘1: 既存の中心indexはforeignのみなので、`ensureEdgeCompassOffer`とcompass targetへそのまま使うとedge landを落とす。
対応: indexをall-site化し、`foreignSitesNear`はforeign filterを保つ。`sitesNear`をkind横断queryとして追加した。

指摘2: `onChunkWatch`のchunk交差は正方形判定なのに、中心queryは円形なので角を落としうる。
対応: `sqrt(2) * (8 + maxSiteRadius) + 1`の保守半径で候補だけを取り、厳密な`intersectsChunk`は従来どおり行う。

指摘3: overlay位置はsite中心から半径内だが、中央3x3は半径0相当でも作られうる。
対応: overlay queryは`maxSiteRadius + 2`で保守的に取り、厳密な`overlayBlocks.containsKey`は変えない。

## 実装レビュー第2回

指摘1: lintが`.sites().values()`の空白・改行を挟んだ形だけ見落としうる。
対応: method内判定は空白除去、全件scan owner抽出はregexでwhitespaceを許容する形へ直し、selftestへ改行fixtureを追加した。

指摘2: lintがhot method個別の置換だけを見て、別methodへの全件scan追加を見落としうる。
対応: `synchronizeRealBlocks` / `occupiedSiteCenters` / `processWorldgenStaging`だけを許可し、他methodの全件scanはowner単位でfailにした。

指摘3: measurement側の`primeVisibleForeignSites`はstructureVersion変更時だけの再構築なので、本Issueのplayer hot path全件scanと同じ扱いにしない。
対応: 残存理由へ明記し、既存measurement lintの対象範囲を変えない。

## 実装レビュー第3回

指摘1: all-site indexへ変えても`foreignSitesNear`のkind順・挿入順が変わると、重なったsiteの接触先や同距離target tieが変わる。
対応: index候補を台帳挿入順で返すunit testを追加し、`foreignSitesNear`はfilter後も同じ順を保つ。

指摘2: site半径をまたぐ`ZoneResolver.resolveReality`で固定20へ決め打つと、将来の半径変更で取りこぼす。
対応: index構築時の最大半径で候補を広く取り、厳密な`max(4, site.radius)`判定はsiteごとに行う`foreignSitesWithinOwnRadius`へした。

指摘3: 保存schemaを変えずにindexだけを変えるため、schema regression必須の対象ではないが、runtime game logicである。
対応: 全件通常回帰と全件再起動回帰を実施する。cache invalidateはput/replace/remove/clear/restoreを通ることをunit testで確認済み。

## review checklist通過

該当確認：

- D213 常駐tickの重いscan——本Issueはその型の削減であり、global処理だけ理由付きで残す
- D223 target選択の境界行列——owner/discoverer/edge/距離filterをquery前ではなく厳密filter側へ残す
- D244 派生indexのmutation漏れ——indexはtransient・membership versionでinvalidation、`sites()`はunmodifiable
- E45 cell/矩形判定の空振り座標確認——chunk交差は保守query＋厳密正方形判定へ分ける
- D245 検証失敗後もcommitへ進む改行連結——以降の検証・commitは`&&`で繋ぐ

新しい指摘型は現時点では未検出。回帰で新型が出れば追記する。

## 検証ログ

- pure unit test: `ForeignWorldDataIndexTest` 9件PASS
- fast gate: PASS（`foreign hotpath scan` / selftestを含む）
- 全件通常回帰: 50件ALL PASS（workers=4 launcher=direct）
  - 集計にはVS-07/18/22/28/29/35/53/54/55/56/57/58/59/60を含む
  - VS-54: `pass=49 fail=0`
  - VS-29: `pass=67 fail=0`
  - VS-18: `pass=32 fail=0`
- 全件再起動回帰: 11件ALL PASS（workers=4 launcher=direct）
  - 計測系restartも含み、VS-28 `pass=69 fail=0`、VS-35 first `pass=95 fail=0` / restart `pass=72 fail=0`、VS-53 first/restart `pass=116 fail=0`、VS-60 restart `pass=3 fail=0`

- VS-40 measurement gameplay: `pass=26 fail=0`、privacy lint PASS、contract rows=68
- VS-40 restart regression: write `pass=26 fail=0` / verify `pass=8 fail=0`、privacy lint PASS、contract rows=73
- VS-41 discovery measurement: `pass=15 fail=0`、privacy lint PASS、contract rows=57
- standard gate: PASS（asset再生成一致・Gradle build・release package/evidence artifact・measurement release gate・production smoke・built jar smoke・startup smoke 5件・VS-37再起動・OSV audit）

## closeout追記

- R-64を追加し、空間index queryが厳密条件より狭い場合の残存リスクを`mitigating`で受け入れた。
- RV-2026-12-20-04を追加した。
- D248をreview checklist本文と更新記録へ追加し、sync lint PASSを確認した。
- HG-0349を追加し、HG-0342の残リスクを中心index化済みの現状へ更新した。

- PR: #456
