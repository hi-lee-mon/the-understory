#!/usr/bin/env bash
# C2-07: 返信・誤配のmeasurement hookをVS-58 fixtureで検証する。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/process-utils.sh

root="$PWD/mod/run-regression/vs58-letter-reply-measurement"
run_dir="$root/run"
log="$root/run.log"
seed="${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}"
uuid_a="58585858-5858-4858-8858-585858585801"
uuid_b="58585858-5858-4858-8858-585858585802"

rm -rf "$root"
mkdir -p "$run_dir/config"
printf 'level-seed=%s\n' "$seed" >"$run_dir/server.properties"
cat >"$run_dir/config/understory-measurement.json" <<EOF2
{
  "enabled": true,
  "output_dir": "logs/understory/measurement",
  "testers": {
    "$uuid_a": { "tester_id": "T58A", "session_id": "T58A-S1" },
    "$uuid_b": { "tester_id": "T58B", "session_id": "T58B-S1" }
  }
}
EOF2
: >"$log"

VERIFY=vs58 JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.measurement.playtest=true" \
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
  echo "vs58: server startup/verification timed out" >&2
  tail -100 "$log" >&2 || true
  exit 1
fi
result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
echo "vs58: ${result:-verification end の集計行なし}"
if ! grep -q 'fail=0' <<<"$result"; then
  failures+=(vs57)
fi
measurement_dir="$run_dir/logs/understory/measurement"
if [ ! -d "$measurement_dir" ] || ! compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  failures+=(measurement-output-missing)
elif ! python3 scripts/check_measurement_privacy.py "$measurement_dir" >/tmp/vs58-privacy.log 2>&1; then
  cat /tmp/vs58-privacy.log >&2
  failures+=(privacy-lint)
else
  cat /tmp/vs58-privacy.log
fi
if [ -d "$measurement_dir" ] && compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  if ! python3 scripts/check_measurement_contract.py validate "$measurement_dir" >/tmp/vs58-contract.log 2>&1; then
    cat /tmp/vs58-contract.log >&2
    failures+=(contract-validation)
  else
    cat /tmp/vs58-contract.log
  fi
fi
if [ "${#failures[@]}" -gt 0 ]; then
  echo "FAILED: ${failures[*]}" >&2
  exit 1
fi
echo "VS-58 letter reply measurement PASS"
