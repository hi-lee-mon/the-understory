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
