# Issue #436 measurement foreign scan空間index化 監査メモ

## 実施日

2026-12-19

## 対象

- PR #437
- Issue #436
- `mod/src/main/java/com/understory/foreign/ForeignWorldData.java`
- `mod/src/main/java/com/understory/foreign/ForeignChunkService.java`
- `mod/src/main/java/com/understory/measurement/MeasurementGameplayService.java`
- `mod/src/main/java/com/understory/verify/Vs29ForeignChunkVerification.java`
- `mod/src/main/java/com/understory/verify/Vs40MeasurementGameplayVerification.java`
- `mod/src/test/java/com/understory/foreign/ForeignWorldDataIndexTest.java`
- `scripts/check_measurement_foreign_scan.py`
- `scripts/run-verification-gate.sh`
- `work/scrum/review_checklist.md`

## チケットレビュー

### 第1回

指摘: 全件scanを消すだけでは、`primed` の意味が変わる。従来は遠方siteも毎tick全件scanへ入り、近接前にprime済みになることがあった。
対応: prime意味を先に固定し、単純な近傍queryへ置き換えるだけにしない受入条件とした。

### 第2回

指摘: foreign台帳は `sites()` がmutable mapなので、indexだけ足すとclear/restore/直接変更でstaleになる。
対応: mutation境界をチケット scopeへ入れ、直接変更をcompile時に塞ぐ方針へした。

### 第3回

指摘: gameplay側の接触/共有発見scanまで同時最適化するとscopeが広がり、measurement歪み除去の検証がぼける。
対応: 今回はmeasurement foreign discoveryに限定し、gameplay側最適化は非対象へ明記した。

残指摘: reef layout走査も毎tickあるが、章数規模ではforeign site増加より小さい。別Issueで測って扱う。

## 実装レビュー

### 第1回

指摘: 初版は近傍queryへ変えたことで、遠方でprime済みのsiteが48B圏へ入った初回評価で発火せず、従来より1tick遅れうる。
対応: site台帳の構造世代ごとに1回だけvisible siteをprimeするcacheを足し、毎tick全件scanを避けつつ従来のprime意味を維持した。

### 第2回

指摘: prime scanを近傍判定より先へ行うと、生成直後siteが「生成/所有者紐付だけ」で発火し、VS-40の否定条件へ反する。
対応: prime scanを近傍候補判定の後へ移し、従来どおり生成直後siteは1回観測されてから発火する順序へ修正した。VS-40で再現確認後にPASSへ戻した。

### 第3回

指摘: radius `48` がmeasurementとlintへ複写され、D230の二次複写になる。さらにVS-40は遠方primeを直接証明していなかった。
対応: `ForeignChunkService.SHARED_DISCOVERY_RADIUS`を公開して単一正本へ寄せ、VS-40へ遠方で観測済みのsiteが48B圏初入評価で発火するfixtureを追加した。foreign.discovered件数は4から5へ更新した。

追加指摘: restoreFrom後のindex再構築がpure testへ無かった。
対応: NBT保存/復元を使うpure testを追加し、stale site除去と挿入順復元を確認した。

## review_checklist通過記録

- D230: radiusの単一正本化を実施した
- D234: pure unit testを実実行し、server/bootstrap依存を増やしていない
- D236/D244/D245: D244/D245を本文と更新記録の両方へ登録し、sync lint PASS
- E4: VS-40 fixtureは使い捨てrun dir内で完結し、本番worldへ残さない
- E5: 単にindex結果を再計算するのでなく、cell境界・負座標・挿入順・再登録・clear/restore・VS-40のmeasurement発火を見る

## 新規checklist項目

- D244 派生indexのmutation漏れ: 保存台帳からtransient index/cacheを作るとき、clear/restore/公開map直接変更をversionへ通さないとstale候補が残る型
- D245 検証失敗後もcommitへ進む改行連結: lint/test失敗後も後続commitが走らないよう、検証からcommitまでは`&&`で繋ぐ型

## 検証

```text
scripts/gradle-run.sh test: PASS（JUnit 43件）
scripts/run-vs40-measurement-gameplay.sh: PASS（pass=26 fail=0 / privacy PASS / contract rows=69）
python3 scripts/check_measurement_foreign_scan.py check: PASS
python3 scripts/check_measurement_foreign_scan.py selftest: PASS
python3 scripts/check_review_checklist_sync.py check/selftest: PASS
scripts/run-vs-regression.sh vs29: PASS（pass=67 fail=0）
scripts/run-vs40-restart-regression.sh: PASS（write pass=26 fail=0 / verify pass=8 fail=0）
scripts/run-vs41-discovery-measurement.sh: PASS（pass=15 fail=0）
scripts/run-verification-gate.sh fast: PASS
scripts/run-verification-gate.sh standard: PASS
```

save schema・measurement contract・content registryの形状は変更しない。runtime gameplayの生成/接触ルールも変更せず、measurement foreign discoveryの走査方法だけを変えるため、全件通常/再起動回帰は必須対象ではないと判断する。代わりにVS-40・pure unit test・standard gateのstartup/再起動smokeを使う。

## 残リスク

- gameplay側の`updateForeignContact`と共有発見scanは全件scanのままである。今回の対象外であり、将来foreign site数が増えたら別Issueで最適化する。
- indexは64B cellの中心bucketなので、siteが1箇所へ極端に集中した場合は候補数が減らない。通常の分散配置では全件scanより軽い。
