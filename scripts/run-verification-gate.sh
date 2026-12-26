#!/usr/bin/env bash
# 検証を fast / standard / full の3段階で実行する共通入口。
# 使い方:
#   scripts/run-verification-gate.sh fast
#   scripts/run-verification-gate.sh standard [--startup-vs vs15 ...] [--skip-fast]
#   scripts/run-verification-gate.sh full [--startup-vs ...] [--vs ...] [--restart-vs ...] [--measurement-vs ...] [--skip-fast]
# 複数指定は `--vs vs20,vs22` または `--vs vs20 --vs vs22`。
set -euo pipefail
cd "$(dirname "$0")/.."

. scripts/verification-sets.sh
. scripts/process-utils.sh
. scripts/parallel-scheduler.sh

usage() {
  sed -n '2,7p' "$0"
}

append_csv_args() {
  local -n target="$1"
  local raw="$2"
  local part
  IFS=',' read -r -a parts <<<"$raw"
  for part in "${parts[@]}"; do
    [ -n "$part" ] && target+=("$part")
  done
}

measurement_script() {
  local verify="$1"
  local matches=(scripts/run-${verify}-*measurement*.sh)
  if [ ! -e "${matches[0]}" ]; then
    return 1
  fi
  if [ "${#matches[@]}" -ne 1 ]; then
    echo "measurement runnerが一意ではありません: $verify -> ${matches[*]}" >&2
    return 1
  fi
  echo "${matches[0]}"
}

measurement_restart_expected() {
  local verify="$1"
  local expected
  for expected in "${UNDERSTORY_MEASUREMENT_RESTART_VS[@]}"; do
    if [ "$verify" = "$expected" ]; then
      return 0
    fi
  done
  return 1
}

validate_measurement_runners() {
  local verify script restart_script
  for verify in "$@"; do
    script="$(measurement_script "$verify")" || {
      echo "measurement runner未定義: $verify" >&2
      exit 2
    }
    [ -x "$script" ] || {
      echo "measurement runnerが実行可能でありません: $script" >&2
      exit 2
    }
    if measurement_restart_expected "$verify"; then
      restart_script="$(measurement_restart_script "$verify")" || {
        echo "measurement restart runner未定義: $verify" >&2
        exit 2
      }
      [ -x "$restart_script" ] || {
        echo "measurement restart runnerが実行可能でありません: $restart_script" >&2
        exit 2
      }
    fi
  done
}

measurement_restart_script() {
  local verify="$1"
  local matches=(scripts/run-${verify}-restart-regression.sh)
  if [ ! -e "${matches[0]}" ]; then
    return 1
  fi
  if [ "${#matches[@]}" -ne 1 ]; then
    echo "measurement restart runnerが一意ではありません: $verify -> ${matches[*]}" >&2
    return 1
  fi
  echo "${matches[0]}"
}

filter_out_values() {
  local source_name="$1"
  local target_name="$2"
  local exclusions_name="$3"
  local -n source_ref="$source_name"
  local -n target_ref="$target_name"
  local -n exclusions_ref="$exclusions_name"
  target_ref=()
  local value exclusion skip
  for value in "${source_ref[@]}"; do
    skip=false
    for exclusion in "${exclusions_ref[@]}"; do
      if [ "$value" = "$exclusion" ]; then
        skip=true
        break
      fi
    done
    if [ "$skip" != true ]; then
      target_ref+=("$value")
    fi
  done
}

check_shell_syntax() {
  # fast gateでは`if "$@"`経由で呼ばれset -eが効かないため、途中の構文errorを最後のfileのstatusで隠さない。
  local script failed=0
  for script in scripts/*.sh; do
    bash -n "$script" || failed=1
  done
  [ "$failed" -eq 0 ]
}

check_git_whitespace() {
  # CIではPR baseをUNDERSTORY_DIFF_BASEで受け取る。localでもPR branchではmerge-baseとの差分を見て、
  # commit済みの空白だけCIで落ちるずれを防ぐ。main自体や未commit差分は従来どおりworking treeを見る。
  # gradlew.batなど公式Windows scriptはCRLFなので、行末CRを空白error扱いしない。
  local branch merge_base failed=0
  git -c core.whitespace=cr-at-eol diff --check || failed=1
  git -c core.whitespace=cr-at-eol diff --cached --check || failed=1
  if [ -n "${UNDERSTORY_DIFF_BASE:-}" ]; then
    git -c core.whitespace=cr-at-eol diff --check "${UNDERSTORY_DIFF_BASE}"..HEAD || failed=1
  elif git rev-parse --verify origin/main >/dev/null 2>&1; then
    branch="$(git branch --show-current)"
    if [ -n "$branch" ] && [ "$branch" != "main" ]; then
      merge_base="$(git merge-base origin/main HEAD)"
      git -c core.whitespace=cr-at-eol diff --check "$merge_base"..HEAD || failed=1
    fi
  fi
  [ "$failed" -eq 0 ]
}

assert_no_active_run_server() {
  local root_prefix="$PWD/mod/run"
  local hit pid cwd
  while IFS= read -r hit; do
    if [ -n "$hit" ]; then
      pid="${hit%% *}"
      cwd="${hit#* }"
      echo "既存の検証/開発serverプロセスがあります: pid=$pid cwd=$cwd" >&2
      echo "server停止前にGradle/build gateを実行すると検証汚染になるため中断します" >&2
      exit 2
    fi
  done <<< "$(understory_processes_under_prefix "$root_prefix")"
}

run_fast() {
  local failures=()
  run_check() {
    local name="$1"
    shift
    echo "== fast: $name =="
    if "$@"; then
      echo "fast PASS: $name"
    else
      echo "fast FAIL: $name" >&2
      failures+=("$name")
    fi
  }

  run_check "gate script selftest" scripts/run-verification-gate.sh selftest
  run_check "shell syntax" check_shell_syntax
  run_check "python compile" python3 -m py_compile scripts/*.py
  run_check "pure unit test boundary" python3 scripts/check_pure_unit_tests.py check
  run_check "pure unit test boundary selftest" python3 scripts/check_pure_unit_tests.py selftest
  run_check "git whitespace" check_git_whitespace
  run_check "tracked run artifacts" scripts/check_tracked_run_artifacts.sh
  run_check "startup smoke profile" python3 scripts/check_startup_smoke_profile.py check
  run_check "startup smoke profile selftest" python3 scripts/check_startup_smoke_profile.py selftest
  run_check "workflow CI concurrency" python3 scripts/check_workflow_ci_concurrency.py check
  run_check "workflow CI concurrency selftest" python3 scripts/check_workflow_ci_concurrency.py selftest
  run_check "schema change regression" scripts/check_schema_change_regression.sh
  run_check "schema change regression selftest" scripts/check_schema_change_regression.sh selftest
  run_check "schema regression body resolver selftest" scripts/resolve_schema_regression_body.sh selftest
  run_check "canon traceability" python3 scripts/check_canon_traceability.py
  run_check "UI tokens" python3 scripts/check_ui_tokens.py
  run_check "handoff graph" python3 scripts/handoff_graph.py check
  run_check "handoff graph selftest" python3 scripts/handoff_graph.py selftest
  run_check "change risk classifier selftest" python3 scripts/classify_change_risk.py --selftest
  run_check "merge readiness selftest" python3 scripts/pr_merge_readiness.py --selftest
  run_check "PR review evidence workflow" python3 scripts/check_pr_review_evidence.py workflow-check
  run_check "PR review evidence selftest" python3 scripts/check_pr_review_evidence.py selftest
  run_check "review context selftest" python3 scripts/review_context.py --selftest
  run_check "review checklist sync" python3 scripts/check_review_checklist_sync.py check
  run_check "review checklist sync selftest" python3 scripts/check_review_checklist_sync.py selftest
  run_check "x-high design todo catalog" python3 scripts/check_xhigh_design_todos.py check
  run_check "x-high design todo selftest" python3 scripts/check_xhigh_design_todos.py selftest
  run_check "process metrics selftest" python3 scripts/process_metrics.py --selftest
  run_check "save schema inventory" python3 scripts/check_save_schema.py check
  run_check "discard statistics catalog" python3 scripts/check_discard_statistics.py check
  run_check "discard statistics selftest" python3 scripts/check_discard_statistics.py selftest
  run_check "placement index catalog" python3 scripts/check_placement_index.py check
  run_check "placement index selftest" python3 scripts/check_placement_index.py selftest
  run_check "content definitions catalog" python3 scripts/check_content_definitions.py check
  run_check "content definitions selftest" python3 scripts/check_content_definitions.py selftest
  run_check "harbor template overlap" python3 scripts/generate_structure_templates.py --check
  run_check "audio asset catalog" python3 scripts/check_audio_assets.py check
  run_check "audio asset selftest" python3 scripts/check_audio_assets.py selftest
  run_check "ducking rules" python3 scripts/check_ducking_rules.py check
  run_check "ducking rules selftest" python3 scripts/check_ducking_rules.py selftest
  run_check "asset provenance manifest" python3 scripts/check_asset_provenance.py check
  run_check "asset provenance selftest" python3 scripts/check_asset_provenance.py selftest
  run_check "static asset integrity" python3 scripts/check_static_asset_integrity.py check
  run_check "static asset integrity selftest" python3 scripts/check_static_asset_integrity.py selftest
  run_check "gui texture layout" python3 scripts/check_gui_texture_layout.py check
  run_check "gui texture layout selftest" python3 scripts/check_gui_texture_layout.py selftest
  run_check "release package static" python3 scripts/check_release_package.py check
  run_check "release package selftest" python3 scripts/check_release_package.py selftest
  run_check "reproducible build static" python3 scripts/check_reproducible_build.py check
  run_check "reproducible build selftest" python3 scripts/check_reproducible_build.py selftest
  run_check "release evidence static" python3 scripts/check_release_evidence.py check
  run_check "release evidence selftest" python3 scripts/check_release_evidence.py selftest
  run_check "release evidence create selftest" python3 scripts/create_release_evidence.py selftest
  run_check "release evidence workflow" python3 scripts/check_release_evidence_workflow.py check
  run_check "release evidence workflow selftest" python3 scripts/check_release_evidence_workflow.py selftest
  run_check "release tag catalog" python3 scripts/check_release_tag.py check
  run_check "release tag selftest" python3 scripts/check_release_tag.py selftest
  run_check "security policy" python3 scripts/check_security_policy.py check
  run_check "security policy selftest" python3 scripts/check_security_policy.py selftest
  run_check "publication dry-run create selftest" python3 scripts/create_publication_dry_run.py selftest
  run_check "publication dry-run" python3 scripts/check_publication_dry_run.py check
  run_check "publication dry-run selftest" python3 scripts/check_publication_dry_run.py selftest
  run_check "measurement foreign scan" python3 scripts/check_measurement_foreign_scan.py check
  run_check "measurement foreign scan selftest" python3 scripts/check_measurement_foreign_scan.py selftest
  run_check "foreign hotpath scan" python3 scripts/check_foreign_hotpath_scan.py check
  run_check "foreign hotpath scan selftest" python3 scripts/check_foreign_hotpath_scan.py selftest
  run_check "measurement content catalog" python3 scripts/check_measurement_content.py check
  run_check "measurement content selftest" python3 scripts/check_measurement_content.py selftest
  run_check "measurement privacy fixture" python3 scripts/check_measurement_privacy.py work/fixtures/measurement_analysis/privacy_clean
  run_check "measurement privacy selftest" python3 scripts/check_measurement_privacy.py --selftest
  run_check "measurement event catalog" python3 scripts/check_measurement_events.py check
  run_check "measurement event selftest" python3 scripts/check_measurement_events.py selftest
  run_check "measurement event contract" python3 scripts/check_measurement_contract.py check
  run_check "measurement event contract selftest" python3 scripts/check_measurement_contract.py selftest
  run_check "owner privacy registry" python3 scripts/check_owner_privacy.py check
  run_check "owner privacy selftest" python3 scripts/check_owner_privacy.py selftest
  run_check "payload privacy registry" python3 scripts/check_payload_privacy.py check
  run_check "payload privacy selftest" python3 scripts/check_payload_privacy.py selftest
  run_check "measurement aggregation fixture" python3 scripts/analyze_measurement_log.py selftest
  run_check "client perf matrix" python3 scripts/client_perf_matrix.py check
  run_check "client perf matrix selftest" python3 scripts/client_perf_matrix.py selftest

  if [ "${#failures[@]}" -gt 0 ]; then
    echo "fast gate FAILED: ${failures[*]}" >&2
    return 1
  fi
  echo "fast gate PASS: static checks only; server/Gradle buildは未実行"
}

run_step() {
  local name="$1"
  shift
  echo "== $name =="
  "$@"
  echo "PASS: $name"
}

run_standard() {
  local skip_fast="$1"
  shift
  local startup_vs=("$@")
  if [ "$skip_fast" != true ]; then
    run_fast
  fi
  assert_no_active_run_server
  run_step "asset regeneration consistency" python3 scripts/check_asset_provenance.py verify-regeneration
  run_step "Gradle build" scripts/gradle-run.sh build
  run_step "reproducible jar rebuild" python3 scripts/check_reproducible_build.py verify-built-jar
  run_step "release package artifact" python3 scripts/check_release_package.py verify-built-jar
  run_step "release evidence generation" python3 scripts/create_release_evidence.py
  run_step "release evidence artifact" python3 scripts/check_release_evidence.py verify
  run_step "measurement release gate" python3 scripts/check_measurement_release_gate.py check
  run_step "measurement release gate selftest" python3 scripts/check_measurement_release_gate.py selftest
  run_step "production startup smoke" scripts/check-production-startup.sh
  run_step "production jar startup smoke" scripts/check-production-jar-startup.sh
  run_step "startup smoke regression (${startup_vs[*]})" env UNDERSTORY_REGRESSION_WORLD_PROFILE=controlled-flat UNDERSTORY_REGRESSION_JIT_PROFILE=c1 scripts/run-vs-regression.sh "${startup_vs[@]}"
  run_step "standard restart regression (${UNDERSTORY_STANDARD_RESTART_VS[*]})" scripts/run-vs-restart-regression.sh "${UNDERSTORY_STANDARD_RESTART_VS[@]}"
  run_step "OSV dependency audit" scripts/security-audit.py
  echo "standard gate PASS: asset再生成一致・build・jar再現性・公開package artifact・公開build gate・本番smoke・built jar smoke・startup smoke(${startup_vs[*]}, controlled-flat/C1)・VS-37再起動・依存auditまで確認"
}

run_full() {
  local skip_fast="$1"
  shift
  local startup_vs=("$@")
  local normal_vs=()
  local restart_vs=()
  local measurement_vs=()
  # 配列はshift後の位置引数へ入れられないため、呼び出し側でFULL_*配列を使う。
  normal_vs=("${FULL_NORMAL_VS[@]}")
  restart_vs=("${FULL_RESTART_VS[@]}")
  measurement_vs=("${FULL_MEASUREMENT_VS[@]}")

  run_standard "$skip_fast" "${startup_vs[@]}"
  assert_no_active_run_server
  local filtered_normal=()
  local filtered_restart=()
  # startup smokeはcontrolled-flat/C1なので、natural/default JITの通常回帰coverageを代替しない。
  # VS-02/03/04/05/15もfull gateのnormal regressionでは通常profileで実行する。
  filtered_normal=("${normal_vs[@]}")
  filter_out_values restart_vs filtered_restart UNDERSTORY_STANDARD_RESTART_VS
  echo "== full gate: 長時間回帰を開始します。server実行中はソース/scriptを編集しないでください =="
  if [ "${#filtered_normal[@]}" -gt 0 ]; then
    run_step "normal regression (${filtered_normal[*]})" scripts/run-vs-regression.sh "${filtered_normal[@]}"
  else
    echo "SKIP: normal regression対象なし"
  fi
  if [ "${#filtered_restart[@]}" -gt 0 ]; then
    run_step "restart regression (${filtered_restart[*]})" scripts/run-vs-restart-regression.sh "${filtered_restart[@]}"
  else
    echo "SKIP: restart regressionはstandard gateで全件済み"
  fi
  local verify script restart_script
  for verify in "${measurement_vs[@]}"; do
    script="$(measurement_script "$verify")" || {
      echo "measurement runner未定義: $verify" >&2
      exit 2
    }
    run_step "measurement regression $verify" "$script"
    if measurement_restart_expected "$verify"; then
      restart_script="$(measurement_restart_script "$verify")" || {
        echo "measurement restart runner未定義: $verify" >&2
        exit 2
      }
      run_step "measurement restart regression $verify" "$restart_script"
    fi
  done
  echo "full gate PASS: standard + 選択した長時間回帰（通常${#filtered_normal[@]}件・再起動${#filtered_restart[@]}件・measurement${#measurement_vs[@]}件）まで確認"
}

selftest() {
  local verify script restart_script
  understory_validate_vs_list startup "${UNDERSTORY_STARTUP_SMOKE_VS[@]}"
  understory_validate_vs_list normal "${UNDERSTORY_NORMAL_REGRESSION_VS[@]}"
  understory_validate_vs_list restart "${UNDERSTORY_RESTART_REGRESSION_VS[@]}"
  understory_validate_vs_list measurement "${UNDERSTORY_MEASUREMENT_VS[@]}"
  understory_validate_vs_subset startup UNDERSTORY_NORMAL_REGRESSION_VS "${UNDERSTORY_STARTUP_SMOKE_VS[@]}"
  understory_validate_vs_subset measurement_restart UNDERSTORY_MEASUREMENT_VS "${UNDERSTORY_MEASUREMENT_RESTART_VS[@]}"
  validate_measurement_runners "${UNDERSTORY_MEASUREMENT_VS[@]}"
  local sample=(vs01 vs02 vs03)
  local exclusions=(vs02)
  local filtered=()
  filter_out_values sample filtered exclusions
  if [ "${#filtered[@]}" -ne 2 ] || [ "${filtered[0]}" != vs01 ] || [ "${filtered[1]}" != vs03 ]; then
    echo "重複coverage除外filterが不正です: ${filtered[*]}" >&2
    exit 1
  fi
  local runner base runner_verify expected runner_registered
  for runner in scripts/run-vs*-*measurement*.sh; do
    [ -e "$runner" ] || continue
    base="$(basename "$runner")"
    if [[ "$base" =~ ^run-(vs[0-9]+)-.*measurement.*\.sh$ ]]; then
      runner_verify="${BASH_REMATCH[1]}"
      runner_registered=false
      for expected in "${UNDERSTORY_MEASUREMENT_VS[@]}"; do
        if [ "$runner_verify" = "$expected" ]; then
          runner_registered=true
          break
        fi
      done
      if [ "$runner_registered" != true ]; then
        echo "measurement runnerがUNDERSTORY_MEASUREMENT_VSへ未登録です: $runner" >&2
        exit 1
      fi
    fi
  done
  for script in scripts/run-vs-regression.sh scripts/run-vs-restart-regression.sh scripts/run-server-direct.sh scripts/check-production-startup.sh scripts/check-production-jar-startup.sh scripts/gradle-run.sh scripts/check_content_definitions.py; do
    [ -x "$script" ] || {
      echo "gate依存scriptが実行可能でありません: $script" >&2
      exit 1
    }
  done
  local whitespace_repo
  whitespace_repo="$(mktemp -d "${TMPDIR:-/tmp}/understory-gate-whitespace.XXXXXX")"
  git -C "$whitespace_repo" init -q
  printf 'echo ok\r\n' > "$whitespace_repo/test.bat"
  git -C "$whitespace_repo" add test.bat
  (
    cd "$whitespace_repo"
    # CI専用のbase指定が一時repo fixtureへ漏れると、存在しないrefでpositive fixtureがfailする。
    unset UNDERSTORY_DIFF_BASE
    if ! check_git_whitespace >/dev/null 2>&1; then
      echo "CRLF fileがgit whitespace checkでfailしました" >&2
      exit 1
    fi
    printf 'echo bad  \n' > bad.txt
    git add bad.txt
    if check_git_whitespace >/dev/null 2>&1; then
      echo "行末空白がgit whitespace checkを通過しました" >&2
      exit 1
    fi
  )
  rm -rf -- "$whitespace_repo"
  local shell_repo
  shell_repo="$(mktemp -d "${TMPDIR:-/tmp}/understory-gate-shell.XXXXXX")"
  mkdir -p "$shell_repo/scripts"
  printf 'echo ok\n' > "$shell_repo/scripts/good.sh"
  (
    cd "$shell_repo"
    if ! check_shell_syntax >/dev/null 2>&1; then
      echo "正常なshell scriptがsyntax checkでfailしました" >&2
      exit 1
    fi
    printf 'if true; then\n' > scripts/bad.sh
    if check_shell_syntax >/dev/null 2>&1; then
      echo "shell構文errorがsyntax checkを通過しました" >&2
      exit 1
    fi
  )
  rm -rf -- "$shell_repo"
  understory_parallel_scheduler_selftest
  echo "verification gate selftest passed: fast/standard/full definitions, runner mappings, CRLF whitespace handling, shell syntax failure propagation, and parallel scheduler behavior are consistent"
}

if [ "$#" -lt 1 ]; then
  usage >&2
  exit 2
fi
mode="$1"
shift

if [ "$mode" = "--help" ] || [ "$mode" = "-h" ]; then
  usage
  exit 0
fi
if [ "$mode" = "selftest" ]; then
  selftest
  exit 0
fi
if [[ "$mode" != fast && "$mode" != standard && "$mode" != full ]]; then
  echo "未知のgate: $mode" >&2
  usage >&2
  exit 2
fi

skip_fast=false
startup_vs=()
FULL_NORMAL_VS=()
FULL_RESTART_VS=()
FULL_MEASUREMENT_VS=()
while [ "$#" -gt 0 ]; do
  case "$1" in
    --skip-fast)
      [ "$mode" != fast ] || { echo "--skip-fastはfastでは意味がありません" >&2; exit 2; }
      skip_fast=true
      shift
      ;;
    --startup-vs)
      [ "$mode" != fast ] || { echo "--startup-vsはstandard/fullでのみ使えます" >&2; exit 2; }
      [ "$#" -ge 2 ] || { echo "--startup-vsには値が必要です" >&2; exit 2; }
      append_csv_args startup_vs "$2"
      shift 2
      ;;
    --vs)
      [ "$mode" = full ] || { echo "--vsはfullでのみ使えます。standardの起動smokeは--startup-vsを使ってください" >&2; exit 2; }
      [ "$#" -ge 2 ] || { echo "--vsには値が必要です" >&2; exit 2; }
      append_csv_args FULL_NORMAL_VS "$2"
      shift 2
      ;;
    --restart-vs)
      [ "$mode" = full ] || { echo "--restart-vsはfullでのみ使えます" >&2; exit 2; }
      [ "$#" -ge 2 ] || { echo "--restart-vsには値が必要です" >&2; exit 2; }
      append_csv_args FULL_RESTART_VS "$2"
      shift 2
      ;;
    --measurement-vs)
      [ "$mode" = full ] || { echo "--measurement-vsはfullでのみ使えます" >&2; exit 2; }
      [ "$#" -ge 2 ] || { echo "--measurement-vsには値が必要です" >&2; exit 2; }
      append_csv_args FULL_MEASUREMENT_VS "$2"
      shift 2
      ;;
    --help|-h)
      usage
      exit 0
      ;;
    *)
      echo "未知の引数: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

if [ "${#startup_vs[@]}" -eq 0 ]; then
  startup_vs=("${UNDERSTORY_STARTUP_SMOKE_VS[@]}")
fi
if [ "${#FULL_NORMAL_VS[@]}" -eq 0 ]; then
  FULL_NORMAL_VS=("${UNDERSTORY_NORMAL_REGRESSION_VS[@]}")
fi
if [ "${#FULL_RESTART_VS[@]}" -eq 0 ]; then
  FULL_RESTART_VS=("${UNDERSTORY_RESTART_REGRESSION_VS[@]}")
fi
if [ "${#FULL_MEASUREMENT_VS[@]}" -eq 0 ]; then
  FULL_MEASUREMENT_VS=("${UNDERSTORY_MEASUREMENT_VS[@]}")
fi
understory_validate_vs_list startup "${startup_vs[@]}"
understory_validate_vs_list normal "${FULL_NORMAL_VS[@]}"
understory_validate_vs_list restart "${FULL_RESTART_VS[@]}"
understory_validate_vs_list measurement "${FULL_MEASUREMENT_VS[@]}"
understory_validate_vs_subset startup UNDERSTORY_STARTUP_SMOKE_VS "${startup_vs[@]}"
understory_validate_vs_subset normal UNDERSTORY_NORMAL_REGRESSION_VS "${FULL_NORMAL_VS[@]}"
understory_validate_vs_subset restart UNDERSTORY_RESTART_REGRESSION_VS "${FULL_RESTART_VS[@]}"
if [ "$mode" = full ]; then
  validate_measurement_runners "${FULL_MEASUREMENT_VS[@]}"
fi

case "$mode" in
  fast)
    run_fast
    ;;
  standard)
    run_standard "$skip_fast" "${startup_vs[@]}"
    ;;
  full)
    run_full "$skip_fast" "${startup_vs[@]}"
    ;;
esac
