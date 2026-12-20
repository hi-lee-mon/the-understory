# Issue #541 転移container退避/復元helper共通集約の監査メモ

## 目的と判断

`snapshotContainer`/`restoreContainer` が `TransferService`（通常転移の復路filter rollback）と `ForeignTransferService`（異物転移filter rollback）でbyte identicalに重複していたのを、transfer packageの共通helper `ContainerSnapshots` へ集約した。gameplay意味・save schema・content registry・measurement contractは変えない。改善メモ（2026-12-20・#535実装レビュー）の未対応行を解消し、#139（携行証明）の実装が入る前に変更単位を1箇所へ揃える。

## 実装レビュー1回目

移動した2methodは双方のserviceでbyte identicalであり、helperの契約（snapshot/restore両方向のdeep copy、restore範囲はcontainer sizeとsnapshot sizeの小さい方）はjavadocで明示した。呼出し側4箇所は修飾を `ContainerSnapshots.` へ変えるだけで、評価順序・closeContainerのタイミング・filter適用順は据え置きである。

公開性を確認した。foreign packageから参照するためpublic classが必要だが、final class + private constructorの静的入れ物で、MOD公開APIの意図的な面とはみなさない。`ForeignPerceptionService` 等の分割前例と同じ内部utility扱いである。

## 実装レビュー2回目

他の重複有無を走査した。`getContainerSize()` を使う他service（CarryFilter・trashbin・molder・itemcache・death）はfilter・経済・cacheの走査であり、snapshot/restoreの退避/復元パターンではない。DeathLossCalculatorは喪失計算であってcontainer退避ではなく、本helperの利用者ではない。追加の集約対象はなかった。

依存方向を確認した。`ForeignTransferService` は既に `com.understory.transfer`（CarrySchema・TransferService）へ依存しており、helper追加で方向は変わらない。transfer→foreignの逆依存は発生していない。

## 実装レビュー3回目

`python3 scripts/review_context.py --git-base origin/main` でcore・privacy-containerの対象項目を確認した（`/tmp/review_context_541.log`）。C25（器の再構成）・C28（容量正典の例外化）・D89（入れ子個数への乗算）・D90（再帰scan上限）・D222（component無視の容量判定）へ該当する変更はない——container操作の意味を変えず、退避/復元の写し方だけを集約している。

中止条件の確認：集約で意味差が出る部分はなく、片側へ残した実装はない。クリティカル指摘なし。

## review checklist通過

core・privacy-containerの対象項目を通した。新規の指摘型はなく、review checklistの追記はない。D134どおりDevin Reviewのskip緑は証拠にせず、compile・JUnit・byte一致確認・全件回帰を証拠にする。

## 検証

- `scripts/gradle-run.sh compileJava` PASS（`/tmp/compile541.log`）
- JUnit 48件PASS（`/tmp/test541.log`）
- targeted回帰: VS-28 `pass=69 fail=0`、VS-29 `pass=67 fail=0`、VS-31 `pass=48 fail=0`、VS-35 `pass=95 fail=0`、VS-38 `pass=39 fail=0`。5件ALL PASS（`/tmp/vs541_targeted.log`）
- 全件通常回帰: 50件ALL PASS aggregate pass=2348 fail=0（`/tmp/vs541_full_normal.log`）
- 全件再起動回帰: 11件ALL PASS first/write pass=378 fail=0・restart/verify pass=340 fail=0（`/tmp/vs541_restart.log`）
- handoff graph generate/check/selftest PASS
- fast gate PASS（`/tmp/gate541_fast.log`）
- standard gate PASS: asset再生成一致・Gradle build・jar再現性・公開package artifact/evidence・measurement release gate・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件（`/tmp/gate541_standard.log`）

## 全件回帰の判断

runtime game logicに触る内部移動であり、転移rollbackは品の消失・複製へ直結するため、#535/#538と同じ基準で全件通常回帰と全件再起動回帰を実施する。

## 残リスク

- なし。#139の入れ子容器ルール確定時にhelperの利用方法が変わりうるが、変更は1箇所で済むのが本Issueの目的どおり。

## PR

- PR #542
