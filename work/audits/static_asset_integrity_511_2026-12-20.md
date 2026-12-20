# Issue #511 静的asset来歴・参照整合の監査メモ

## 目的と判断

`mod/src/main/resources/assets` 配下の全assetについて、generated manifestでcoverされる生成物と、生成対象外の静的assetを分けて管理する。本Issueではruntimeを変えず、静的asset manifest、coverage lint、blockstates/model/font参照lint、vanilla参照allowlistを追加した。生成asset側の再生成一致は `scripts/check_asset_provenance.py` の責務のまま残し、本lintは生成対象外の来歴と参照を持つ。

初回起票時はvanilla参照を存在確認の対象外とする予定だったが、実装レビューでE13の意味を再評価し、build前fast gateへclient resources jarを要求しない形へ変えた。最初は直接参照47件だけをNeoForge client-extra jarで確認し、`work/assets/vanilla_reference_allowlist.json` へ登録する方式とした。PRレビューでoverride先modelまで走査した結果、compass系64件が追加され、最終111件のallowlistになった。

## 実装レビュー1回目

初回実装では `minecraft:` namespace参照を無条件にskipしていた。これではE13の既出事例と同じく、vanilla model/texture名のtypoをlintで止められない。ただしfast gateはGradle build前に走るため、NeoForge client-extra jarの存在へ直接依存させるとCIが不安定になる。

修正として、vanilla参照は事前に実在確認したallowlist制へした。allowlistはMC/NeoForge versionを `mod/gradle.properties` と照合し、entriesはkind/id順・重複なし・minecraft namespaceのみを要求する。repo内で使われたvanilla参照が未登録ならfailし、逆に使われなくなったallowlist entryもfailにする。初回47件はclient-extra jarでmissing 0件を確認した。

あわせて、schema不正時にcoverage/reference検査へ進んで二重errorや例外を出さないよう、manifest schemaを通った場合だけ後段検査へ進む形へ直した。selftestへ未登録vanilla参照・欠損texture・欠損font reference/fileの否定fixtureを追加した。

## 実装レビュー2回目

allowlistが参照使用側と片側だけの台帳になると、古いentryが残って意味を失う。D230/D231と同じ片側登録の型なので、使用側とallowlistを完全一致させる。未使用entryはfail、未登録参照もfailである。

また、初期scanは `understory/blockstates` と `understory/models` だけを見ていた。現行のcustom resourceはunderstoryへ集中しているが、coverage対象には `assets/minecraft/font` のoverrideもあり、将来 `minecraft` namespaceのmodel/blockstate overrideが増えたときに棚外になる。参照scanは全namespaceの `*/blockstates/*.json`、`*/models/**/*.json`、`*/font/*.json` へ広げた。存在確認は従来どおり `understory:` のrepo内assetと、allowlist済み `minecraft:` 参照へ限定し、第三者mod namespaceは未確認としてfailにする。

provenanceは自由文のままだと分類の意味が薄れるため、project-authoredなresource JSONとpixel textureは固定語へ揃えた。third-party-bundledは `upstream-` 始まりを要求し、project成果との混同を防ぐ。

## 実装レビュー3回目

Rounded M+ fontの分類を再確認した。THIRD_PARTY_NOTICESと `scripts/generate-understory-fonts.py` を読むと、`body.ttf` はRounded M+の輪郭を使い、`faded.ttf` / `cipher.ttf` は同scriptによるproject派生fontだった。単純なupstream bundled fontとして登録すると加工経路を失うため、provenanceを `upstream-rounded-mplus-derived-project-font`、rights noteを派生明示へ修正した。この指摘型は新しいのでD263としてreview checklist本文と更新記録へ追加した。

font生成そのものも確認したが、現行 `generate-understory-fonts.py` は既定でcommit済み `body.ttf` を入力兼出力に使い、同じ入力からの2回生成でもbody/faded/cipherのsha256が変わった（`/tmp/font_regen_probe_511.log`）。fontTools version pin、timestamp/tableのdeterministic化、input分離、output-root化が必要で、これは本Issueの静的coverage化とは別の改修である。今回は現行binaryをsha256でpinし、派生経路を明示するところまで行い、byte再現性は残リスクとして改善メモと引き継ぎへ残す。

modelのtexture変数解釈はvanilla互換の完全な継承解決までは行わない。PRレビュー修正後は、同じmodel内でelementsへ書いたface texture変数は同じmodel内で定義するprojectルールにしている。現行assetではこの方が誤記を早く止められる。完全な継承解釈はクリティカルではないため打ち切る。

## PRレビュー修正

Devin Reviewの4件はすべて実在するlint抜けだったため修正した。

1. `edge_compass.json` のoverride先を `understory:item/affinity_compass_99` のような存在しないmodelへ変えても合格した。`overrides[].model` を検査へ入れ、vanilla overrideもallowlistと照合する。実際の `edge_compass.json` はvanilla compass/recovery compassの64件を参照していたため、client-extra jarでmissing 0件を確認してallowlistへ追加した。最終的なvanilla参照は111件である。
2. `naming_stand.json` のfaceを `#sidee` のような未定義変数へ変えても合格した。`elements[].faces.*.texture` が `#変数` 形であり、同じmodelのtextures内で定義されることを検査する。texture aliasが未定義変数や循環で解決できない場合もfailにした。
3. `cipher.json` からttf providerの `file` を消しても合格した。reference providerの `id`、ttf/bitmap providerの `file`、provider typeを必須化した。
4. static manifestで `license_file: null` / `notice_file: null` としても必須keyがある扱いで合格した。third-party-bundledでは両方を空でない文字列必須へ直した。

各修正には1種類ずつ悪例を戻す否定fixtureを追加し、selftestで確認した。

## review checklist通過

`python3 scripts/review_context.py --git-base origin/main` でcore・asset-generation・verification-automationの対象項目を確認した（`/tmp/review_context_511_initial.log`）。特にE13（参照asset実在）、D230（同一判定集合の複写）、E26（否定fixture）、E31（悪例を戻すselftest）、D237〜D239（binary/toolchain/生成入力）を確認した。

- E13: custom参照はrepo内実在、vanilla参照はclient-extra jar確認済みallowlistで確認する。
- D230: 音声参照は既存 `check_audio_assets.py` に残し、このlintへ複写しない。generated coverageはgenerated manifestを読むだけで、出力集合を複写しない。
- E26/E31: 未coverage・重複・sha256不一致・model/texture/font欠損・override参照欠損・未定義texture変数・font必須field欠損・null権利link・未登録/未使用vanilla参照を1種類ずつ戻しながらselftestする。
- D237〜D239: font binaryを今回deterministic再生成対象へ偽って登録しない。現行binaryのsha256 pinに留め、非再現性は残リスクとして明示する。
- E43/E44: runtime登録境界や公開jar配布境界は変えない。static lintだけでruntime意味を合格にしていない。

新規指摘型としてD263をchecklist本文と更新記録へ追加した。

## 検証

- `python3 scripts/check_static_asset_integrity.py check` PASS: `assets=243 generated=136 static=107 uncovered=0`
- `python3 scripts/check_static_asset_integrity.py selftest` PASS。positive fixtureに加え、未coverage・generated/static重複・sha256不一致・static重複・model/texture/font欠損・override参照欠損・未定義texture変数・font必須field欠損・null権利link・未登録/未使用vanilla参照・不正JSON・third-party license接続不足を確認
- vanilla参照111件はNeoForge client-extra jarでmissing 0件（`/tmp/vanilla_verify_511.log`）
- 初回fast gate PASS（`/tmp/gate511_fast_initial.log`）
- standard gate PASS。fast内でstatic asset check/selftest、asset provenance check/selftestもPASSし、asset再生成一致・Gradle build・公開package/evidence・measurement release gate・本番smoke・built jar smoke・startup smoke・VS-37再起動・OSV direct 0件まで確認（`/tmp/gate511_standard_after_review.log`）
- handoff graph generate/check/selftest PASS（105node、warning 0件、`/tmp/handoff511_final.log`）
- レビュー修正後fast gate PASS（`/tmp/gate511_fast_after_review.log`）

## 全件回帰の判断

runtime game logic・save schema・content registry意味・measurement contractを変更しない。変更は `scripts/`、asset台帳、review checklist、handoff/risk文書に限定されるため、全件通常/再起動回帰は不要と判断する。fast/standard gateで静的lintと既存のasset再生成一致・build・公開package確認を行う。

## 残リスク

- `scripts/generate-understory-fonts.py` は入力兼出力で、fontTools/save出力もbyte再現しない。fontのdeterministic regenerationとinput分離は後続Issueで扱う。
- vanilla allowlistは現行使用111件の確認済み台帳であり、vanilla asset全件catalogではない。新しいvanilla参照追加時はclient-extra jarで実在確認してentryを足す必要がある。
- model texture変数の継承解釈は完全なvanilla互換実装ではない。同じmodel内で書いたface texture変数は同じmodel内で定義するprojectルールなので、parent定義へ依存する複雑な継承を導入する場合はlint設計を再確認する。

## PR

- [PR #512](https://github.com/hi-lee-mon/the-understory/pull/512)
