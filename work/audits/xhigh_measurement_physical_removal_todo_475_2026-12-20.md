# x-high TODO整備監査 — Issue #475 / Issue #474（2026-12-20）

## 目的

Issue #474（measurement実装classの公開jar物理除去）をx-highへ渡す自己完結TODO `work/todo/xhigh_measurement_physical_removal_474.md` の品質を確認する。物理除去方式やsave migration方針はmainで確定せず、x-highが依存関係を漏らさず設計できるかだけを見る。

## レビュー1回目：参照と機械検証

### 指摘

- measurement物理除去はclass削除だけでなく、network payload、client echo、release gate、save attachment、build marker、measurement contractへ跨る。初版だけでは読む対象が不足しうる。

### 対応

- `MeasurementRuntime`、3段gate、`TheUnderstory` の3 guard、optional network payload、`PlayerMeasurementState` schema_version 3/copyOnDeath/client非同期、`mod/build.gradle` のmarker生成、release gate checkerをTODOへ明記した。
- measurement package9 classとpayload4 class、参照概数（measurement package外161行、verify62行、verify外99行）を棚卸しとして入れた。

### 検証

```text
TODO内repo参照欠落: 0件
x-high design todo check passed: 14 todo(s)
x-high design todo selftest passed
measurement release gate check passed
measurement contract check passed
```

## レビュー2回目：resource/content schema依存

### 指摘

- measurement resourceはclassと別に存在する。`measurement_item_pickup_map.json`、`measurement_sound_catalog.json`、chapter01/02のtrigger JSON、production chapter JSONの `measurement_hooks` / `measurement_trigger_files` がある。
- `check_content_definitions.py` は `measurement_trigger_files` をverification用keyとして扱う。resource/catalogをclassと同じ感覚で消すと、content registry schemaとlintを壊しうる。
- 公開jarからverify classは除外済みでも、verify sourceはmeasurementへcompile依存している。公開jar基準だけで設計するとcompile境界を見落とす。

### 対応

- resource/content依存を独立節へ追加した。
- inert metadataとactiveな収集実装を分ける論点、trigger resourceのplaytest専用化、content definitions lint整合を未決論点へ追加した。
- `ContentDefinitions.java` / `UnderstoryContentManager.java` / measurement resourceを読書順へ追加した。

### 検証

```text
TODO内repo参照欠落: 0件
x-high design todo check passed: 14 todo(s)
```

## レビュー3回目：概数の解釈とsave/network実証

### 指摘

- verify外99行は一意な呼出し数ではない。`MeasurementRuntime` のmarker文字列やnetwork登録、コメントを含みうるgrep概数なので、「gameplay hookが99件」と読むと分離コストを誤る。
- save attachmentの未登録化とoptional network payloadの片側欠落は、NeoForge仕様または最小実験なしに断定できない。推測で設計するとsave破壊や接続拒否を見落とす。
- TODO内の論点番号が編集途中で重複し、x-highでの参照に使えない状態になった。

### 対応

- 99行をgrep概数と明記し、実gameplay hook・登録・marker文字列・コメント/誤検出へ分類する作業へ変えた。
- save attachmentとoptional payloadの両方について「推測で書かずdocs/codeまたは最小実験で確認」を必須作業へ入れた。
- 未決論点を1〜31へ連番化し直した。

### 検証

```text
x-high design todo check passed: 14 todo(s)
TODO内repo参照欠落: 0件
```

## 最終静的確認

```text
TODO内repo参照欠落: 0件
x-high design todo check passed: 14 todo(s)
x-high design todo selftest passed
measurement release gate check passed
measurement contract check passed
```

## PR

- PR #476: https://github.com/hi-lee-mon/the-understory/pull/476

## 結論

`work/todo/xhigh_measurement_physical_removal_474.md` は、x-highがIssue #474を再開するための前提・現行hardened inclusion・hook/save/network/build/resource/content依存・比較案・未決論点31件・禁止事項・検証を自己完結で持つ。main側では分離方式やsave migrationを確定していない。
