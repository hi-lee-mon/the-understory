# Issue #501 名付けの台モデルと携行品アイコンの監査メモ

## 目的と判断

名付けの台がvanilla anvilモデル、携行品がvanilla bundle textureのままだと、主題装置に近い操作が既存要素の皮へ見える。docs/18の墨・紙・地・古金・朱の色と、docs/75の「低い祭壇」へ寄せ、外部素材なしのprocedural生成assetへ置き換えた。

## 設計判断

- 名付けの台は低い祭壇・開いた頁・名札を形で読めるblock modelにした。回転なしの村配置で成立するよう、正面差より上面の頁と立てた名札で意味を持たせた。
- 当たり判定は低い祭壇だけにし、頁や名札は乗り物・mobの衝突へ効かせない。ただし操作outlineは頁・名札まで含め、見えている場所を押しても開けるようにした。
- 携行品は色違いにしない。摘み籠は編み目と持ち手、通常袋は口を縛った小袋、大型は横長の補強帯、拡張は開いた口と継ぎ目で分ける。
- 朱は拾得に帰属するため袋の結び目だけへ限り、琥珀は読める物ではない携行品へ使わない。
- textureはprocedural生成の正本にし、block model JSONは手動正本にした。外部素材は使わない。

## 実装レビュー1回目

初版は当たり判定と操作outlineを同じ低い形へしていた。これでは衝突は低い祭壇に合う一方、見えている頁や名札を押しても背後を指す可能性があった。`COLLISION_SHAPE` と `OUTLINE_SHAPE` を分け、VS-31で「当たりは低い」「outlineは頁・名札まで高い」ことを確認するようにした。

## 実装レビュー2回目

block textureの破れを透明pixelで描いていた。solid render layerのblockでは透明依存が意図しない表示になりうるため、破れは不透明な紙色と墨線で描く形へ直した。この型はD258としてchecklistへ追加し、ui/client系変更でreview_contextへ出るようにした。

## 実装レビュー3回目

asset provenanceへ `block` kindを足しただけでは、将来block出力をitem entryへ混ぜても気づきにくい。valid block fixtureと、item entryへのblock出力混在の悪例をselftestへ追加した。あわせて、block modelのface UV未指定だと薄い頁・名札がtextureの一部だけを拡大表示するため、全faceへ `[0,0,16,16]` を明示し、VS-34で固定した。この型はD259としてchecklistへ追加した。クリティカル指摘なし。

## review checklist通過

主な確認はC5/C29/C31、D18/D237/D238/D239/D258/D259、E5/E13、U1/U2/U3/U6。容量・命名ルール・拾得分類は変えていない。16px contact sheetで4種の携行品が形で分かれることを確認した。shader OFFでも色以外の編み目・袋口・補強帯・継ぎ目で読める。画面そのものは変更していないため `work/ui_specimen/` は更新しない。

## 検証

- `scripts/gradle-run.sh compileJava` PASS
- `python3 scripts/check_asset_provenance.py check` PASS
- `python3 scripts/check_asset_provenance.py verify-regeneration` PASS
- `python3 scripts/check_asset_provenance.py selftest` PASS
- `python3 scripts/check_review_checklist_sync.py` PASS
- `python3 scripts/check_review_checklist_sync.py selftest` PASS
- `python3 scripts/review_context.py --selftest` PASS
- `scripts/run-verification-gate.sh standard` PASS（`/tmp/gate_standard_visual501_final.log`）
- VS-22 `pass=111 fail=0`
- VS-31 初回 `pass=48 fail=0`、outline/collision分離後も `pass=48 fail=0`
- VS-34 `pass=58 fail=0`

## 全件回帰の判断

codec/schema必須項目・保存schema・measurement contract・content registry意味は変更していない。runtime差は名付けの台の当たり/選択形だけで、配置と操作を見るVS-22/31とasset契約を見るVS-34で覆えるため、全件通常/再起動回帰は実施しない。

## 残リスク

- block modelは自動検証とtexture確認で仕上げたが、実clientでの距離別の見え方はまだ確認していない。
- 村配置は回転を持たないため、向き違いの部屋へ将来置く場合は専用の向き設計が必要になる。
