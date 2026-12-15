#!/usr/bin/env bash
# HG-0109b: docs/63 SERVER configが非既定値でもaccessor/consumerへ届く端到端fixture。
# 既定run-regressionのvs48は既定値中立を見る。こちらはconfig書換えでscaled値を検証する。
set -euo pipefail
cd "$(dirname "$0")/.."

root="$PWD/mod/run-regression/vs48-config-scaled"
run_dir="$root/run"
log="$root/run.log"
seed="${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}"

rm -rf "$root"
mkdir -p "$run_dir/config"
printf 'level-seed=%s\n' "$seed" >"$run_dir/server.properties"
cat >"$run_dir/config/understory-server.toml" <<EOF2
[assist]
	telegraph_scale = 1.5
[difficulty]
	boss_hp_scale = 1.5
	boss_damage_scale = 1.5
[molder]
	personal_rate = 2.0
[navigation]
	lost_assist_level = "enhanced"
EOF2
: >"$log"

VERIFY=vs48 JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.vs48scaled=true" \
  scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir" >"$log" 2>&1 &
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
    kill -KILL "$pid" 2>/dev/null || true
  fi
done
kill -KILL "$runner_pid" 2>/dev/null || true
set +e
wait "$runner_pid"
set -e

if [ "$completed" != true ]; then
  echo "vs48-scaled: server startup/verification timed out" >&2
  tail -100 "$log" >&2 || true
  exit 1
fi
line="$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1)"
echo "vs48-scaled: $line"
if ! grep -q 'fail=0' <<<"$line"; then
  grep -E '\[VS-48\].*FAIL' "$log" >&2 || true
  exit 1
fi
echo "vs48-scaled PASS"
