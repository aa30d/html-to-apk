#!/usr/bin/env bash
set -euo pipefail
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$RUNNER_TEMP/android-sdk}}"
manager="$(command -v sdkmanager || true)"
if [ -z "$manager" ]; then
  for candidate in "$sdk/cmdline-tools/latest/bin/sdkmanager" "$sdk"/cmdline-tools/*/bin/sdkmanager "$sdk/tools/bin/sdkmanager"; do
    if [ -x "$candidate" ]; then manager="$candidate"; break; fi
  done
fi
if [ -z "$manager" ]; then
  echo "Installing Android command-line tools into $sdk"
  tools="$(mktemp -d)"
  trap 'rm -rf "$tools"' EXIT
  curl --fail --location --retry 3 \
    https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip \
    --output "$tools/tools.zip"
  unzip -q "$tools/tools.zip" -d "$tools"
  mkdir -p "$sdk/cmdline-tools"
  mv "$tools/cmdline-tools" "$sdk/cmdline-tools/latest"
  manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
fi
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
export PATH="$(dirname "$manager"):$sdk/platform-tools:$sdk/emulator:$PATH"
printf 'ANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' "$sdk" "$sdk" >> "$GITHUB_ENV"
printf '%s\n%s\n%s\n' "$(dirname "$manager")" "$sdk/platform-tools" "$sdk/emulator" >> "$GITHUB_PATH"
echo "Using Android SDK: $sdk"
"$manager" --sdk_root="$sdk" --licenses < <(yes) > /dev/null
"$manager" --sdk_root="$sdk" "platforms;android-35" "build-tools;35.0.0" "platform-tools"
