#!/usr/bin/env bash
# git add -A事故の再発防止（2026-12-15改善）：検証serverのrun成果物がtracked化していたらfail。
# gitignoreは再帰patternで防ぐが、force-addや過去のtracked残りをCIで確実に止める。
set -euo pipefail
cd "$(dirname "$0")/.."

tracked="$(git ls-files)"
hits=()
while IFS= read -r path; do
  case "$path" in
    mod/run|mod/run/*|mod/run-*/*|mod/mod/run|mod/mod/run/*|mod/mod/run-*/*|mod/world|mod/world/*|mod/logs|mod/logs/*|mod/server.properties|mod/eula.txt|mod/run-regression/*|mod/run-restart-regression/*)
      hits+=("$path")
      ;;
  esac
done <<<"$tracked"

if [ "${#hits[@]}" -gt 0 ]; then
  echo "検証server成果物がtracked化しています（git rm --cachedで外してください）:" >&2
  printf '  %s\n' "${hits[@]}" >&2
  exit 1
fi
echo "tracked run artifacts check passed: mod/run-*・world・logsは未tracked"
