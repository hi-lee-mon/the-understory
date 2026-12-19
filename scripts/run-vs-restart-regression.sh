#!/usr/bin/env bash
# 保存・正常停止・再起動を通す代表回帰。速い通常回帰とは分けて実行する。
# 使い方: scripts/run-vs-restart-regression.sh [vs28 vs35 vs37]
# vs37 は1回目 write / 2回目 verify。vs28/vs35 は同じVERIFYを同一run dirで再実行する。
# 並列実行（Issue #339）——ワーカー数は UNDERSTORY_REGRESSION_WORKERS（既定4）。
# 1suiteのfirst/restartは同一run dirで順次実行する必要があるため、並列の単位はsuite全体。
# 既定ではwriteServerDirectLaunchの解決済みclasspathでjava直接起動し、suiteごとのGradle configurationを省く。
# 診断で従来経路を再現するときは UNDERSTORY_REGRESSION_LAUNCHER=gradle を指定する。CIはworkers=2を明示指定する。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/verification-sets.sh
. scripts/process-utils.sh
. scripts/parallel-scheduler.sh

if [ "$#" -gt 0 ]; then
  verifications=("$@")
else
  verifications=("${UNDERSTORY_RESTART_REGRESSION_VS[@]}")
fi
understory_validate_vs_list verification "${verifications[@]}" || exit 2
understory_validate_vs_subset verification UNDERSTORY_RESTART_REGRESSION_VS "${verifications[@]}" || exit 2

# MSPT/tick計測を使うsuiteは直列フェーズへ（run-vs-regression.shと同じ理由——並列負荷で偽failする）。
is_load_sensitive() {
  local target="$1" item
  for item in "${UNDERSTORY_LOAD_SENSITIVE_VS[@]}"; do
    if [ "$item" = "$target" ]; then
      return 0
    fi
  done
  return 1
}

parallel_vs=()
serial_vs=()
for verify in "${verifications[@]}"; do
  if is_load_sensitive "$verify"; then
    serial_vs+=("$verify")
  else
    parallel_vs+=("$verify")
  fi
done

workers="${UNDERSTORY_REGRESSION_WORKERS:-4}"
if ! [[ "$workers" =~ ^[0-9]+$ ]] || [ "$workers" -lt 1 ]; then
  echo "UNDERSTORY_REGRESSION_WORKERS は1以上の整数で指定する（got: $workers）" >&2
  exit 2
fi

restart_timeout_seconds="${UNDERSTORY_RESTART_TIMEOUT_SECONDS:-300}"
if ! [[ "$restart_timeout_seconds" =~ ^[0-9]+$ ]] || [ "$restart_timeout_seconds" -lt 10 ]; then
  echo "UNDERSTORY_RESTART_TIMEOUT_SECONDS は10以上の整数で指定する（got: $restart_timeout_seconds）" >&2
  exit 2
fi

root="$PWD/mod/run-restart-regression"
mkdir -p "$root"

launcher="${UNDERSTORY_REGRESSION_LAUNCHER:-direct}"
if [ "$launcher" != "direct" ] && [ "$launcher" != "gradle" ]; then
  echo "UNDERSTORY_REGRESSION_LAUNCHER は direct または gradle で指定する（got: $launcher）" >&2
  exit 2
fi

parallel_gradle_args=()
if [ "$launcher" = "direct" ]; then
  echo "== server直接起動の前提を直列で最新化 =="
  scripts/gradle-run.sh writeServerDirectLaunch
elif [ "$workers" -gt 1 ] && [ "${#parallel_vs[@]}" -gt 1 ]; then
  echo "== 並列実行前にGradleのserver実行前提を直列で最新化 =="
  scripts/gradle-run.sh classes writeServerLegacyClasspath prepareServerRun -PunderstoryRunDir="$root/.gradle-preflight"
  parallel_gradle_args=(-x processResources)
fi

kill_disposable_server() {
  local run_dir="$1"
  local runner_pid="${2:-}"
  local signal="${3:-TERM}"
  understory_kill_by_cwd "$run_dir" "$signal" "$runner_pid"
}

capture_shutdown_hang_diagnostics() {
  local verify="$1"
  local phase="$2"
  local run_dir="$3"
  local log="$4"
  local runner_pid="$5"
  local diagnostic_log="${log%.log}.hang-diagnostic.txt"
  local pids
  pids="$(understory_pids_with_cwd "$run_dir" | tr '\n' ' ')"
  {
    echo "verify=$verify phase=$phase"
    echo "captured_at=$(date -Is)"
    echo "run_dir=$run_dir"
    echo "runner_pid=$runner_pid"
    echo "cwd_pids=$pids"
    echo
    echo "== process table =="
    if [ -n "$pids" ]; then
      ps -o pid,ppid,stat,etime,pcpu,pmem,comm,args -p ${pids% } 2>&1 || true
    else
      echo "cwd一致processなし"
    fi
    echo
    echo "== thread dumps =="
    local dump_done=false
    for pid in $pids; do
      echo "--- pid $pid: jcmd Thread.print ---"
      if timeout 15s jcmd "$pid" Thread.print 2>&1; then
        dump_done=true
      else
        echo "jcmd failed; trying jstack"
        timeout 15s jstack -l -e "$pid" 2>&1 && dump_done=true || true
      fi
      echo
    done
    if [ "$dump_done" = false ] && [ -n "$runner_pid" ] && kill -0 "$runner_pid" 2>/dev/null; then
      echo "--- fallback runner pid $runner_pid: jcmd Thread.print ---"
      timeout 15s jcmd "$runner_pid" Thread.print 2>&1 || timeout 15s jstack -l -e "$runner_pid" 2>&1 || true
    fi
    echo
    echo "== server log tail =="
    tail -160 "$log" 2>&1 || true
  } >"$diagnostic_log" 2>&1
  echo "$verify/$phase: hang診断を保存: $diagnostic_log" >&2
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
    if [ "$launcher" = "direct" ]; then
      scripts/run-server-direct.sh "$run_dir"
    else
      scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir" "${parallel_gradle_args[@]}"
    fi
  ) >"$log" 2>&1 &
  local runner_pid=$!
  local deadline=$((SECONDS + restart_timeout_seconds))
  local timed_out=false
  while kill -0 "$runner_pid" 2>/dev/null; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      timed_out=true
      capture_shutdown_hang_diagnostics "$verify" "$phase" "$run_dir" "$log" "$runner_pid"
      kill_disposable_server "$run_dir" "$runner_pid" TERM
      sleep 1
      kill_disposable_server "$run_dir" "$runner_pid" KILL
      break
    fi
    sleep 1
  done
  # 呼び出し側の-e/+eどちらでも安全な形にする——||で捕まえればset -e下でも関数ごと死なない。
  local run_status=0
  wait "$runner_pid" 2>/dev/null || run_status=$?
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
  echo "$verify/$phase: $result / exit=$run_status / $save_line" | tee -a "$root/$verify.result"

  if [ "$timed_out" = true ]; then
    echo "$verify/$phase: ${restart_timeout_seconds}秒以内に自然終了しなかった（$log）" >&2
    return 1
  fi
  if [ "$run_status" -ne 0 ]; then
    echo "$verify/$phase: server status=$run_status（$log）" >&2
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

# 1suiteのライフサイクル全体——first/restart両phaseを同一run dirで順次実行する。
# 失敗したphaseは $root/$verify.failed へ書く（worker間の受け渡しはファイル）。
run_one_restart_suite() {
  # workerは監視対象より長生きしなければならない——killやstatusの非ゼロで
  # 関数ごと死なず、最後の判定まで進み抜く（run-vs-regression.shと同じ理由）。
  set +e
  local verify="$1"
  local slot="$2"
  local run_dir="$root/$verify"
  local port=$((26600 + slot))
  rm -rf "$run_dir"
  mkdir -p "$run_dir"
  rm -f "$root/$verify.result" "$root/$verify.failed"
  printf 'level-seed=%s\nserver-port=%s\n' "${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}" "$port" >"$run_dir/server.properties"
  local first_phase=first
  local restart_phase=restart
  if [ "$verify" = "vs37" ]; then
    first_phase=write
    restart_phase=verify
  fi
  echo "== $verify $first_phase ==（slot$slot port$port）"
  if run_once "$verify" "$first_phase" "$run_dir" "$root/$verify.first.log"; then
    if [ "$verify" = "vs37" ]; then
      if ! python3 scripts/write_legacy_save_fixture.py "$run_dir/world/data"; then
        echo "vs37: legacy fixture生成に失敗" >&2
        echo "$verify/fixture" >"$root/$verify.failed"
        return
      fi
    fi
    echo "== $verify $restart_phase =="
    if ! run_once "$verify" "$restart_phase" "$run_dir" "$root/$verify.restart.log"; then
      echo "$verify/$restart_phase" >"$root/$verify.failed"
    elif [ "$verify" = "vs56" ]; then
      # C2-05: 第2phaseでP2永続化を読み、終了前にDELIVERABLE carrier状態を書く。
      # 2phaseだけでは正典上到達不能な混合fixtureへ歪めずにF11 restartを検証できない。
      echo "== $verify restart_f11 =="
      if ! run_once "$verify" restart_f11 "$run_dir" "$root/$verify.restart_f11.log"; then
        echo "$verify/restart_f11" >"$root/$verify.failed"
      fi
    fi
  else
    echo "$verify/$first_phase" >"$root/$verify.failed"
  fi
}

# 前回runのstaleなresult/failedが残るとworker異常を見逃すため、開始前に全件消す。
for verify in "${verifications[@]}"; do
  rm -f "$root/$verify.result" "$root/$verify.failed"
done

if [ "${#parallel_vs[@]}" -gt 0 ]; then
  understory_run_parallel "$workers" run_one_restart_suite "${parallel_vs[@]}"
fi
if [ "${#serial_vs[@]}" -gt 0 ]; then
  echo "== 計測系suiteは直列で実行: ${serial_vs[*]} =="
  understory_run_parallel 1 run_one_restart_suite "${serial_vs[@]}"
fi

failed=()
for verify in "${verifications[@]}"; do
  if [ -f "$root/$verify.failed" ]; then
    failed+=("$(cat "$root/$verify.failed")")
    continue
  fi
  if [ ! -f "$root/$verify.result" ]; then
    echo "$verify: resultファイルなし——ワーカー異常" >&2
    failed+=("$verify/worker")
    continue
  fi
  result_lines=$(awk 'END { print NR }' "$root/$verify.result")
  expected_lines=2
  if [ "$verify" = "vs56" ]; then
    expected_lines=3
  fi
  if [ "$result_lines" -ne "$expected_lines" ]; then
    echo "$verify: restart phaseの結果が揃っていません（${result_lines}/${expected_lines}行）——ワーカー異常" >&2
    failed+=("$verify/incomplete")
  fi
done

if [ "${#failed[@]}" -gt 0 ]; then
  echo "FAILED: ${failed[*]}" >&2
  exit 1
fi
echo "ALL PASS: ${#verifications[@]} restart verifications（workers=$workers launcher=$launcher）"
