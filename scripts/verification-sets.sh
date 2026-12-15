# 検証対象の既定集合。gateと個別runnerで共有し、新しいVS追加時の更新漏れを防ぐ。
# sourceして使うこと。直接実行しない。

UNDERSTORY_STARTUP_SMOKE_VS=(vs15 vs02 vs03 vs04 vs05)
UNDERSTORY_NORMAL_REGRESSION_VS=(vs02 vs03 vs04 vs05 vs06 vs07 vs08 vs09 vs10 vs11 vs12 vs13 vs14 vs15 vs16 vs17 vs18 vs19 vs20 vs21 vs22 vs23 vs24 vs25 vs26 vs27 vs28 vs29 vs30 vs31 vs32 vs33 vs34 vs35 vs36 vs38 vs46 vs48 vs49)
UNDERSTORY_RESTART_REGRESSION_VS=(vs28 vs35 vs37)
UNDERSTORY_MEASUREMENT_VS=(vs39 vs40 vs41 vs42 vs43 vs44 vs45 vs47)
UNDERSTORY_MEASUREMENT_RESTART_VS=(vs40 vs41)
UNDERSTORY_STANDARD_RESTART_VS=(vs37)

understory_validate_vs_list() {
  local label="$1"
  shift
  local name
  local -A seen=()
  for name in "$@"; do
    if [[ ! "$name" =~ ^vs[0-9]+$ ]]; then
      echo "不正な${label}: $name" >&2
      return 2
    fi
    if [[ -n "${seen[$name]+x}" ]]; then
      echo "重複した${label}: $name" >&2
      return 2
    fi
    seen[$name]=1
  done
  return 0
}

understory_validate_vs_subset() {
  local label="$1"
  local allowed_name="$2"
  shift 2
  local -n allowed_ref="$allowed_name"
  local value allowed found
  for value in "$@"; do
    found=false
    for allowed in "${allowed_ref[@]}"; do
      if [ "$value" = "$allowed" ]; then
        found=true
        break
      fi
    done
    if [ "$found" != true ]; then
      echo "未対応の${label}: $value" >&2
      return 2
    fi
  done
  return 0
}
