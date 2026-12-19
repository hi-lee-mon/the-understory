#!/usr/bin/env bash
# C2-09: Chapter2最終polishの音・measurement・港performance sceneをVS-60 fixtureで検証する。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/process-utils.sh

root="$PWD/mod/run-regression/vs60-final-polish-measurement"
run_dir="$root/run"
log="$root/run.log"
seed="${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}"
uuid_a="60606060-6060-4060-8060-606060606001"
uuid_b="60606060-6060-4060-8060-606060606002"
uuid_c="60606060-6060-4060-8060-606060606003"
uuid_d="60606060-6060-4060-8060-606060606004"

rm -rf "$root"
mkdir -p "$run_dir/config"
printf 'level-seed=%s\n' "$seed" >"$run_dir/server.properties"
cat >"$run_dir/config/understory-measurement.json" <<EOF2
{
  "enabled": true,
  "output_dir": "logs/understory/measurement",
  "testers": {
    "$uuid_a": { "tester_id": "T60A", "session_id": "T60A-S1" },
    "$uuid_b": { "tester_id": "T60B", "session_id": "T60B-S1" },
    "$uuid_c": { "tester_id": "T60C", "session_id": "T60C-S1" },
    "$uuid_d": { "tester_id": "T60D", "session_id": "T60D-S1" }
  }
}
EOF2
: >"$log"

VERIFY=vs60 JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.measurement.playtest=true" \
  scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir" -PunderstoryPlaytest=true >"$log" 2>&1 &
runner_pid=$!
deadline=$((SECONDS + 240))
completed=false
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
understory_kill_by_cwd "$run_dir" TERM
kill -TERM "$runner_pid" 2>/dev/null || true
sleep 1
understory_kill_by_cwd "$run_dir" KILL
kill -KILL "$runner_pid" 2>/dev/null || true
set +e
wait "$runner_pid"
set -e

failures=()
if [ "$completed" != true ]; then
  echo "vs60: server startup/verification timed out" >&2
  tail -100 "$log" >&2 || true
  exit 1
fi
result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
echo "vs60: ${result:-verification end の集計行なし}"
if ! grep -q 'fail=0' <<<"$result"; then
  failures+=(vs60)
fi
measurement_dir="$run_dir/logs/understory/measurement"
if [ ! -d "$measurement_dir" ] || ! compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  failures+=(measurement-output-missing)
elif ! python3 scripts/check_measurement_privacy.py "$measurement_dir" >/tmp/vs60-privacy.log 2>&1; then
  cat /tmp/vs60-privacy.log >&2
  failures+=(privacy-lint)
else
  cat /tmp/vs60-privacy.log
fi
if [ -d "$measurement_dir" ] && compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  if ! python3 scripts/check_measurement_contract.py validate "$measurement_dir" >/tmp/vs60-contract.log 2>&1; then
    cat /tmp/vs60-contract.log >&2
    failures+=(contract-validation)
  else
    cat /tmp/vs60-contract.log
  fi
  if ! python3 scripts/check_vs60_measurement_rows.py "$measurement_dir" >/tmp/vs60-rows.log 2>&1; then
    cat /tmp/vs60-rows.log >&2
    failures+=(chapter02-measurement-rows)
  else
    cat /tmp/vs60-rows.log
  fi
fi
if [ "${#failures[@]}" -gt 0 ]; then
  echo "FAILED: ${failures[*]}" >&2
  exit 1
fi
echo "VS-60 Chapter2 final polish measurement PASS"
