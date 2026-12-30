#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
GRADLE_BIN="$REPO_DIR/gradlew"

echo "==> Running static hygiene checks..."
SRC_DIR="$REPO_DIR/app/src/main/java"
if grep -rn "GlobalScope" "$SRC_DIR"; then
  echo "ERROR: GlobalScope is forbidden; use a lifecycle/dialog-bound CoroutineScope." >&2
  exit 1
fi
if grep -rn --include="*.kt" "org\.json\." "$SRC_DIR"; then
  echo "ERROR: Use reflection-free Gson (JsonParser/JsonObject) instead of org.json in Kotlin files." >&2
  exit 1
fi
if grep -rn "PrefUtil\." "$SRC_DIR" \
  | grep -v "AppPreferences\.kt:" \
  | grep -v "AppState\.kt:" \
  | grep -v "NetworkManager\.java:"; then
  echo "ERROR: Route preferences through AppPreferences instead of calling PrefUtil directly." >&2
  exit 1
fi
if grep -rn "\.printStackTrace()" "$SRC_DIR"; then
  echo "ERROR: Route exceptions through AppLog.w/e instead of bare printStackTrace()." >&2
  exit 1
fi

echo "==> Running unit tests and Release R8 build..."
bash "$GRADLE_BIN" -p "$REPO_DIR" testDebugUnitTest lintDebug assembleRelease "$@"

APK_PATH="$REPO_DIR/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$REPO_DIR/signing/keystore.properties" ]]; then
  APK_PATH="$REPO_DIR/app/build/outputs/apk/release/app-release-unsigned.apk"
fi
if [[ -f "$APK_PATH" ]]; then
  APK_BYTES="$(wc -c < "$APK_PATH" | tr -d '[:space:]')"
  APK_MB="$(awk -v bytes="$APK_BYTES" 'BEGIN { printf "%.2f", bytes / 1048576 }')"
  echo "==> Verification passed. Release APK: $APK_PATH (${APK_BYTES} bytes / ${APK_MB} MB)"
else
  echo "==> Verification passed, but release APK not found at $APK_PATH" >&2
  exit 1
fi
