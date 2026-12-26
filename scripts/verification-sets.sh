# 検証対象の既定集合。gateと個別runnerで共有し、新しいVS追加時の更新漏れを防ぐ。
# sourceして使うこと。直接実行しない。

UNDERSTORY_STARTUP_SMOKE_VS=(vs15 vs02 vs03 vs04 vs05)
UNDERSTORY_NORMAL_REGRESSION_VS=(vs02 vs03 vs04 vs05 vs06 vs07 vs08 vs09 vs10 vs11 vs12 vs13 vs14 vs15 vs16 vs17 vs18 vs19 vs20 vs21 vs22 vs23 vs24 vs25 vs26 vs27 vs28 vs29 vs30 vs31 vs32 vs33 vs34 vs35 vs36 vs38 vs46 vs48 vs49 vs50 vs51 vs52 vs53 vs54 vs55 vs56 vs57 vs58 vs59 vs60 vs61 vs62)
UNDERSTORY_RESTART_REGRESSION_VS=(vs28 vs35 vs37 vs53 vs54 vs55 vs56 vs57 vs58 vs59 vs60 vs62)
# 並列負荷で偽failすることが実証されたsuite——MSPT/tick負荷の時間計測（vs07/vs28/vs35）と、
# チャンク読込の遅れが実体生成・アイテム移動のtick完了へ影響して偽failするもの（vs18/vs22）と、
# 構造materializeのwall-ms計測を持つもの（vs53）と、boss/performance windowをtick駆動で統合するもの（vs60）。
# run-vs-regression.shとrun-vs-restart-regression.shはこれらを並列フェーズから外し直列で実行する。
# 実証根拠：workers=4とworkers=2の両方でvs22が同一箇所で落下・vs18はworkers=4で落下
# （直列ではいずれも安定PASS）。vs31はhook drop準備をentity lookup待ちへ修正後、加重並列で安定PASSしたため対象外。
# 並列負荷下で新たな偽failが出たsuiteはここへ追加する。
UNDERSTORY_LOAD_SENSITIVE_VS=(vs07 vs18 vs22 vs28 vs35 vs53 vs60)
UNDERSTORY_MEASUREMENT_VS=(vs39 vs40 vs41 vs42 vs43 vs44 vs45 vs47 vs57 vs58 vs59 vs60)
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
