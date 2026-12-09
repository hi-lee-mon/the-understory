#!/usr/bin/env bash
# Gradle dependency verification metadata を現在の依存解決から再生成する。
# 依存更新PRでは Dependabot の変更を受けた後にこの script を実行し、差分をレビューする。
set -euo pipefail
cd "$(dirname "$0")/../mod"
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
exec ./gradlew build --write-verification-metadata sha256 --console=plain
