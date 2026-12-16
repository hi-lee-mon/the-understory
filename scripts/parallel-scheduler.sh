# 使い捨てserver回帰の並列スケジューラ共通部品（Issue #339）。
# sourceして使うこと。直接実行しない。
#
# ワーカー関数は (item, slot) を引数に取り、1件のライフサイクル全体を実行する。
# 結果の受け渡しはファイルで行う——workerはサブシェルで動くため、
# 呼び出し側へ変数では返せない。worker内ではset +eにして進み抜くこと
# （killしたserverのwaitが非ゼロを返し、set -eでは結果を書く前に関数ごと死ぬ）。
#
# 使い方:
#   understory_run_parallel <workers> <worker_fn> item1 item2 ...
#   戻り値は常に0——成否の判定は結果ファイル側で行う。

understory_run_parallel() {
  local workers="$1"
  local worker_fn="$2"
  shift 2
  local items=("$@")
  local total="${#items[@]}"
  if [ "$total" -eq 0 ]; then
    return 0
  fi

  local next_index=0
  local -a slot_pids=()
  local -a running_slots=()

  # 配列の所属管理はこのスケジューラだけで行い、起動処理はpid記録に限定する（二重登録を防ぐ）。
  start_next() {
    local slot="$1"
    local item="${items[$next_index]}"
    "$worker_fn" "$item" "$slot" &
    slot_pids[$slot]=$!
    next_index=$((next_index + 1))
  }

  local slot
  for slot in $(seq 0 $((workers - 1))); do
    if [ "$next_index" -ge "$total" ]; then
      break
    fi
    start_next "$slot"
    running_slots+=("$slot")
  done

  # 完了検知はポーリング（1秒粒度）——タイムアウト監視も1秒粒度なので、これで分解能は足りる。
  while [ "${#running_slots[@]}" -gt 0 ]; do
    sleep 1
    local remaining=()
    for slot in "${running_slots[@]}"; do
      if kill -0 "${slot_pids[$slot]}" 2>/dev/null; then
        remaining+=("$slot")
      else
        wait "${slot_pids[$slot]}" 2>/dev/null || true
        if [ "$next_index" -lt "$total" ]; then
          start_next "$slot"
          remaining+=("$slot")
        fi
      fi
    done
    if [ "${#remaining[@]}" -gt 0 ]; then
      running_slots=("${remaining[@]}")
    else
      running_slots=()
    fi
  done
  return 0
}

understory_parallel_selftest_worker() {
  printf '%s:%s\n' "$1" "$2" >>"$UNDERSTORY_PARALLEL_SELFTEST_OUT"
  sleep 0.05
  if [ "$1" = "x-fail" ]; then
    return 1
  fi
  return 0
}

# worker失敗でスケジューラが畳まれないこと、全itemへslotが払い出されることをfast gateで確認する。
understory_parallel_scheduler_selftest() {
  local tmpdir
  tmpdir=$(mktemp -d /tmp/understory-parallel-selftest.XXXXXX 2>/dev/null || mktemp -d -t understory-parallel-selftest) || return 1
  local output="$tmpdir/out"
  : >"$output"
  export UNDERSTORY_PARALLEL_SELFTEST_OUT="$output"
  understory_run_parallel 3 understory_parallel_selftest_worker a b c x-fail d e f
  local status=$?
  unset UNDERSTORY_PARALLEL_SELFTEST_OUT

  local ok=true
  local item
  if [ "$status" -ne 0 ]; then
    echo "parallel scheduler selftest: worker失敗時にscheduler全体が非ゼロです: $status" >&2
    ok=false
  fi
  for item in a b c x-fail d e f; do
    if [ "$(grep -c "^${item}:" "$output" 2>/dev/null || true)" != "1" ]; then
      echo "parallel scheduler selftest: itemの実行記録が1件ではありません: $item" >&2
      ok=false
    fi
  done
  if ! awk -F: 'NF == 2 && $2 ~ /^[012]$/ { count++ } END { exit(count == 7 ? 0 : 1) }' "$output"; then
    echo "parallel scheduler selftest: slot払い出しがworkers=3の範囲を外れています" >&2
    cat "$output" >&2
    ok=false
  fi
  rm -rf "$tmpdir"
  [ "$ok" = true ]
}
