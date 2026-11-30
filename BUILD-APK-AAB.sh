#!/bin/bash
# Same as BUILD-APK-AAB.bat for Linux/Mac. Needs Android SDK (ANDROID_HOME) + JDK 17.
cd "$(dirname "$0")"
[ -f app/google-services.json ] || { echo "ERROR: app/google-services.json missing"; exit 1; }
[ -f gradlew ] || gradle wrapper --gradle-version 8.11.1 || exit 1
chmod +x gradlew
./gradlew assembleDebug && ./gradlew bundleRelease || exit 1
echo "APK: app/build/outputs/apk/debug/app-debug.apk"
echo "AAB (unsigned): app/build/outputs/bundle/release/app-release.aab"
