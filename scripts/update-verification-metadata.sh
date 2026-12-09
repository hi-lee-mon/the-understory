#!/usr/bin/env bash
# Gradle dependency verification metadata を現在の依存解決から再生成する。
# 依存更新PRでは Dependabot の変更を受けた後にこの script を実行し、差分をレビューする。
set -euo pipefail
cd "$(dirname "$0")/../mod"
if [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
fi
# --rerun-tasks で、キャッシュ済み成果物の再利用で依存解決が省略されるのを防ぐ。
exec ./gradlew clean build --rerun-tasks --write-verification-metadata sha256 --console=plain
