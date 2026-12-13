#!/usr/bin/env bash
# The Understory ビルド/実行の共通ラッパー——JAVA_HOME 前置を保証する
# 使い方: scripts/gradle-run.sh <gradlewタスク> [追加引数...]
#   例: scripts/gradle-run.sh build
#   例: VERIFY=h05 scripts/gradle-run.sh runServer   （検証ハーネス有効化つき）
#   runServer のワールド隔離: scripts/gradle-run.sh runServer -PunderstoryRunDir=run-regression/vs28
set -euo pipefail
cd "$(dirname "$0")/../mod"
if [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
fi
if [ -n "${VERIFY:-}" ]; then
  export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.verifySuite=${VERIFY} -Dunderstory.${VERIFY}verify=true"
fi
exec ./gradlew "$@" --console=plain
