#!/usr/bin/env bash
# 本沙箱环境的 Gradle 启动脚本：注入 JDK / SDK / 本地代理（仅开发用）。
#
# 说明：本机 JVM 直连被网络策略拦截，Gradle 需要经由 tools/devproxy.py；
# 同时优先使用已解压的 Gradle 发行版，避免 wrapper 反复下载。
set -euo pipefail

export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/jdk-17.0.2.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_OPTS="${GRADLE_OPTS:-} -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=8899 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=8899 -Dhttp.nonProxyHosts=localhost|127.0.0.1"

cd "$(dirname "$0")/../android"

GRADLE_BIN="${GRADLE_BIN:-}"
if [[ -z "$GRADLE_BIN" ]]; then
  GRADLE_BIN="$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-8.9-bin/*/gradle-8.9/bin/gradle 2>/dev/null | head -1 || true)"
fi
if [[ -n "$GRADLE_BIN" && -x "$GRADLE_BIN" ]]; then
  exec "$GRADLE_BIN" "$@"
fi
exec ./gradlew "$@"
