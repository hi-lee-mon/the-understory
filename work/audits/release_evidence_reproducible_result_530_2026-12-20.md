# 監査メモ: release evidence reproducible build結果記録（Issue #530）

日付: 2026-12-20
対象: `scripts/check_reproducible_build.py`・`scripts/create_release_evidence.py`・`scripts/check_release_evidence.py`・`scripts/check_release_evidence_workflow.py`・公開dry-run・docs/43/76

## 実装レビュー1回目

- checklist: C1/C2/E2/E5/E26/E31/D120/D230/D239/D264/D265/E7。
- 指摘: 再現性verifyが失敗したとき、以前成功した `mod/build/reproducible-build.txt` が残ると、失敗後のevidenceが古い成功報告を拾いうる。
- 対応: 再build開始時に同じrootのreportを消し、失敗時に古いreportが残らないfixtureを追加した。D266として再発防止へ登録した。
- 指摘: `check_reproducible_build.py` のevidence接続lintがcomment内の文字列をactive扱いしうる。
- 対応: shell/python風commentを除いて検査し、comment-only fixtureを追加した。
- 確認: reportが無ければevidence生成はfailし、署名要求時はcosignを実行しない。

## 実装レビュー2回目

- checklist: D230（同一判定集合の二次複写）、D265（証跡照合の部分一致）、E5（自明な検証）。
- 指摘: report key列と行形式がwriter・evidence生成・fixture・checkerへ複写され、将来のkey追加で片側だけ更新されうる。
- 対応: `REPRODUCIBLE_BUILD_KEYS` と `reproducible_build_lines` を `release_evidence_common.py` へ寄せ、writer/evidence/fixture/checkerで共有した。
- 確認: `REPRODUCIBLE_BUILD.txt` はkey=value厳密照合で、hashやresultの部分一致を使わない。verification.txtはkey単位、release-evidence.mdは行単位で照合する。

## 実装レビュー3回目

- checklist: D120（副作用前validate）、E26（否定系fixture）、E31（悪例を1件ずつ戻す）、E7（秘密情報を出さない）。
- 指摘: 生成元reportへ `key=value` でない行があってもparse時に落ち、evidence側の正規化で隠れうる。
- 対応: 生成元reportも正規のkey=value行形式であることを要求し、非正規形式fixtureを追加した。
- 指摘: 生成元reportと対象jarのSHA矛盾を直接fixture化していなかった。
- 対応: first SHAを壊したfixtureで生成がfailすることを追加した。
- 確認: 非正規report・mismatch report・report不在では署名しない。signed evidenceではrun情報とreproducible build結果の両方が必要になる。

## PRレビュー追加対応

- 指摘: 形式不正なsource reportでも、有効な値だけを正規化して写すとartifact verifyと公開dry-runが合格しうる。
- 対応: reproducible reportに何らかの不正がある時はevidence側resultを `invalid` へ落とし、非正規source report由来artifactがverifyでfailするfixtureを追加した。D267として再発防止へ登録した。
- 追加確認: 実生成evidenceで `python3 scripts/create_release_evidence.py` / `python3 scripts/check_release_evidence.py verify` PASS。

## 検証

- `python3 scripts/check_reproducible_build.py check/selftest` PASS
- `python3 scripts/create_release_evidence.py selftest` PASS
- `python3 scripts/check_release_evidence.py check/selftest` PASS
- `python3 scripts/check_release_evidence_workflow.py check/selftest` PASS
- `python3 scripts/create_publication_dry_run.py selftest` PASS
- `python3 scripts/check_publication_dry_run.py check/selftest` PASS
- `python3 scripts/check_reproducible_build.py verify-built-jar` PASS（first/rebuilt SHA一致）
- 実生成evidenceで `python3 scripts/check_release_evidence.py verify` PASS
- 実生成evidenceの `REPRODUCIBLE_BUILD.txt` がjar名・first/rebuilt SHA・`result=match`・commandを持つことを確認
- `python3 scripts/create_publication_dry_run.py --channel alpha` PASS
- fast gate PASS（`/tmp/gate530_fast_initial.log` / `/tmp/gate530_fast_final.log`）
- standard gate PASS（`/tmp/gate530_standard.log` / `/tmp/gate530_standard_reviewfix.log`、OSV direct 0件）

## 残リスク

- この証跡は同一source・同一toolchainのbyte再現性を示す。OS差・clean cache差まで保証するcontainer再現buildではない。
- report自体はworkflow内でverify stepを通ったことの自己申告であり、step順とevidence生成接続はworkflow lintで補強する。
- manual validation workflowの実走はIssue #523でblockedのままである。
