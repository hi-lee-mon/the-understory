#!/usr/bin/env bash
# HG-0107a: 計測gate matrixとVS-39 fixtureを、使い捨てrun dirで検証する。
set -euo pipefail
cd "$(dirname "$0")/.."

root="$PWD/mod/run-regression/vs39-measurement"
mkdir -p "$root"
seed="${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}"
uuid_a="9f037e09-c0cb-3564-9bb9-efaa6e53acce"
uuid_b="1447f002-ec41-3987-8f56-c3c664c90fab"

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

write_config() {
  local run_dir="$1"
  mkdir -p "$run_dir/config"
  cat >"$run_dir/config/understory-measurement.json" <<EOF
{
  "enabled": true,
  "output_dir": "logs/understory/measurement",
  "testers": {
    "$uuid_a": { "tester_id": "T39A", "session_id": "T39A-S1" },
    "$uuid_b": { "tester_id": "T39B", "session_id": "T39B-S1" }
  }
}
EOF
}

run_case() {
  local name="$1" config_enabled="$2" property_enabled="$3" playtest_build="$4" verify_enabled="$5"
  local run_dir="$root/$name"
  local log="$root/$name.log"
  rm -rf "$run_dir"
  mkdir -p "$run_dir"
  printf 'level-seed=%s\n' "$seed" >"$run_dir/server.properties"
  if [ "$config_enabled" = true ]; then
    write_config "$run_dir"
    if [ "$name" = server_reserved ]; then
      python3 - "$run_dir/config/understory-measurement.json" <<'PYEOF'
import json
import sys
path = sys.argv[1]
data = json.load(open(path))
data["testers"]["6aeec188-d377-326b-8072-ae0176e8bb24"] = {"tester_id": "SERVER", "session_id": "SERVER"}
json.dump(data, open(path, "w"), indent=2)
PYEOF
    fi
    if [ "$name" = broken_config ]; then
      printf '{"enabled": null, "testers": [' >"$run_dir/config/understory-measurement.json"
    fi
    if [ "$name" = underscore_id ]; then
      python3 - "$run_dir/config/understory-measurement.json" <<'PYEOF'
import json
import sys
path = sys.argv[1]
data = json.load(open(path))
data["testers"]["9f037e09-c0cb-3564-9bb9-efaa6e53acce"] = {"tester_id": "T39_A", "session_id": "T39A-S1"}
json.dump(data, open(path, "w"), indent=2)
PYEOF
    fi
  fi
  : >"$log"
  echo "== measurement matrix: $name =="

  local gradle_args=(runServer -PunderstoryRunDir="$run_dir")
  if [ "$playtest_build" = true ]; then
    gradle_args+=( -PunderstoryPlaytest=true )
  fi
  local java_options="${JAVA_TOOL_OPTIONS:-} -Dunderstory.measurement.playtest=${property_enabled}"
  if [ "$verify_enabled" = true ]; then
    VERIFY=vs39 JAVA_TOOL_OPTIONS="$java_options" scripts/gradle-run.sh "${gradle_args[@]}" >"$log" 2>&1 &
  else
    JAVA_TOOL_OPTIONS="$java_options" scripts/gradle-run.sh "${gradle_args[@]}" >"$log" 2>&1 &
  fi
  runner_pid=$!
  deadline=$((SECONDS + 210))
  completed=false
  while kill -0 "$runner_pid" 2>/dev/null; do
    if [ "$verify_enabled" = true ] && grep -qE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log"; then
      completed=true
      break
    fi
    if [ "$verify_enabled" = false ] && grep -q 'measurement inactive' "$log"; then
      completed=true
      break
    fi
    if grep -q 'measurement active output=' "$log" && [ "$verify_enabled" = false ]; then
      completed=true
      break
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
      break
    fi
    sleep 1
  done
  if [ "$verify_enabled" = false ]; then
    kill_disposable_server "$run_dir" "$runner_pid" TERM
    sleep 1
    kill_disposable_server "$run_dir" "$runner_pid" KILL
  else
    # vs39はcentral haltで自然停止する。停止遅延だけは使い捨てプロセスを切断する。
    sleep 3
    kill_disposable_server "$run_dir" "$runner_pid" TERM
    sleep 1
    kill_disposable_server "$run_dir" "$runner_pid" KILL
  fi
  set +e
  wait "$runner_pid"
  set -e
  kill_disposable_server "$run_dir" "" KILL
  if [ "$completed" != true ]; then
    echo "$name: server startup/verification timed out" >&2
    tail -80 "$log" >&2 || true
    return 1
  fi
}

check_inactive_case() {
  local name="$1"
  local log="$root/$name.log"
  local result
  result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
  if [ -z "$result" ] || ! grep -q 'fail=0' <<<"$result"; then
    failures+=("$name-verification-failed")
  fi
  if grep -q 'measurement active output=' "$log"; then
    failures+=("$name-unexpected-active")
  fi
  if [ -d "$root/$name/logs/understory/measurement" ]; then
    failures+=("$name-output")
  fi
}

failures=()
run_case normal false false false true || failures+=(normal)
check_inactive_case normal

run_case config_only true false true true || failures+=(config_only)
check_inactive_case config_only

run_case property_only false true true true || failures+=(property_only)
check_inactive_case property_only

run_case no_playtest_marker true true false true || failures+=(no_playtest_marker)
check_inactive_case no_playtest_marker
if ! grep -q '^playtest=false$' mod/build/resources/main/META-INF/understory-measurement-build.properties; then
  failures+=(playtest-marker-stale-true)
fi

run_case server_reserved true true true true || failures+=(server_reserved)
check_inactive_case server_reserved
if ! grep -q 'measurement disabled: measurement config contains unsafe or reserved tester/session id' "$root/server_reserved.log"; then
  failures+=(server-reserved-warning-missing)
fi

run_case broken_config true true true true || failures+=(broken_config)
check_inactive_case broken_config
if ! grep -q 'measurement disabled: measurement config could not be parsed:' "$root/broken_config.log"; then
  failures+=(broken-config-warning-missing)
fi

run_case underscore_id true true true true || failures+=(underscore_id)
check_inactive_case underscore_id
if ! grep -q 'measurement disabled: measurement config contains unsafe or reserved tester/session id' "$root/underscore_id.log"; then
  failures+=(underscore-id-warning-missing)
fi

run_case all_gates true true true true || failures+=(all_gates)

log="$root/all_gates.log"
result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
echo "vs39: ${result:-verification end の集計行なし}"
if ! grep -q 'fail=0' <<<"$result"; then
  failures+=(vs39)
fi
measurement_dir="$root/all_gates/logs/understory/measurement"
if [ ! -d "$measurement_dir" ] || ! compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  failures+=(measurement-output-missing)
else
  posthoc_copy="$measurement_dir/posthoc-copy.jsonl"
  source_file=$(find "$measurement_dir" -name 'T39A_*.jsonl' | head -1)
  if [ -n "$source_file" ]; then
    cp "$source_file" "$posthoc_copy"
    if ! python3 scripts/measurement_posthoc.py "$posthoc_copy" survey.point --point-id F1 --phase end --mark posthoc --tick 999 --wall-ms 999999 >/tmp/vs39-posthoc.log 2>&1; then
      cat /tmp/vs39-posthoc.log >&2
      failures+=(posthoc-append)
    elif ! grep -q '"event":"survey.point"' "$posthoc_copy"; then
      failures+=(posthoc-row-missing)
    fi
    rm -f "$posthoc_copy"
  else
    failures+=(posthoc-source-missing)
  fi
  if ! python3 scripts/check_measurement_privacy.py "$measurement_dir" --player-name MeasureA --player-name MeasureB --player-name MeasureC --player-name MeasureD --player-name MeasureE --player-name MeasureF >/tmp/vs39-privacy.log 2>&1; then
    cat /tmp/vs39-privacy.log >&2
    failures+=(privacy-lint)
  else
    cat /tmp/vs39-privacy.log
  fi
fi

if [ -d "$measurement_dir" ] && compgen -G "$measurement_dir/*.jsonl" >/dev/null; then
  if ! python3 scripts/check_measurement_contract.py validate "$measurement_dir" >/tmp/vs39-contract.log 2>&1; then
    cat /tmp/vs39-contract.log >&2
    failures+=(contract-validation)
  else
    cat /tmp/vs39-contract.log
  fi
fi
if [ "${#failures[@]}" -gt 0 ]; then
  echo "FAILED: ${failures[*]}" >&2
  exit 1
fi
echo "VS-39 measurement foundation matrix PASS"
