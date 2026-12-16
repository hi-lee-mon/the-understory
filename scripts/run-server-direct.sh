#!/usr/bin/env bash
# ModDevGradleがwriteServerDirectLaunch時に書いた解決済みclasspathを使い、
# Gradleを介さず検証serverをjava直接起動する。
# 使い方: scripts/run-server-direct.sh <run-dir>
# 事前に writeServerDirectLaunch を実行しておくこと。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/java-utils.sh
understory_resolve_java_home

if [ "$#" -ne 1 ]; then
  echo "使い方: scripts/run-server-direct.sh <run-dir>" >&2
  exit 2
fi
run_dir="$1"
if [ ! -d "$run_dir" ]; then
  echo "run-dirがありません: $run_dir" >&2
  exit 2
fi

moddev_dir="$PWD/mod/build/moddev"
vm_args_file="$moddev_dir/serverRunVmArgs.txt"
program_args_file="$moddev_dir/serverRunProgramArgs.txt"
classpath_file="$moddev_dir/serverRunClasspath.txt"
mod_folders_file="$moddev_dir/serverRunModFolders.txt"
regression_log4j2_file="$moddev_dir/serverRunRegressionLog4j2.xml"
for file in "$vm_args_file" "$program_args_file" "$classpath_file" "$mod_folders_file" "$regression_log4j2_file" "$moddev_dir/serverLegacyClasspath.txt"; do
  if [ ! -f "$file" ]; then
    echo "server直接起動の前提ファイルがありません: $file" >&2
    echo "先に writeServerDirectLaunch を実行してください" >&2
    exit 2
  fi
done

classpath="$(cat "$classpath_file")"
mod_folders_arg="$(cat "$mod_folders_file")"
if [ -z "$classpath" ] || [ -z "$mod_folders_arg" ]; then
  echo "server直接起動のclasspath/modFoldersが空です。writeServerDirectLaunchを再実行してください" >&2
  exit 2
fi

java_bin="${JAVA_HOME%/}/bin/java"
if [ ! -x "$java_bin" ]; then
  java_bin=java
fi
if [ -n "${VERIFY:-}" ]; then
  export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.verifySuite=${VERIFY} -Dunderstory.${VERIFY}verify=true"
fi

# --gameDir は"."なので、run-dirをcwdにしてexecする。pid自体がserverプロセスになり、
# process-utilsのcwd検出と同じ停止経路を使える。引数構成はrunServerがJavaExecへ渡す形を再現する。
cd "$run_dir"
exec "$java_bin" \
  "$mod_folders_arg" \
  "@$vm_args_file" \
  "-Dlog4j2.configurationFile=$regression_log4j2_file" \
  -Dfile.encoding=UTF-8 \
  -Duser.country \
  -Duser.language=en \
  -Duser.variant \
  -cp "$classpath" \
  net.neoforged.devlaunch.Main \
  "@$program_args_file"
