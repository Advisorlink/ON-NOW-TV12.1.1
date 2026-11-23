#!/usr/bin/env bash
# ON NOW TV V2 (same screens as Reborn Play, V2 server + branding). Reborn Play's own project is never modified.
set -u
LOG=/tmp/v2_build.log
exec >"$LOG" 2>&1
echo "== start $(date)"
VC=${VC:-1}
VN=${VN:-1.0.0}
[ -x /opt/native-tools/aapt2 ] && [ -d /android-sdk/platforms ] || bash /app/scripts/setup-vesper-build-env.sh
mkdir -p /android-sdk/licenses
printf '\n24333f8a63b6825ea9c5514f83c2829b004d1fee\n' > /android-sdk/licenses/android-sdk-license
ls /tmp/vesper-gradle-cache/gradle.properties || bash /app/scripts/setup-vesper-build-env.sh
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache
python3 /app/android/onnow-v2/gen.py /tmp/v2gen || { echo "V2 GEN FAILED"; echo "== done $(date)"; exit 1; }
[ -f /app/android/onnow-one/local.properties ] && cp /app/android/onnow-one/local.properties /tmp/v2gen/onnow-one/
DL_BASE=$(grep '^REACT_APP_BACKEND_URL=' /app/frontend/.env | cut -d= -f2- | tr -d '\r')
cd /tmp/v2gen/onnow-one && ./gradlew :app:assembleRelease -q -PtestLogin="" -PversionCode="$VC" -PversionName="$VN" -PdlBase="$DL_BASE" && echo "V2 BUILD OK" || { echo "V2 BUILD FAILED"; echo "== done $(date)"; exit 1; }
KS=/app/android/vesper-tv/app/onnowtv-stable-debug.keystore
OUT=/app/android/onnow-v2/test-artifacts; mkdir -p "$OUT"; rm -f "$OUT"/*.apk
APK=$(ls -t /tmp/v2-build/app/outputs/apk/release/*.apk | head -1)
DEST="$OUT/onnow-tv-v2-$VN-$VC.apk"; cp "$APK" "$DEST"
apksigner sign --ks "$KS" --ks-pass pass:onnowtv-debug --ks-key-alias onnowtv-debug --key-pass pass:onnowtv-debug \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false "$DEST" && echo "V2 COPIED $DEST"
echo "== done $(date)"
