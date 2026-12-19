---
{
  "id": "HG-0303",
  "title": "fast/standard/full検証gate",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "検証をfast/standard/fullへ分け、CIはfast-onlyまたはstandardを実行する。standard startup smokeはcontrolled-flat/C1、full normal regressionはnatural/default JIT",
  "priority": 12,
  "issues": [
    272,
    421,
    424
  ],
  "prs": [
    273,
    423,
    425
  ],
  "refs": [
    "scripts/run-verification-gate.sh",
    "scripts/verification-sets.sh",
    ".github/workflows/build-security.yml",
    "scripts/run-vs-regression.sh",
    "scripts/run-vs-restart-regression.sh",
    "scripts/check_startup_smoke_profile.py",
    "scripts/check_workflow_ci_concurrency.py",
    "work/verification/startup_smoke_controlled_flat.properties",
    "work/audits/ci_concurrency_424_2026-12-19.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0101"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---
# fast/standard/full検証gate

## 現在有効な前提
- fast/standard/full gateは導入済みで、CIは変更分類に応じてfast-onlyまたはstandardを実行する。
- standardのstartup smokeはcontrolled-flat/C1で実行し、fullのnormal regressionではnatural/default JITを維持する。
- build-security CIはconcurrency groupをevent別に分け、main pushではcancel-in-progressを無効化する。各run先頭でevent/ref/run id/attempt/groupを記録する。

## 残リスク
- fullを全PRへ要求しない判断のため、構造変更では明示的なfull実行が必要である。
- standard startup smokeのcontrolled-flat/C1はtiming flakeを増やしうる。増えた場合はJIT profileだけdefaultへ戻す。
- main pushをcancelしないため、短時間に連続mergeするとhosted runner待ちが増えうる。main各commit検証を優先する。

## 次の行動
- 完了済み。変更種別に応じてfast/standard/fullを選び、runner追加時は中央集合へ登録する。

## 要点

検証の粒度を `scripts/run-verification-gate.sh` へ集約した。作業中は `fast`、PR/CIでは `standard`、構造変更・マイルストーン・保存やworldgenへ触れる大きい変更では `full` を使う。

## gateの意味

- `fast`: serverもGradle buildも起動しない静的gate。shell/Python構文、handoff graph、save schema、discard/placement/measurement lint、measurement fixture selftestを集計し、最後に全失敗を表示する。
- `standard`: fast相当 + Gradle build + measurement release gate + VERIFYなし本番起動smoke + controlled-flat/C1 startup smoke regression `vs15/vs02/vs03/vs04/vs05` + VS-37再起動 + OSV dependency audit。build-security CIは常にfastを実行し、standard分類では `standard --skip-fast`、fast-only分類ではGradle setupとstandard gateをskipする。
- `full`: standard + 広い通常回帰 + 保存/停止/再起動回帰 + measurement VS-39〜45。startup smokeは環境が違うためnormal regressionから除かず、natural/default JITでも実行する。VS-37再起動だけは重複実行から除く。

## 使い方

```bash
scripts/run-verification-gate.sh fast
scripts/run-verification-gate.sh standard
scripts/run-verification-gate.sh full
```

対象を絞る場合:

```bash
scripts/run-verification-gate.sh standard --startup-vs vs15 --startup-vs vs02
scripts/run-verification-gate.sh full --vs vs20,vs28 --restart-vs vs35 --measurement-vs vs39,vs44
```

## 検証

2026-12-15実施:

- `scripts/run-verification-gate.sh selftest` PASS。
- `scripts/run-verification-gate.sh fast` PASS。server/Gradle buildは未実行。
- 選択full smoke `scripts/run-verification-gate.sh full --startup-vs vs15 --vs vs15 --restart-vs vs37 --measurement-vs vs40` PASS。fast、Gradle build、release gate、VERIFYなし本番起動、VS-15 `pass=21 fail=0`、VS-37 write/verify再起動、OSV audit、VS-40 `pass=25 fail=0`、VS-40 restart write `pass=25 fail=0` / verify `pass=8 fail=0` を通し、standard済みのVS-15/VS-37重複回帰はskipされた。
- `full --vs vs99`、direct `run-vs-regression.sh vs99`、`run-vs-restart-regression.sh vs99` はserver/build前にexit 2でfail。
- `fast --skip-fast`、`fast --startup-vs vs02`、重複 `--vs vs20,vs20` はexit 2でfail。

## 注意

- server実行中にソースやscriptを編集しない。gateは既存の `mod/run*` serverプロセスを検出したら副作用前に中断する。
- `full` は長時間gateであり、無自覚な並列Gradle/server起動はしない。選択肢とrunner mappingは副作用前に全件validateする。
- 個別調査では従来どおり `scripts/run-vs-regression.sh vsXX` やmeasurement runnerを直接使ってよい。これらはdefaultではnatural world・通常JITのまま。個別runnerも未対応VSをserver起動前に拒否する。PR前の共通基準はgate側を使う。
- 検証対象の既定集合は `scripts/verification-sets.sh` が正本で、gateと通常/再起動runnerが共有する。measurement runnerは `scripts/run-vsNN-*measurement*.sh` 命名規約から一意に解決する。新しいmeasurement runnerを追加したら `UNDERSTORY_MEASUREMENT_VS` へ、保存/再起動を持つものは `UNDERSTORY_MEASUREMENT_RESTART_VS` へ登録する。未登録・重複runner・未知runner・未対応VS・重複選択はselftestまたは副作用前validateでfailする。この型はreview checklist D120へ記録した。
