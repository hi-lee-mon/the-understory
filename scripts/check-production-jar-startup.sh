#!/usr/bin/env bash
# build済み公開jarだけをmodとして起動し、dev classes/resourcesなしでも本番contentだけを読むことを確認する。
# 公開jarへVERIFY/debug propertyを付けた悪用入力でも、検証harness不在なら無効化されることを同時に見る。
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/java-utils.sh
. scripts/process-utils.sh
understory_resolve_java_home

moddev_dir="$PWD/mod/build/moddev"
vm_args_file="$moddev_dir/serverRunVmArgs.txt"
program_args_file="$moddev_dir/serverRunProgramArgs.txt"
classpath_file="$moddev_dir/serverRunClasspath.txt"
regression_log4j2_file="$moddev_dir/serverRunRegressionLog4j2.xml"
jar_classpath_file="$moddev_dir/serverRunJarClasspath.txt"
missing_prerequisite=false
for file in "$vm_args_file" "$program_args_file" "$classpath_file" "$regression_log4j2_file" "$moddev_dir/serverLegacyClasspath.txt"; do
  if [ ! -f "$file" ]; then
    missing_prerequisite=true
    break
  fi
done
if [ "$missing_prerequisite" = true ]; then
  echo "production jar startupの前提を生成します: writeServerDirectLaunch"
  scripts/gradle-run.sh writeServerDirectLaunch
fi
for file in "$vm_args_file" "$program_args_file" "$classpath_file" "$regression_log4j2_file" "$moddev_dir/serverLegacyClasspath.txt"; do
  if [ ! -f "$file" ]; then
    echo "production jar startupの前提ファイルがありません: $file" >&2
    echo "writeServerDirectLaunchで生成できませんでした" >&2
    exit 2
  fi
done

mod_version="$(sed -n 's/^mod_version=//p' mod/gradle.properties | tail -1)"
minecraft_version="$(sed -n 's/^minecraft_version=//p' mod/gradle.properties | tail -1)"
jar="$PWD/mod/build/libs/understory-${minecraft_version}-${mod_version}.jar"
if [ -z "$mod_version" ] || [ -z "$minecraft_version" ] || [ ! -f "$jar" ]; then
  echo "build済み公開jarがありません: $jar" >&2
  echo "先にGradle buildを実行してください" >&2
  exit 2
fi

python3 - "$classpath_file" "$jar_classpath_file" "$PWD/mod/build/classes/java/main" "$PWD/mod/build/resources/main" <<'PY'
import sys
from pathlib import Path

source = Path(sys.argv[1])
target = Path(sys.argv[2])
remove = {sys.argv[3], sys.argv[4]}
classpath = source.read_text(encoding="utf-8").strip()
parts = [part for part in classpath.split(":") if part not in remove]
target.write_text(":".join(parts) + "\n", encoding="utf-8")
PY
classpath="$(cat "$jar_classpath_file")"
if [ -z "$classpath" ]; then
  echo "production jar startupのclasspathが空です" >&2
  exit 2
fi
if [[ ":$classpath:" == *":$PWD/mod/build/classes/java/main:"* ]] || [[ ":$classpath:" == *":$PWD/mod/build/resources/main:"* ]]; then
  echo "production jar startupのclasspathへdev classes/resourcesが残っています" >&2
  exit 2
fi

run_dir="$PWD/mod/run-regression/production-jar-startup"
log="$PWD/mod/run-regression/production-jar-startup.log"
rm -rf "$run_dir"
mkdir -p "$run_dir"
printf 'level-seed=%s\nserver-port=%s\n' "${UNDERSTORY_REGRESSION_SEED:-3147572265840194426}" "$((26700 + ($$ % 100)))" >"$run_dir/server.properties"
: >"$log"

java_bin="${JAVA_HOME%/}/bin/java"
if [ ! -x "$java_bin" ]; then
  java_bin=java
fi

kill_disposable_server() {
  local signal="${1:-TERM}"
  understory_kill_by_cwd "$run_dir" "$signal" "${runner_pid:-}"
}

(
  cd "$run_dir"
  exec "$java_bin" \
    "-Dfml.modFolders=understory%%$jar" \
    -Dunderstory.debugCommands=true \
    -Dunderstory.verifySuite=vs15 \
    -Dunderstory.vs15verify=true \
    "@$vm_args_file" \
    "-Dlog4j2.configurationFile=$regression_log4j2_file" \
    -Dfile.encoding=UTF-8 \
    -Duser.country \
    -Duser.language=en \
    -Duser.variant \
    -cp "$classpath" \
    net.neoforged.devlaunch.Main \
    "@$program_args_file"
) >"$log" 2>&1 &
runner_pid=$!

found=false
deadline=$((SECONDS + 90))
while kill -0 "$runner_pid" 2>/dev/null; do
  if grep -q 'testPlacements=0 testPlacementSuite=none' "$log" \
    && grep -q 'testChapterOverrides=0' "$log" \
    && grep -Eq 'loaded: .*placements=[1-9][0-9]* ' "$log"; then
    found=true
    break
  fi
  if grep -qE 'NoClassDefFoundError|ClassNotFoundException|Exception in thread|Failed to start|testPlacements=[1-9][0-9]* testPlacementSuite=' "$log"; then
    break
  fi
  if [ "$SECONDS" -ge "$deadline" ]; then
    break
  fi
  sleep 1
done

kill_disposable_server TERM
sleep 1
kill_disposable_server KILL
wait "$runner_pid" 2>/dev/null || true

if [ "$found" = true ]; then
  echo "production jar startup check passed: built jar only; verification/debug properties do not activate test content"
  exit 0
fi

echo "production jar startup check failed: built jar did not load production content cleanly without verification classes" >&2
tail -100 "$log" >&2 || true
exit 1
