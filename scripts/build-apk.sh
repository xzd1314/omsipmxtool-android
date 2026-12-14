#!/usr/bin/env bash
# Build the APK outside Android Studio.
# Requires: JDK 17+ and an Android SDK with platform 36 + build-tools 36.
set -euo pipefail
cd "$(dirname "$0")/.."

# ---- local toolchain paths (override with env vars if yours differ) ----
export JAVA_HOME="${JAVA_HOME:-$HOME/.buildtools/jdk-17}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
GRADLE_BIN="${GRADLE_BIN:-$HOME/.gradle/wrapper/dists/gradle-8.14.3-bin/40dfek2kz346l18gf9ltjsnyd/gradle-8.14.3/bin/gradle}"

if [ ! -d "$ANDROID_SDK_ROOT/platforms/android-36" ]; then
  echo "缺少 Android SDK platform 36：$ANDROID_SDK_ROOT" >&2
  exit 1
fi

"$GRADLE_BIN" --no-daemon --console=plain \
  -Dorg.gradle.jvmargs="-Xmx1400m -Dfile.encoding=UTF-8" \
  -Pkotlin.compiler.execution.strategy=in-process \
  "${@:-:app:assembleDebug}"