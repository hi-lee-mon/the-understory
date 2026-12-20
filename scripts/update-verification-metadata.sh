#!/usr/bin/env bash
# Gradle dependency verification metadata を現在の依存解決から再生成する。
# 依存更新PRでは Dependabot の変更を受けた後にこの script を実行し、差分をレビューする。
set -euo pipefail
cd "$(dirname "$0")/../mod"
if [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
fi
# 使い回したGRADLE_USER_HOMEだと、失敗時にcacheへ入ったpom/moduleを再downloadせず、
# write-verification-metadataへsha256が載らないことがある。毎回新しいhomeで解決する。
metadata_gradle_home="$(mktemp -d "${TMPDIR:-/tmp}/understory-verification-gradle-home.XXXXXX")"
cleanup() {
  rm -rf -- "$metadata_gradle_home"
}
trap cleanup EXIT
export GRADLE_USER_HOME="$metadata_gradle_home"
# --rerun-tasks でGradle task cache済み成果物の再利用を防ぎ、--no-daemonで一時homeを掴むprocessを残さない。
./gradlew clean build --rerun-tasks --write-verification-metadata sha256 --console=plain --no-daemon
