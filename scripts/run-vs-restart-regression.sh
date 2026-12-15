#!/usr/bin/env bash
# 保存・正常停止・再起動を通す代表回帰。速い通常回帰とは分けて実行する。
# 使い方: scripts/run-vs-restart-regression.sh [vs28 vs35 vs37]
# vs37 は1回目 write / 2回目 verify。vs28/vs35 は同じVERIFYを同一run dirで再実行する。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/verification-sets.sh

if [ "$#" -gt 0 ]; then
  verifications=("$@")
else
  verifications=("${UNDERSTORY_RESTART_REGRESSION_VS[@]}")
fi
understory_validate_vs_list verification "${verifications[@]}" || exit 2
understory_validate_vs_subset verification UNDERSTORY_RESTART_REGRESSION_VS "${verifications[@]}" || exit 2

root="$PWD/mod/run-restart-regression"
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

run_once() {
  local verify="$1"
  local phase="$2"
  local run_dir="$3"
  local log="$4"
  : >"$log"
  (
    export VERIFY="$verify"
    local extra_props="-Dunderstory.restartRegressionPhase=$phase"
    if [ "$verify" = "vs37" ]; then
      extra_props="$extra_props -Dunderstory.vs37phase=$phase"
    fi
    # 既存JAVA_TOOL_OPTIONSに古い検証phaseが残っていても、ランナー指定を後ろへ置いて確実に勝たせる。
    export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.verificationHalt=true -Dunderstory.${verify}verify=true $extra_props"
    scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir"
  ) >"$log" 2>&1 &
  local runner_pid=$!
  local deadline=$((SECONDS + 300))
  local timed_out=false
  while kill -0 "$runner_pid" 2>/dev/null; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      timed_out=true
      kill_disposable_server "$run_dir" "$runner_pid" TERM
      sleep 1
      kill_disposable_server "$run_dir" "$runner_pid" KILL
      break
    fi
    sleep 1
  done
  set +e
  wait "$runner_pid"
  local run_status=$?
  set -e
  kill_disposable_server "$run_dir" "" KILL

  local expected_name="$verify"
  local legacy_tag="$(printf '%s' "$verify" | tr '[:lower:]' '[:upper:]')"
  if [[ "$verify" == vs* ]]; then
    legacy_tag="VS-${verify#vs}"
  fi
  local result_pattern="(${verify}|\[${legacy_tag}\]) verification end:? pass=[0-9]+ fail=[0-9]+"
  if [ "$verify" = "vs37" ]; then
    expected_name="vs37_$phase"
    result_pattern="${expected_name} verification end:? pass=[0-9]+ fail=[0-9]+"
  fi
  local result
  result=$(grep -oiE "$result_pattern" "$log" | tail -1 || true)
  if [ -z "$result" ]; then
    result="$expected_name verification end の集計行なし"
  fi
  local save_line='全dimension保存ログなし'
  if grep -q 'ThreadedAnvilChunkStorage: All dimensions are saved' "$log"; then
    save_line='全dimension保存ログあり'
  fi
  echo "$verify/$phase: $result / exit=$run_status / $save_line"

  if [ "$timed_out" = true ]; then
    echo "$verify/$phase: 300秒以内に自然終了しなかった（$log）" >&2
    return 1
  fi
  if [ "$run_status" -ne 0 ]; then
    echo "$verify/$phase: runServer status=$run_status（$log）" >&2
    return 1
  fi
  if ! grep -q 'fail=0' <<<"$result"; then
    echo "$verify/$phase: 検証failまたは集計行なし（$log）" >&2
    return 1
  fi
  if [ "$save_line" != '全dimension保存ログあり' ]; then
    echo "$verify/$phase: 正常停止の保存完了ログなし（$log）" >&2
    return 1
  fi
  return 0
}

failed=()
for verify in "${verifications[@]}"; do
  run_dir="$root/$verify"
  rm -rf "$run_dir"
  mkdir -p "$run_dir"
  printf 'level-seed=%s\n' "${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}" >"$run_dir/server.properties"
  first_phase=first
  restart_phase=restart
  if [ "$verify" = "vs37" ]; then
    first_phase=write
    restart_phase=verify
  fi
  echo "== $verify $first_phase =="
  if run_once "$verify" "$first_phase" "$run_dir" "$root/$verify.first.log"; then
    if [ "$verify" = "vs37" ]; then
      python3 scripts/write_legacy_save_fixture.py "$run_dir/world/data" || {
        echo "vs37: legacy fixture生成に失敗" >&2
        failed+=("$verify/fixture")
        continue
      }
    fi
    echo "== $verify $restart_phase =="
    if ! run_once "$verify" "$restart_phase" "$run_dir" "$root/$verify.restart.log"; then
      failed+=("$verify/$restart_phase")
    fi
  else
    failed+=("$verify/$first_phase")
  fi
done

if [ "${#failed[@]}" -gt 0 ]; then
  echo "FAILED: ${failed[*]}" >&2
  exit 1
fi
echo "ALL PASS: ${#verifications[@]} restart verifications"
