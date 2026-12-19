# Issue #421 startup smoke controlled flat/C1実装の検証記録（2026-12-19）

正本Issue: #421。前提となる設計計測は `work/audits/startup_cpu_358_2026-12-19.md`。

## 実装境界

- `UNDERSTORY_REGRESSION_WORLD_PROFILE`：default `natural`、明示時だけ `controlled-flat`
- `UNDERSTORY_REGRESSION_JIT_PROFILE`：default `default`、明示時だけ `c1`
- standard gateのstartup smoke呼び出しだけ `controlled-flat` + `c1`
- controlled flatのproperties正本は `work/verification/startup_smoke_controlled_flat.properties`
- 計測scriptは `scripts/measure-startup-smoke-batch.py`。CPUはjava server processのthread差分で、Gradle preflightは含めない相対比較

## 実装後の初期確認

- invalid world profileはstatus 2のusage error
- invalid JIT profileはstatus 2のusage error
- default実行のVS-15：`pass=21 fail=0`、wall 20秒。server.propertiesは `level-type=minecraft\:normal` で、natural/defaultが維持されている
- `scripts/check_startup_smoke_profile.py check` PASS
- `scripts/check_startup_smoke_profile.py selftest` PASS（default変更・gate漏れ・natural通常回帰欠落・bedrock only退化を検出）

## 対照計測

これから同一branch・同一machine・同一scriptで以下を実行する。

1. fresh baseline：`--world-profile natural --jit-profile default --workers 2`
2. 推奨profile：`--world-profile controlled-flat --jit-profile c1 --workers 2`
3. standard gateと同じ `env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat UNDERSTORY_REGRESSION_JIT_PROFILE=c1 scripts/run-vs-regression.sh` を2回連続実行

## 同一script対照の結果（workers=2）

| 条件 | wall | CPU | pass/fail |
|---|---:|---:|---:|
| natural/default | 68.133秒 | 406.47 CPU秒 | 98/0 |
| controlled-flat/C1 | 42.009秒 | 120.66 CPU秒 | 98/0 |

削減率はwall 38.3%、CPU 70.3%。pass数は5件すべて一致し、VS-03も `pass=15 fail=0` だった。raw dataは `work/audits/startup_cpu_421/`。

実装レビューで、controlled flat化後もfull gateがstartup smokeをnatural通常回帰coverageの代替へ使うとVS-02/03/04/05/15の自然地形実行が消える問題を検出した。`filtered_normal` はstartup smokeを差し引かず全件実行へ修正し、同型退化をstatic selftestへ追加した。あわせて `--startup-vs` へload-sensitive/measurement系suiteを渡すとcontrolled-flat/C1が漏れうるため、standardのstartup対象は中央登録されたstartup smoke集合のsubsetだけへ制限した。

## standard gateと同じ呼び出しの2回連続確認

`env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat UNDERSTORY_REGRESSION_JIT_PROFILE=c1 UNDERSTORY_REGRESSION_WORKERS=2 scripts/run-vs-regression.sh vs15 vs02 vs03 vs04 vs05` を2回連続実行した。

- 1回目：ALL PASS、wall 49秒。VS-15 `pass=21 fail=0`、VS-02 `pass=22 fail=0`、VS-03 `pass=15 fail=0`、VS-04 `pass=12 fail=0`、VS-05 `pass=28 fail=0`
- 2回目：ALL PASS、wall 48秒。pass/fail内訳は1回目と同じ

VS-03の共有スポーン帰還を含め、controlled-flat/C1で2回連続fail=0を確認した。実起動後のserver.propertiesでも `level-type=minecraft\:flat` とbedrock/dirt/grass_blockのgenerator-settingsを確認した。

## 受入れ条件との対応

- startup smoke 5件 workers=2 2回連続ALL PASS：達成
- 同一machine・同一計測方法でtotal CPU 50%以上削減：70.3%削減で達成
- workers=2 batch wallがbaselineを下回る：68.133秒→42.009秒で達成
- controlled flatでVS-03を含めfail=0：達成
- default natural/default JITのfixture/selftest：`check_startup_smoke_profile` とVS-15実起動で確認
- production/built jar/通常/再起動/measurementへの漏れなし：static checkで確認。full gateではstartup smokeをnatural通常回帰coverageの代替にしない修正も入れた

残りはCI時間確認、PRレビュー。

## gate確認

- fast gate PASS
- standard gate PASS（asset再生成一致・Gradle build・公開package artifact・公開build gate・production startup smoke・production jar startup smoke・controlled-flat/C1 startup smoke 5件・VS-37再起動 `write pass=4 fail=0` / `verify pass=50 fail=0`・OSV direct 0件）
- standard gate内のstartup smokeも5件fail=0。local default workers=4でもALL PASSだった
- `standard --skip-fast --startup-vs vs07` はserver/build前にstatus 2で拒否（`未対応のstartup: vs07`）。measurement/load-sensitive suiteへcontrolled-flat/C1が漏れないことを確認した
- PR #423最終build jobは4分30秒で成功。直近のstandard相当PR #420 build job 6分52秒より短いが、変更内容が違うため厳密な対照ではなく方向確認として記録する
