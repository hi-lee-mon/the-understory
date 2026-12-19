#!/usr/bin/env bash
# VS-02〜VS-36とVS-38の起動時検証を、検証ごとに隔離した使い捨てワールドで実行する。
# 使い方: scripts/run-vs-regression.sh [vs02 ...]
# 集計行が出た時点で検証は完了している。R-48の停止遅延で残る使い捨てサーバーは、
# runディレクトリをcwdに持つdevlaunchプロセスだけを特定して止める。
# 高速回帰では従来どおり集計後に切断するため central halt は無効化し、
# 正常停止・保存・再起動は scripts/run-vs-restart-regression.sh で検証する。
# 地形検証は結果を再現可能にするため、既定では既存開発ワールドと同じ固定シードを使う。
# 単一シードの偶然合格を疑うときは別シードでも地形系を実行する:
# UNDERSTORY_REGRESSION_SEED=<seed> scripts/run-vs-regression.sh vs08 vs09 vs13
#
# 並列実行（Issue #339）——ワーカー数は UNDERSTORY_REGRESSION_WORKERS（既定4）。
# 各スロットは専用port（25600+スロット番号）を使い、1スロット1suiteなので衝突しない。
# 1を指定すると直列——診断時の再現用。全件を1プロセスで見たいときに使う。
# 既定ではwriteServerDirectLaunchが書いた解決済みclasspathを使い、Gradleを介さず
# java直接起動する（Gradle configurationをsuiteごとに払い直さない）。診断で従来経路を
# 再現するときは UNDERSTORY_REGRESSION_LAUNCHER=gradle を指定する。CIではworkers=2を明示指定する。
# 負荷感受が実証されたsuiteはUNDERSTORY_LOAD_SENSITIVE_VSで直列化されるため、
# ワーカー数を上げてもそれらは並列化されない。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/verification-sets.sh
. scripts/process-utils.sh
. scripts/parallel-scheduler.sh

if [ "$#" -gt 0 ]; then
  verifications=("$@")
else
  verifications=("${UNDERSTORY_NORMAL_REGRESSION_VS[@]}")
fi
understory_validate_vs_list verification "${verifications[@]}" || exit 2
understory_validate_vs_subset verification UNDERSTORY_NORMAL_REGRESSION_VS "${verifications[@]}" || exit 2

world_profile="${UNDERSTORY_REGRESSION_WORLD_PROFILE:-natural}"
if [ "$world_profile" != "natural" ] && [ "$world_profile" != "controlled-flat" ]; then
  echo "UNDERSTORY_REGRESSION_WORLD_PROFILE は natural または controlled-flat で指定する（got: $world_profile）" >&2
  exit 2
fi
controlled_flat_properties="$PWD/work/verification/startup_smoke_controlled_flat.properties"
if [ "$world_profile" = "controlled-flat" ] && [ ! -f "$controlled_flat_properties" ]; then
  echo "controlled-flat profileのpropertiesがありません: $controlled_flat_properties" >&2
  exit 2
fi

jit_profile="${UNDERSTORY_REGRESSION_JIT_PROFILE:-default}"
if [ "$jit_profile" != "default" ] && [ "$jit_profile" != "c1" ]; then
  echo "UNDERSTORY_REGRESSION_JIT_PROFILE は default または c1 で指定する（got: $jit_profile）" >&2
  exit 2
fi

# MSPT/tick計測をpass/fail判定へ使うsuiteを直列フェーズへ分ける。
# 並列負荷ではserverがwall-clockへ追いつかず、時間計測だけでなく実体の生死や
# アイテム移動のtick完了を見る検証までwall-clock観測の隙間で偽failする（workers=4の
# 全件実験でvs07/vs18/vs22が落下——直列では全件PASSのsuite）。計測系は必ず直列とし、
# それ以外もワーカー数を絞って競合を抑えるのが並列運用の前提になる。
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

root="$PWD/mod/run-regression"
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

# 1suiteのライフサイクル全体——使い捨てワールドの用意・起動・集計監視・停止まで。
# 結果は $root/$verify.result へ書く（並列ワーカー間の受け渡しはファイルで行う）。
run_one_suite() {
  # workerは監視対象（killしたserver）より長生きしなければならない。
  # kill後のwaitは必ず非ゼロを返し、set -eのままでは結果ファイルを書く前に
  # 関数ごと死んでスケジューラが早期に畳まれる（並列化の初回実機で実発生）。
  # 個々の失敗は最後の結果分析が検出するため、ここではset +eで進み抜く。
  set +e
  local verify="$1"
  local slot="$2"
  local run_dir="$root/$verify"
  local log="$root/$verify.log"
  local port=$((25600 + slot))
  local started_at
  started_at=$(date +%s)
  rm -rf "$run_dir"
  mkdir -p "$run_dir"
  rm -f "$root/$verify.result"
  {
    printf 'level-seed=%s\nserver-port=%s\n' "${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}" "$port"
    if [ "$world_profile" = "controlled-flat" ]; then
      cat "$controlled_flat_properties"
    fi
  } >"$run_dir/server.properties"
  : >"$log"

  # 既存JAVA_TOOL_OPTIONSより後ろへprofileを置く。後ろのVM optionが勝つため、
  # 利用者が事前に別JIT設定を入れていても明示profileが優先される。
  local java_tool_options="-Dunderstory.verificationHalt=false ${JAVA_TOOL_OPTIONS:-}"
  if [ "$jit_profile" = "c1" ]; then
    java_tool_options="$java_tool_options -XX:TieredStopAtLevel=1"
  fi

  if [ "$launcher" = "direct" ]; then
    VERIFY="$verify" JAVA_TOOL_OPTIONS="$java_tool_options" scripts/run-server-direct.sh "$run_dir" >"$log" 2>&1 &
  else
    VERIFY="$verify" JAVA_TOOL_OPTIONS="$java_tool_options" scripts/gradle-run.sh runServer -PunderstoryRunDir="$run_dir" "${parallel_gradle_args[@]}" >"$log" 2>&1 &
  fi
  local runner_pid=$!
  local deadline=$((SECONDS + 180))
  local stopped_after_result=false
  while kill -0 "$runner_pid" 2>/dev/null; do
    if grep -qE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log"; then
      # 集計行はすでにfileへ出ている。正常停止・保存はrestart回帰が担うため、
      # 使い捨てserverのshutdown hook完了を待たずTERM直後にKILLへ進む。
      kill_disposable_server "$run_dir" "$runner_pid" TERM
      sleep 0.2
      kill_disposable_server "$run_dir" "$runner_pid" KILL
      stopped_after_result=true
      break
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
      kill_disposable_server "$run_dir" "$runner_pid" TERM
      sleep 1
      kill_disposable_server "$run_dir" "$runner_pid" KILL
      break
    fi
    sleep 0.2
  done
  local run_status=0
  wait "$runner_pid" 2>/dev/null || run_status=$?
  kill_disposable_server "$run_dir" "" KILL

  local result
  result=$(grep -oE 'verification end:? pass=[0-9]+ fail=[0-9]+' "$log" | tail -1 || true)
  if [ -z "$result" ]; then
    result='verification end の集計行なし'
  fi
  local suffix=''
  if [ "$stopped_after_result" = true ]; then
    suffix='（集計後の停止遅延を切断）'
  fi
  {
    echo "$verify: $result$suffix wall=$(( $(date +%s) - started_at ))s"
    if ! grep -q 'fail=0' <<<"$result" && [ "$run_status" -ne 0 ]; then
      echo "$verify: server status=$run_status（$log）"
    fi
  } >"$root/$verify.result"
}

# 集計はresultファイルを読む——前回runのstaleが残るとworker異常を見逃すため、開始前に全件消す。
for verify in "${verifications[@]}"; do
  rm -f "$root/$verify.result"
done

# スロット使用の宣言をworker側のechoへ残しつつ、並列制御は共通部品へ委譲する。
run_one_suite_with_banner() {
  echo "== $1 ==（slot$2 port$((25600 + $2))）"
  run_one_suite "$1" "$2"
}
if [ "${#parallel_vs[@]}" -gt 0 ]; then
  understory_run_parallel "$workers" run_one_suite_with_banner "${parallel_vs[@]}"
fi
if [ "${#serial_vs[@]}" -gt 0 ]; then
  echo "== 計測系suiteは直列で実行: ${serial_vs[*]} =="
  understory_run_parallel 1 run_one_suite_with_banner "${serial_vs[@]}"
fi

# 集計——suiteの指定順で安定出力する。failしたsuiteだけ集める。
failed=()
for verify in "${verifications[@]}"; do
  if [ -f "$root/$verify.result" ]; then
    cat "$root/$verify.result"
    if ! grep -q 'fail=0' "$root/$verify.result"; then
      failed+=("$verify")
    fi
  else
    echo "$verify: resultファイルなし——ワーカー異常"
    failed+=("$verify")
  fi
done

if [ "${#failed[@]}" -gt 0 ]; then
  echo "FAILED: ${failed[*]}" >&2
  exit 1
fi
echo "ALL PASS: ${#verifications[@]} verifications（workers=$workers launcher=$launcher）"
