# Issue #515 font HarfBuzz guard 監査

## 目的と範囲

Issue #513で修正したoptional HarfBuzz差分が、guard削除やAPI指定ミスで静かに戻らないようにする。対象は `scripts/check_asset_provenance.py` のmanifest check/selftest/verify-regenerationである。runtime game logic・save schema・content registry意味・measurement contractは変更しない。

## 実装レビュー記録

### 1回目: fake module自体の信頼性

最初のfake `uharfbuzz` fixtureは、Python文字列内の `\n` 展開ミスでSyntaxErrorになり、検証対象ではなく検査側が壊れた。`FAKE_UHARFBUZZ` をcompileするselftestを追加し、検査fixtureそのものがPythonとして不正ならfast gateでfailするようにした。

### 2回目: 静的lintだけでは実効を証明できない

guard行を消すとstatic checkが先にfailする。これはfast gateでの早期検出として正しいが、`font.cfg` ではなく効かない設定だけを書いた場合や、文字列だけ残した場合の実効は分からない。そこでverify-regenerationのfont生成へfake `uharfbuzz` をPYTHONPATH注入し、`serialize_with_tag` が呼ばれたらsentinelを書くようにした。guardを実効だけ壊した反例では、sentinel検出と `font/cipher.ttf` mismatchの両方でfailすることを確認した（`/tmp/font_verify_fakehb_dynamic_negative.log`）。

### 3回目: fontTools未使用generatorへの過剰要求

kindがfontなら無条件でfontTools固有guardを要求すると、将来fontToolsを使わないgeneratorまで拒否する過剰制約になる。generator sourceが `fontTools` を参照する場合だけcanonical guardを要求するようにした。fontToolsを使う限りimport方法を変えた逃げ道は認めず、このrepoではcanonical実装を1つへ固定する。

## review checklist確認

`review_context.py --git-base origin/main` では core / verification-automation が出た。重点項目:

- D237: font binaryそのものは正規化せず、production bytesとの一致で比較する。
- D239: toolchain差を「実環境にたまたまあるか」へ任せず、fake optional dependencyで決定的に再現する。
- D164: 外部依存は増やさず、検証用fake moduleは一時directoryへ生成する。
- E26: guard削除と実効だけ壊した反例の両方でfailを確認した。
- E31: guard欠落fixtureとfake moduleのcompile selftestを追加した。
- E43/E44: fastの静的selftestだけでなく、standardのverify-regenerationで実生成する。

## 検証証跡

- `python3 scripts/check_asset_provenance.py check` PASS
- `python3 scripts/check_asset_provenance.py selftest` PASS
- `python3 scripts/check_asset_provenance.py verify-regeneration` PASS（`/tmp/font_verify_fakehb_final2.log`）
- 反例1: guard行削除ではstatic checkがfail（`/tmp/font_verify_fakehb_negative.log`）
- 反例2: guardを実効だけ壊した場合、fake serializer sentinelとcipher mismatchでfail（`/tmp/font_verify_fakehb_dynamic_negative.log`）
- 現行実装ではfake `uharfbuzz` 注入下でもproduction assetとbyte一致

## 全件回帰の判断

runtime game logic・save schema・content registry意味・measurement contractは変更しない。変更はPython検査scriptだけなので、全件通常/再起動回帰は不要と判断する。standard gateでasset再生成一致・build・公開package/evidence・smoke・VS-37再起動・OSV auditを確認する。

## 残リスク

- canonical guardの文字列をコメントへ残すだけならfast側は通りうるが、standard側のfake serializer sentinelとbyte不一致で止まる。
- fake `uharfbuzz` は本物のbit出力再現ではなく、optional serializerが呼ばれたことを決定的に検出する罠である。fontTools内部APIが大きく変わった場合はfake fixtureも同じPRで更新する。
