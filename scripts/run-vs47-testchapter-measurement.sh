#!/usr/bin/env bash
# HG-0108g: 第2章testデータ端到端証明のVS-47 fixtureを使い捨てrun dirで検証する。
set -euo pipefail
cd "$(dirname "$0")/.."

root="$PWD/mod/run-regression/vs47-testchapter-measurement"
run_dir="$root/run"
log="$root/run.log"
seed="${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}"
uuid_a="7a47c001-0000-3000-8000-000000000047"
uuid_b="7a47c002-0000-3000-8000-000000000047"

rm -rf "$root"
mkdir -p "$run_dir/config"
printf 'level-seed=%s\n' "$seed" >"$run_dir/server.properties"
cat >"$run_dir/config/understory-measurement.json" <<EOF2
{
  "enabled": true,
  "output_dir": "logs/understory/measurement",
  "testers": {
    "$uuid_a": { "tester_id": "T47A", "session_id": "T47A-S1" },
    "$uuid_b": { "tester_id": "T47B", "session_id": "T47B-S1" }
  }
}
EOF2
: >"$log"

VERIFY=vs47 JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.measurement.playtest=true" \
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
for proc in /proc/[0-9]*/cwd; do
  pid="${proc#/proc/}"; pid="${pid%/cwd}"
  cwd="$(readlink "$proc" 2>/dev/null || true)"
  if [ "$cwd" = "$run_dir" ]; then
    kill -TERM "$pid" 2>/dev/null || true
  fi
done
kill -TERM "$runner_pid" 2>/dev/null || true
sleep 1
for proc in /proc/[0-9]*/cwd; do
  pid="${proc#/proc/}"; pid="${pid%/cwd}"
  cwd="$(readlink "$proc" 2>/dev/null || true)"
  if [ "$cwd" = "$run_dir" ]; then
    kill -KILL "$pid" 2>/dev/null || true
  fi
done
kill -KILL "$runner_pid" 2>/dev/null || true
set +e
wait "$runner_pid"
set -e

failures=()
if [ "$completed" != true ]; then
  echo "vs47: server startup/verification timed out" >&2
  tail -100 "$log" >&2 || true
  exit 1
fi
result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
echo "vs47: ${result:-verification end の集計行なし}"
if ! grep -q 'fail=0' <<<"$result"; then
  failures+=(vs47)
fi
measurement_dir="$run_dir/logs/understory/measurement"
if [ ! -d "$measurement_dir" ] || ! compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  failures+=(measurement-output-missing)
elif ! python3 scripts/check_measurement_privacy.py "$measurement_dir" >/tmp/vs47-privacy.log 2>&1; then
  cat /tmp/vs47-privacy.log >&2
  failures+=(privacy-lint)
else
  cat /tmp/vs47-privacy.log
fi
if [ -d "$measurement_dir" ] && compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  if ! python3 scripts/check_measurement_contract.py validate "$measurement_dir" >/tmp/vs47-contract.log 2>&1; then
    cat /tmp/vs47-contract.log >&2
    failures+=(contract-validation)
  else
    cat /tmp/vs47-contract.log
  fi
fi
if [ "${#failures[@]}" -gt 0 ]; then
  echo "FAILED: ${failures[*]}" >&2
  exit 1
fi
echo "VS-47 test chapter end-to-end PASS"
