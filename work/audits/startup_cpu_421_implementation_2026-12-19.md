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
- `scripts/check_startup_smoke_profile.py selftest` PASS（default変更・gate漏れ・bedrock only退化を検出）

## 対照計測

これから同一branch・同一machine・同一scriptで以下を実行する。

1. fresh baseline：`--world-profile natural --jit-profile default --workers 2`
2. 推奨profile：`--world-profile controlled-flat --jit-profile c1 --workers 2`
3. standard gateと同じ `env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat UNDERSTORY_REGRESSION_JIT_PROFILE=c1 scripts/run-vs-regression.sh` を2回連続実行

## 同一script対照の結果（workers=2）

| 条件 | wall | CPU | pass/fail |
|---|---:|---:|---:|
| natural/default | 73.215秒 | 440.52 CPU秒 | 98/0 |
| controlled-flat/C1 | 44.772秒 | 129.74 CPU秒 | 98/0 |

削減率はwall 38.8%、CPU 70.5%。pass数は5件すべて一致し、VS-03も `pass=15 fail=0` だった。raw dataは `work/audits/startup_cpu_421/`。

実装レビューで、controlled flat化後もfull gateがstartup smokeをnatural通常回帰coverageの代替へ使うとVS-02/03/04/05/15の自然地形実行が消える問題を検出した。`filtered_normal` はstartup smokeを差し引かず全件実行へ修正し、同型退化をstatic selftestへ追加した。

## standard gateと同じ呼び出しの2回連続確認

実行中。結果は下へ追記する。
