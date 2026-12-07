#!/usr/bin/env bash
# Build GameSpace.apk, then pack the Magisk/KernelSU module zip.
# Needs: JDK 17 and the Android SDK (ANDROID_HOME) on the machine you run it on.
set -euo pipefail
cd "$(dirname "$0")"

./app-project/gradlew -p app-project assembleRelease

APK=app-project/app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || { echo "APK not found: $APK"; exit 1; }

mkdir -p module/system/priv-app/GameSpace
cp "$APK" module/system/priv-app/GameSpace/GameSpace.apk

OUT="$PWD/GameSpace-v2.0.zip"
rm -f "$OUT"
(cd module && zip -r9 "$OUT" . -x '*.DS_Store')
echo "Module ready: $OUT"
