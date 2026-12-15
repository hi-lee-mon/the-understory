#!/usr/bin/env bash
# HG-0107b: VS-40の環礁訪問状態が再起動で二重化しないことを、同一run dirのwrite/verifyで確認する。
set -euo pipefail
cd "$(dirname "$0")/.."

root="$PWD/mod/run-regression/vs40-measurement-restart"
run_dir="$root/run"
seed="${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}"
uuid_a="9f037e09-c0cb-3564-9bb9-efaa6e53acce"
uuid_b="1447f002-ec41-3987-8f56-c3c664c90fab"

kill_disposable_server() {
  local target_dir="$1" runner_pid="${2:-}"
  local proc cwd pid
  for proc in /proc/[0-9]*/cwd; do
    pid="${proc#/proc/}"; pid="${pid%/cwd}"
    cwd="$(readlink "$proc" 2>/dev/null || true)"
    if [ "$cwd" = "$target_dir" ]; then
      kill -TERM "$pid" 2>/dev/null || true
    fi
  done
  if [ -n "$runner_pid" ]; then
    kill -TERM "$runner_pid" 2>/dev/null || true
  fi
  sleep 1
  for proc in /proc/[0-9]*/cwd; do
    pid="${proc#/proc/}"; pid="${pid%/cwd}"
    cwd="$(readlink "$proc" 2>/dev/null || true)"
    if [ "$cwd" = "$target_dir" ]; then
      kill -KILL "$pid" 2>/dev/null || true
    fi
  done
  if [ -n "$runner_pid" ]; then
    kill -KILL "$runner_pid" 2>/dev/null || true
  fi
}

run_phase() {
  local phase="$1"
  local log="$root/$phase.log"
  : >"$log"
  VERIFY=vs40 JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.measurement.playtest=true -Dunderstory.vs40phase=$phase" \
    scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir" -PunderstoryPlaytest=true >"$log" 2>&1 &
  local runner_pid=$!
  local deadline=$((SECONDS + 240))
  local completed=false
  while kill -0 "$runner_pid" 2>/dev/null; do
    if grep -qE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log"; then
      completed=true
      break
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
      break
    fi
    sleep 1
  done
  sleep 3
  kill_disposable_server "$run_dir" "$runner_pid"
  set +e
  wait "$runner_pid"
  set -e
  if [ "$completed" != true ]; then
    echo "vs40-$phase: server startup/verification timed out" >&2
    tail -100 "$log" >&2 || true
    return 1
  fi
  local result
  result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
  echo "vs40-$phase: ${result:-verification end の集計行なし}"
  grep -q 'fail=0' <<<"$result"
}

rm -rf "$root"
mkdir -p "$run_dir/config"
printf 'level-seed=%s\n' "$seed" >"$run_dir/server.properties"
cat >"$run_dir/config/understory-measurement.json" <<EOF2
{
  "enabled": true,
  "output_dir": "logs/understory/measurement",
  "testers": {
    "$uuid_a": { "tester_id": "T40A", "session_id": "T40A-S1" },
    "$uuid_b": { "tester_id": "T40B", "session_id": "T40B-S1" }
  }
}
EOF2

failures=()
run_phase write || failures+=(write)
run_phase verify || failures+=(verify)
measurement_dir="$run_dir/logs/understory/measurement"
if [ ! -d "$measurement_dir" ] || ! compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  failures+=(measurement-output-missing)
elif ! python3 scripts/check_measurement_privacy.py "$measurement_dir" --player-name MeasureA --player-name MeasureB >/tmp/vs40-restart-privacy.log 2>&1; then
  cat /tmp/vs40-restart-privacy.log >&2
  failures+=(privacy-lint)
else
  cat /tmp/vs40-restart-privacy.log
fi
if [ -d "$measurement_dir" ] && compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  if ! python3 scripts/check_measurement_contract.py validate "$measurement_dir" >/tmp/vs40-restart-contract.log 2>&1; then
    cat /tmp/vs40-restart-contract.log >&2
    failures+=(contract-validation)
  else
    cat /tmp/vs40-restart-contract.log
  fi
fi
if [ "${#failures[@]}" -gt 0 ]; then
  echo "FAILED: ${failures[*]}" >&2
  exit 1
fi
echo "VS-40 restart regression PASS"
