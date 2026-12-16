# 使い捨てserverプロセスの検出・停止をOS差分なしで行う共通関数群。
# sourceして使うこと。直接実行しない。
#
# Linuxでは/proc/<pid>/cwdをreadlinkで辿り、/procのないmacOSではlsofでcwdを調べる。
# どちらでも「cwdがrun_dirと一致するjava/serverプロセス」を同じ意味で特定できる。

# cwdがrun_dirと完全一致するプロセスのpidを1行1件で出力する。
understory_pids_with_cwd() {
  local run_dir="$1"
  if [ -z "$run_dir" ]; then
    return 0
  fi
  if [ -d /proc ]; then
    local proc cwd pid
    for proc in /proc/[0-9]*/cwd; do
      pid="${proc#/proc/}"
      pid="${pid%/cwd}"
      cwd="$(readlink "$proc" 2>/dev/null || true)"
      if [ "$cwd" = "$run_dir" ]; then
        printf '%s\n' "$pid"
      fi
    done
  else
    lsof -a -d cwd -t -- "$run_dir" 2>/dev/null || true
  fi
}

# cwdがroot_prefix自体またはその文字列prefixに一致するプロセスを "pid cwd" 形式で出力する。
# assert_no_active_run_serverのように、run*配下で動くserverの混入検査へ使う。
understory_processes_under_prefix() {
  local root_prefix="$1"
  if [ -z "$root_prefix" ]; then
    return 0
  fi
  if [ -d /proc ]; then
    local proc cwd pid
    for proc in /proc/[0-9]*/cwd; do
      pid="${proc#/proc/}"
      pid="${pid%/cwd}"
      cwd="$(readlink "$proc" 2>/dev/null || true)"
      if [[ "$cwd" == "$root_prefix"* ]]; then
        printf '%s %s\n' "$pid" "$cwd"
      fi
    done
  else
    # lsof -Fpn は p<pid> / n<path> の交互行。cwdだけを出させるため-d cwdを指定する。
    lsof -d cwd -Fpn 2>/dev/null | awk -v prefix="$root_prefix" '
      /^p/ { pid = substr($0, 2); next }
      /^n/ {
        cwd = substr($0, 2)
        if (index(cwd, prefix) == 1) {
          printf "%s %s\n", pid, cwd
        }
      }
    '
  fi
}

# cwdがrun_dirと一致するプロセスへsignalを送り、runner_pidがあればそれにも送る。
# 従来各scriptへ複写されていたTERM→KILLの2段停止を1関数へ集約する。
understory_kill_by_cwd() {
  local run_dir="$1"
  local signal="${2:-TERM}"
  local runner_pid="${3:-}"
  local pid
  while IFS= read -r pid; do
    if [ -n "$pid" ]; then
      kill -"$signal" "$pid" 2>/dev/null || true
    fi
  done <<< "$(understory_pids_with_cwd "$run_dir")"
  if [ -n "$runner_pid" ]; then
    kill -"$signal" "$runner_pid" 2>/dev/null || true
  fi
}
