# Issue #428 Chapter 2初期霧gate clear修正の実装記録（2026-12-19）

## 根本原因

- 初期clearはoverlapではなく、16B cellの中心が矩形へ入るかで決まる。
- 旧 `gate_north_threshold` は `x=398,z=-101,width=18,length=11` で、cell中心が1件も入らなかった。
- fog gate anchorは `fog_gate_south z=-105`・`fog_gate_north z=-91`。実装後の `z=-105,length=15` はこの実幅に一致し、cell `(25,-7)` の中心 `(408,-104)` が入る。
- 旧VS-55は `(25,-6)` を見ていた。このcellはactive region外でdensity 0なので、初期clearが空でも `cleared=true` になっていた。

## チケットレビュー記録

1. 初版：データを実gate幅へ合わせる最小修正と、VS-55の空振り修正を同一Issueへ入れた。cell意味をoverlapへ変えないことを非対象へ明記した。
2. 第2版：「active cell中心へ実際に効くこと」がデータだけでは将来も崩れうるため、content lintとruntime validationを受入条件へ追加した。
3. 第3版：旧saveで初期bitがなくても見え方・進行判定へ残らないことを確認する必要があると判断し、実装でpure testを追加した。クリティカルな未解決指摘はない。

## 実装レビュー記録

- 指摘1：矩形データだけ直すと、今後の薄い矩形やずれた矩形が再び実効0件になりうる。対応：Python content lint・Java runtime validation・selftest bad例を追加した。実装中に一度、修正前データで `cell中心が1件も入らず初期clearが空です` を再現してからデータを直した。
- 指摘2：VS-55がactive外cellを見ていた。対応：active cell `(25,-7)` へ変え、density正・保存bitを確認するようにした。
- 指摘3：既存saveでは初期cell bitが無くても `visualCleared` がdynamic initial clearを見るため、見え方/進行へ不整合が残らないか確認が必要だった。対応：bit未保存の旧save相当dataで `visualCleared` がtrueになるpure testを追加した。
- 指摘4：`cellRangeForRect` は中心基準の範囲を返すように読める古いコメントと未使用の中心座標を返していた。対応：実態どおり「中心判定前の広め走査範囲」へ直し、戻り値は先頭4要素だけにした。呼び出し側は `UnreadHarborFogService` のみ。
- 残存判断：Python/Java validationは既存構造どおり二重である。言語が違うため単一正本化はできないが、Python側はselftest、cell意味自体はpure unit testで固定した。Java側は同じ16B cell中心規則をそのまま使う小さいguardであり、このIssueでは受け入れる。

## review checklist通過

- C/C4：正の経路として、active cellのdensity正・cleared・保存bitを確認する。
- D230：validation複写の扱いを上記のとおり判断した。
- E1/E45：active外cellの空振り合格を排除した。E45を新規追加し、本文と更新記録のsync lint PASSを確認した。
- その他の既存項目で、この変更に直接適用される未解決指摘はない。

## 検証記録

- `python3 scripts/check_content_definitions.py check` PASS
- `python3 scripts/check_content_definitions.py selftest` PASS（51件）
- `python3 scripts/check_review_checklist_sync.py` PASS
- `scripts/gradle-run.sh test` PASS（37件）
- `scripts/run-vs-regression.sh vs55` PASS（`pass=42 fail=0`）
- `scripts/run-vs-restart-regression.sh vs55` PASS（first `pass=42 fail=0` / restart `pass=7 fail=0`）

## 最終検証

- `scripts/run-verification-gate.sh fast` PASS
- `scripts/run-verification-gate.sh standard` PASS（asset再生成一致・build・公開package artifact・公開build gate・本番smoke・built jar smoke・controlled-flat/C1 startup smoke・VS-37再起動・OSV audit）
- 全件回帰実施：通常50件ALL PASS
- 全件再起動回帰実施：11件ALL PASS
- 実装PR：#429
