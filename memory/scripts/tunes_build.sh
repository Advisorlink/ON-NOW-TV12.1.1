#!/usr/bin/env bash
# ON NOW Tunes (native). Usage: VC=300 VN=3.0.0 bash /root/tunes_build.sh [gradle tasks]
set -u
LOG=/tmp/tunes_build.log
exec >"$LOG" 2>&1
echo "== start $(date)"
VC=${VC:-300}; VN=${VN:-3.0.0}
[ -x /opt/native-tools/aapt2 ] && [ -d /android-sdk/platforms ] || bash /app/scripts/setup-vesper-build-env.sh
ls /tmp/vesper-gradle-cache/gradle.properties || bash /app/scripts/setup-vesper-build-env.sh
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache ANDROID_HOME=/android-sdk
TASKS=${*:-:app:testDebugUnitTest :app:assembleRelease}
/app/android/vesper-tv/gradlew -p /app/android/onnow-tunes $TASKS -q -PversionCode="$VC" -PversionName="$VN" && echo "TUNES BUILD OK" || { echo "TUNES BUILD FAILED"; exit 1; }
APK=$(ls -t /tmp/tunes-build/app/outputs/apk/release/*.apk 2>/dev/null | head -1)
if [ -n "$APK" ] && echo "$TASKS" | grep -q assembleRelease; then
  OUT=/app/android/onnow-tunes/test-artifacts; mkdir -p "$OUT"; rm -f "$OUT"/*.apk "$OUT"/*.idsig
  DEST="$OUT/onnow-tunes-$VN-$VC.apk"; cp "$APK" "$DEST"
  apksigner sign --ks /app/android/vesper-tv/app/onnowtv-stable-debug.keystore --ks-pass pass:onnowtv-debug --ks-key-alias onnowtv-debug --key-pass pass:onnowtv-debug --v1-signing-enabled true --v2-signing-enabled true "$DEST" && rm -f "$DEST.idsig" && echo "TUNES COPIED $DEST"
fi
# The public download page (frontend/public/get-tunes.html) hands out this copy.
N=$(ls -t /app/android/onnow-tunes/test-artifacts/*.apk 2>/dev/null | head -1); [ -n "$N" ] && cp "$N" /app/frontend/public/downloads/ON-NOW-Tunes.apk && echo "{\"version\":\"${VN:-}\",\"size\":$(stat -c %s "$N")}" > /app/frontend/public/downloads/tunes.json
echo "== done $(date)"
