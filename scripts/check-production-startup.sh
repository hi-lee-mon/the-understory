#!/usr/bin/env bash
# VERIFYを付けない通常起動で、placements_testを読まず本番配置だけを読むことを確認する。
# コンテンツreloadログはserver起動の早い段階で出るため、该行を確認したら使い捨てサーバーを止める。
set -euo pipefail
cd "$(dirname "$0")/.."

run_dir="$PWD/mod/run-regression/production-startup"
log="$PWD/mod/run-regression/production-startup.log"
rm -rf "$run_dir"
mkdir -p "$run_dir"
printf 'level-seed=%s\n' "${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}" >"$run_dir/server.properties"
: >"$log"

kill_disposable_server() {
  local signal="${1:-TERM}"
  local proc cwd pid
  for proc in /proc/[0-9]*/cwd; do
    pid="${proc#/proc/}"
    pid="${pid%/cwd}"
    cwd="$(readlink "$proc" 2>/dev/null || true)"
    if [ "$cwd" = "$run_dir" ]; then
      kill -"$signal" "$pid" 2>/dev/null || true
    fi
  done
  if [ -n "${runner_pid:-}" ]; then
    kill -"$signal" "$runner_pid" 2>/dev/null || true
  fi
}

(
  unset VERIFY
  JAVA_TOOL_OPTIONS="" scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir"
) >"$log" 2>&1 &
runner_pid=$!

found=false
deadline=$((SECONDS + 90))
while kill -0 "$runner_pid" 2>/dev/null; do
  if grep -q 'testPlacements=0 testPlacementSuite=none' "$log" \
    && grep -q 'testChapterOverrides=0' "$log" \
    && grep -Eq 'loaded: .*placements=[1-9][0-9]* ' "$log"; then
    found=true
    break
  fi
  if grep -qE 'testPlacements=[1-9][0-9]* testPlacementSuite=' "$log"; then
    break
  fi
  if [ "$SECONDS" -ge "$deadline" ]; then
    break
  fi
  sleep 1
done

kill_disposable_server TERM
sleep 1
kill_disposable_server KILL
wait "$runner_pid" 2>/dev/null || true

if [ "$found" = true ]; then
  echo "production startup check passed: placements_test/chapters_test is inactive without VERIFY"
  exit 0
fi

echo "production startup check failed: expected testPlacements=0 testChapterOverrides=0 testPlacementSuite=none" >&2
tail -80 "$log" >&2 || true
exit 1
