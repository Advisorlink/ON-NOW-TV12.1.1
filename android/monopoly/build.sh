#!/usr/bin/env bash
# Monopoly (TV board + phones). Usage: VC=2 VN=1.0.1 bash build.sh
set -u
LOG=/tmp/monopoly_build.log
exec >"$LOG" 2>&1
VC=${VC:-1}; VN=${VN:-1.0.0}
[ -x /opt/native-tools/aapt2 ] && [ -d /android-sdk/platforms ] || bash /app/scripts/setup-vesper-build-env.sh
ls /tmp/vesper-gradle-cache/gradle.properties || bash /app/scripts/setup-vesper-build-env.sh
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache
cd /app/android/monopoly
[ -f local.properties ] || cp /app/android/onnow-one/local.properties . 2>/dev/null
./gradlew :app:testDebugUnitTest :app:assembleRelease -q -PversionCode="$VC" -PversionName="$VN" && echo "MONOPOLY BUILD OK" || { echo "MONOPOLY BUILD FAILED"; exit 1; }
KS=/app/android/vesper-tv/app/onnowtv-stable-debug.keystore
OUT=/app/android/monopoly/test-artifacts; mkdir -p "$OUT"; rm -f "$OUT"/*.apk
DEST="$OUT/onnow-monopoly-$VN-$VC.apk"
/android-sdk/build-tools/34.0.0/zipalign -f 4 /tmp/monopoly-build/app/outputs/apk/release/app-release.apk "$DEST"
apksigner sign --ks "$KS" --ks-pass pass:onnowtv-debug --ks-key-alias onnowtv-debug --key-pass pass:onnowtv-debug --v1-signing-enabled true --v2-signing-enabled true "$DEST" && echo "MONOPOLY COPIED $DEST"
