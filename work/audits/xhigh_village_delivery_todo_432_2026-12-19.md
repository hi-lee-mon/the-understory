# Issue #432 村宛配達x-high設計TODO 監査メモ

## 実施日

2026-12-19

## 対象

- PR #433

- Issue #432
- `work/todo/xhigh_village_delivery_362.md`
- `work/todo/xhigh_design_delegation.md`
- `work/handoff/nodes/HG-0340-village-delivery-xhigh-design-todo.md`

## チケットレビュー

### 第1回

指摘: TODOが「実装しない」境界だけでは不足で、x-highがどこまで設計を詰めるべきか曖昧だった。
対応: 発火条件・時間意味・shared save schema・受取一意性・開封器・村発展度昇格・音/蓋/Toast/SER10・measurement/privacy・実装分割を成果物へ明示した。

### 第2回

指摘: 正典参照だけでは現行実装との衝突点が見えない。共同箱はcontainerではなく、素手帰還とアイテム投入を兼ねている。
対応: 現行実装の読む順番へ `VillageCommonBinBlock` / `VillageCommonDiscardService` / `VillagerReactionService` / C2-07配達機構を入れ、既存操作を壊さない前提と未決論点へ明記した。

### 第3回

指摘: `world.mailboat.creak` は正典にあるが現行音台帳へ未登録であり、音の追加はasset provenanceとライセンスへ波及する。
対応: 音行・生成pipeline・音台帳を読む対象へ入れ、provenance/manifest/字幕/ライセンスまで設計確認する条件を追加した。

残指摘: 新設設計docsの正確な番号はx-high側で現行docs体系を見て決める必要がある。クリティカルではないため、推奨候補と比較判断をTODOへ残したまま実装相当作業へ進める。

## 実装レビュー

### 第1回

指摘: TODO内で参照するADR名が実在しない仮名だった。
対応: 現行の `docs/30_adr/0004_story_state_model.md` / `0007_save_state_sync.md` / `0008_multiplayer.md` へ修正した。

### 第2回

指摘: `scripts/check_audio_assets.py` はpositional subcommandを必要とし、裸実行ではlintにならない。
対応: `check` と `selftest` の両方をTODOへ明記した。

### 第3回

指摘: 機械的なrepo参照パス検査で、未来の新設候補docsまで既存パス扱いになる余地があった。
対応: 新設候補をbacktick参照から外し「現時点では未作成」と明記した。最終検査ではmissing 0件。

## review_checklist通過記録

- 正典引用: docs/23・38/04・40・51・52・18・19・70の役割を分けて列挙した
- multiplayer/save/schema: 停止ゲート対象であることを先頭へ明記した
- 個別/共有の混線: C2-07個別配達と村宛共有配達を混ぜない前提を入れた
- 既存操作の破壊: 共同箱の帰還fallbackと投入を守る前提を入れた
- 実装範囲の膨張: 誤配・住人便・村発展体系全量を対象外へ明記した
- 検証可能性: epoch注入・FakePlayer 2人・restart・time compressionを未決論点へ入れた
- 音asset: 未登録音の生成・字幕・provenance・ライセンスを設計論点へ入れた

## 検証

```text
TODO内repo参照パス抽出: missing 0件
python3 scripts/handoff_graph.py generate: PASS（72 nodes）
python3 scripts/handoff_graph.py check: PASS（0 warnings）
python3 scripts/handoff_graph.py selftest: PASS
scripts/run-verification-gate.sh fast: PASS
```

runtime game logic・save schema・content registryを変更しないため、全件通常/再起動回帰は不要と判断する。

## 残リスク

- TODOは設計の入口であり、Issue #362の設計そのものは未完である。
- `XHIGH_DESIGN_STATUS` が `COMPLETE` になるまで実装へ進めない。
