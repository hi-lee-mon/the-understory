# Issue #513 font deterministic generation 監査

## 目的と範囲

Issue #511で残ったfont生成のbyte再現性と入力分離を解消する。対象は `scripts/generate_understory_fonts.py`、generated/static asset manifest、asset provenance checker、fontTools pinである。runtime game logic・save schema・content registry意味・measurement contractは変更しない。

## 実装レビュー記録

### 1回目: 入力分離とD238

生成scriptはproduction `body.ttf` を入力兼出力に使っていた。これはD238の自己再確認なので、現行bodyとbyte同一なproject-frozen sourceを `work/assets/generator_inputs/fonts/understory_body_source.ttf` へ分離した。さらに入力がbinaryでdiffを読みにくいため、`understory_body_source.ttf.sha256` を追加し、generatorがsha256不一致なら起動直後にfailするようにした。破損入力でexit 1になることを `/tmp/fontbad.log` で確認した。

### 2回目: 権利分類とstatic coverage

派生TTFをgenerated manifestへ移すと、OFL本文だけがstatic側へ残り、従来の `font-bundle` は「ttfを1件以上持つ」前提に反した。license本文をfont bundleと偽らず、`license-text` kindをstatic checkerへ追加して分けた。generated/static overlapは0件のまま、coverageは generated 139件・static 104件になった。

### 3回目: 再生成一致とtoolchain

fontToolsの `TTFont.save` は既定で `head.modified` へ保存時刻を入れる。`recalcTimestamp=False` で開き、入力のtimestampを固定bytesとして保持するようにした。同一入力から2回生成した `body/faded/cipher` はすべてbyte一致で、productionの3件とも一致した。hash pin済みwheelのclean venvでも同じhashを確認した。`fonttools==4.65.0` を `requirements-assets.txt` へexact hash pinした。

あわせて、generated manifestの命名規約 `scripts/generate_*.py` に合わないhyphen名だったため、`generate_understory_fonts.py` へrenameした。運用参照はmanifestと改善メモ側を新しいpathへ合わせた。過去監査内の旧pathは当時の事実記録として残す。

### PRレビュー指摘: optional HarfBuzz差分

Devin Reviewで、環境に `uharfbuzz` があるとfontToolsがcipher fontのGSUB/GPOS serializationへHarfBuzz repackerを使い、同じ入力でも別bytesになる指摘が入った。実際に `fonttools==4.65.0 + uharfbuzz` のvenvで生成すると `cipher.ttf` だけhashがずれることを再現した。`font.cfg[USE_HARFBUZZ_REPACKER] = False` でpure Python serializerへ固定し、uharfbuzz有無の両方で `body/cipher/faded` がproductionとbyte一致することを確認した（`be626b1`）。

## review checklist確認

`review_context.py --git-base origin/main` では core / asset-generation / verification-automation / ui-client / process-handoff が出た。重点項目の確認:

- D120: `--output-root` は生成前にargparseで受け、入力sha256を生成前に確認する。
- D237: font binaryそのものは正規化せず、byte一致で比較する。
- D238: production `body.ttf` は入力に使わない。
- D239: fontTools wheelをhash pinし、CIと同じ `requirements-assets.txt` で確認する。
- D13/E14: TTF bytesは現行productionと一致するため、font providerの並列読込やUI寸法へ意図変更は入れていない。
- E13: generated/static両manifestでfont file参照とOFL本文の存在をlintする。
- E31: static checkerとprovenance checkerのselftestへlicense-text/font contractの悪例を追加した。
- E43/E44: static lintだけでなくstandard gateのverify-regenerationで実生成する。

## 検証証跡

- 2回生成比較: `/tmp/fontout1/font/*.ttf` と `/tmp/fontout2/font/*.ttf` が全件一致（`diff=0`）
- production比較: 生成した `body/cipher/faded` のsha256は現行productionと一致
  - body `77f20faf61cdc490e7adeb8aa1e08f78a1f3089a68f20de02c3c605ad0ae2c78`
  - cipher `931395b2827e93bbffa1e4ce954443a63aa1a6a15733510c575a55efd7808e1e`
  - faded `2f0c20419373ebcd63936a3f756bbf05d3a8272d49f57240087866ff2136d616`
- clean venv install PASS: `/tmp/fontreq_install.log`（`--require-hashes`、fonttools 4.65.0を含む）
- clean venv生成hash一致: `/tmp/fontgen_venv.log`
- `uharfbuzz` 有無の両venvで `body/cipher/faded` がproduction hash一致（`/tmp/font_hb_gen_fixed2.log`・`/tmp/font_nohb_gen_fixed2.log`）
- 入力sha256破損reject: `/tmp/fontbad.log` exit 1
- `python3 scripts/check_asset_provenance.py check` PASS
- `python3 scripts/check_asset_provenance.py selftest` PASS
- `python3 scripts/check_asset_provenance.py verify-regeneration` PASS（`/tmp/font_verify_regeneration.log`）
- `python3 scripts/check_static_asset_integrity.py check` PASS: `assets=243 generated=139 static=104 uncovered=0`
- `python3 scripts/check_static_asset_integrity.py selftest` PASS
- PRレビュー修正後fast gate PASS（`/tmp/gate513_fast_final2.log`）
- PRレビュー修正後standard gate PASS（`/tmp/gate513_standard_after_review.log`）

## 全件回帰の判断

runtime game logic・save schema・content registry意味・measurement contractは変更しない。TTF bytesも現行productionと一致し、Java実行系は変更しないため、全件通常/再起動回帰は不要と判断する。standard gateではasset再生成一致・Gradle build・公開package/evidence・measurement release gate・production startup smoke・production jar startup smoke・startup smoke regression・VS-37再起動・OSV auditを確認する。

## 残リスク

- fontToolsやPython runnerの版を上げるとfont bytesが変わりうる。optional dependencyの有無による差はHarfBuzz repackerを無効化して抑止済みだが、更新時は意図的に全fontを再生成し、hash一致と画面確認を同じPRで行う。
- project-frozen inputはupstream原本そのものではなく、Rounded M+派生の固定入力である。upstream原本へ戻す場合は別Issueで正確な版とlicense確認を行う。
- TTF bytesは現行と一致するため今回の視覚確認はshader/実clientで再確認していない。font描画結果を変える将来変更では実機確認が必要。
