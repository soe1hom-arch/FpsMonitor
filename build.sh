#!/usr/bin/env sh
set -eu
if ! command -v gradle >/dev/null 2>&1; then
  echo "Gradle not found. Open this project in Android Studio or install Gradle 8.11.1+." >&2
  exit 127
fi
if [ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]; then
  echo "ANDROID_HOME/ANDROID_SDK_ROOT is not set. Install Android SDK Platform 35." >&2
  exit 2
fi
exec gradle :app:assembleDebug "$@"
