#!/usr/bin/env bash
# VS-02〜VS-36とVS-38の起動時検証を、検証ごとに隔離した使い捨てワールドで順に実行する。
# 使い方: scripts/run-vs-regression.sh [vs02 ...]
# 集計行が出た時点で検証は完了している。R-48の停止遅延で残る使い捨てサーバーは、
# runディレクトリをcwdに持つdevlaunchプロセスだけを特定して止める。
# 高速回帰では従来どおり集計後に切断するため central halt は無効化し、
# 正常停止・保存・再起動は scripts/run-vs-restart-regression.sh で検証する。
# 地形検証は結果を再現可能にするため、既定では既存開発ワールドと同じ固定シードを使う。
# 単一シードの偶然合格を疑うときは別シードでも地形系を実行する:
# UNDERSTORY_REGRESSION_SEED=<seed> scripts/run-vs-regression.sh vs08 vs09 vs13
set -euo pipefail
cd "$(dirname "$0")/.."

if [ "$#" -gt 0 ]; then
  verifications=("$@")
else
  verifications=(vs02 vs03 vs04 vs05 vs06 vs07 vs08 vs09 vs10 vs11 vs12 vs13 vs14 vs15 vs16 vs17 vs18 vs19 vs20 vs21 vs22 vs23 vs24 vs25 vs26 vs27 vs28 vs29 vs30 vs31 vs32 vs33 vs34 vs35 vs36 vs38)
fi

root="$PWD/mod/run-regression"
mkdir -p "$root"

kill_disposable_server() {
  local run_dir="$1"
  local runner_pid="${2:-}"
  local signal="${3:-TERM}"
  local proc cwd pid
  for proc in /proc/[0-9]*/cwd; do
    pid="${proc#/proc/}"
    pid="${pid%/cwd}"
    cwd="$(readlink "$proc" 2>/dev/null || true)"
    if [ "$cwd" = "$run_dir" ]; then
      kill -"$signal" "$pid" 2>/dev/null || true
    fi
  done
  if [ -n "$runner_pid" ]; then
    kill -"$signal" "$runner_pid" 2>/dev/null || true
  fi
}

failed=()
for verify in "${verifications[@]}"; do
  if [[ ! "$verify" =~ ^[a-z0-9_-]+$ ]]; then
    echo "不正な検証名: $verify" >&2
    exit 2
  fi
  run_dir="$root/$verify"
  log="$root/$verify.log"
  rm -rf "$run_dir"
  mkdir -p "$run_dir"
  printf 'level-seed=%s\n' "${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}" >"$run_dir/server.properties"
  : >"$log"
  echo "== $verify =="

  VERIFY="$verify" JAVA_TOOL_OPTIONS="-Dunderstory.verificationHalt=false ${JAVA_TOOL_OPTIONS:-}" scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir" >"$log" 2>&1 &
  runner_pid=$!
  deadline=$((SECONDS + 180))
  stopped_after_result=false
  while kill -0 "$runner_pid" 2>/dev/null; do
    if grep -qE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log"; then
      sleep 2
      kill_disposable_server "$run_dir" "$runner_pid" TERM
      sleep 1
      kill_disposable_server "$run_dir" "$runner_pid" KILL
      stopped_after_result=true
      break
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
      kill_disposable_server "$run_dir" "$runner_pid" TERM
      sleep 1
      kill_disposable_server "$run_dir" "$runner_pid" KILL
      break
    fi
    sleep 1
  done
  set +e
  wait "$runner_pid"
  run_status=$?
  set -e
  kill_disposable_server "$run_dir" "" KILL

  result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
  if [ -z "$result" ]; then
    result='verification end の集計行なし'
  fi
  suffix=''
  if [ "$stopped_after_result" = true ]; then
    suffix='（集計後の停止遅延を切断）'
  fi
  echo "$verify: $result$suffix"
  if ! grep -q 'fail=0' <<<"$result"; then
    if [ "$run_status" -ne 0 ]; then
      echo "$verify: runServer status=$run_status（$log）"
    fi
    failed+=("$verify")
  fi
done

if [ "${#failed[@]}" -gt 0 ]; then
  echo "FAILED: ${failed[*]}" >&2
  exit 1
fi
echo "ALL PASS: ${#verifications[@]} verifications"
