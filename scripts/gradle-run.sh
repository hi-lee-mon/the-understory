#!/usr/bin/env bash
# The Understory ビルド/実行の共通ラッパー——JAVA_HOME 前置を保証する
# 使い方: scripts/gradle-run.sh <gradlewタスク> [追加引数...]
#   例: scripts/gradle-run.sh build
#   例: VERIFY=h05 scripts/gradle-run.sh runServer   （検証ハーネス有効化つき）
#   runServer のワールド隔離: scripts/gradle-run.sh runServer -PunderstoryRunDir=run-regression/vs28
set -euo pipefail
cd "$(dirname "$0")/../mod"
# JAVA_HOME の解決順: Linux CI固定パス > 既存の有効なJAVA_HOME > mise > macOS java_home。
# Linux CIでは従来どおり固定パスを優先し、macOSではmiseまたはjava_homeで検出する。
if [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
elif [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME%/}/bin/java" ]; then
  if [ -x "$HOME/.local/share/mise/installs/java/latest/bin/java" ]; then
    export JAVA_HOME="$HOME/.local/share/mise/installs/java/latest"
  elif [ -x /usr/libexec/java_home ]; then
    detected="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    if [ -n "$detected" ]; then
      export JAVA_HOME="$detected"
    fi
  fi
fi
if [ -n "${VERIFY:-}" ]; then
  export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dunderstory.verifySuite=${VERIFY} -Dunderstory.${VERIFY}verify=true"
fi
exec ./gradlew "$@" --console=plain
