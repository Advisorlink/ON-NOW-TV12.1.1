#!/usr/bin/env bash
# ON NOW Movies (native, Tunes design). Usage: VC=1 VN=1.0.0 bash /app/memory/scripts/movies_build.sh
set -u
LOG=/root/logs/movies_build.log
exec >"$LOG" 2>&1
echo "== start $(date)"
VC=${VC:-1}; VN=${VN:-1.0.0}
[ -x /opt/native-tools/aapt2 ] && [ -d /android-sdk/platforms ] || bash /app/scripts/setup-vesper-build-env.sh
ls /tmp/vesper-gradle-cache/gradle.properties || bash /app/scripts/setup-vesper-build-env.sh
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache ANDROID_HOME=/android-sdk
/app/android/vesper-tv/gradlew -p /app/android/onnow-movies :app:assembleRelease -q -PversionCode="$VC" -PversionName="$VN" && echo "MOVIES BUILD OK" || { echo "MOVIES BUILD FAILED"; exit 1; }
APK=$(ls -t /tmp/movies-build/app/outputs/apk/release/*.apk 2>/dev/null | head -1)
OUT=/app/android/onnow-movies/test-artifacts; mkdir -p "$OUT"; rm -f "$OUT"/*.apk "$OUT"/*.idsig
DEST="$OUT/onnow-movies-$VN-$VC.apk"; cp "$APK" "$DEST"
apksigner sign --ks /app/android/vesper-tv/app/onnowtv-stable-debug.keystore --ks-pass pass:onnowtv-debug --ks-key-alias onnowtv-debug --key-pass pass:onnowtv-debug --v1-signing-enabled true --v2-signing-enabled true "$DEST" && rm -f "$DEST.idsig" && echo "MOVIES COPIED $DEST"
echo "== done $(date)"
