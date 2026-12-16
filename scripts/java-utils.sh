# Java 21 の解決共通部品。sourceして使うこと。直接実行しない。

understory_resolve_java_home() {
  # JAVA_HOME の解決順: Linux CI固定パス > 既存の有効なJAVA_HOME > mise > macOS java_home。
  if [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
    export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
  elif [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME%/}/bin/java" ]; then
    if [ -x "$HOME/.local/share/mise/installs/java/latest/bin/java" ]; then
      export JAVA_HOME="$HOME/.local/share/mise/installs/java/latest"
    elif [ -x /usr/libexec/java_home ]; then
      local detected
      detected="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
      if [ -n "$detected" ]; then
        export JAVA_HOME="$detected"
      fi
    fi
  fi
}
