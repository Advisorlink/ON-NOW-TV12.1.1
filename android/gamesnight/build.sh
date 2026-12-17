#!/usr/bin/env bash
# ON NOW TV Games Night (home screen + room). Usage: VC=2 VN=1.0.1 bash build.sh
set -u
LOG=/root/logs/gamesnight_build.log
exec >"$LOG" 2>&1
VC=${VC:-1}; VN=${VN:-1.0.0}
[ -x /opt/native-tools/aapt2 ] && [ -d /android-sdk/platforms ] || bash /app/scripts/setup-vesper-build-env.sh
ls /tmp/vesper-gradle-cache/gradle.properties || bash /app/scripts/setup-vesper-build-env.sh
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache
cd /app/android/gamesnight
rm -rf /tmp/gamesnight-build  # an incremental build after a good one fails to compile the tests
[ -f local.properties ] || cp /app/android/onnow-one/local.properties . 2>/dev/null
# The TV preview pictures (ShotTest) draw with Java2D, which the Android test classpath lacks: lend it the JDK's own desktop classes.
[ -f /tmp/java-desktop.jar ] || { JH=$(dirname "$(dirname "$(readlink -f "$(which java)")")"); rm -rf /tmp/jdkdesk; "$JH/bin/jimage" extract --dir /tmp/jdkdesk --include 'regex:/java.desktop/(java/awt|javax/imageio)/.*' "$JH/lib/modules" && (cd /tmp/jdkdesk/java.desktop && "$JH/bin/jar" cf /tmp/java-desktop.jar java javax); }
python3 tools/merge.py || { echo "GAMESNIGHT MERGE FAILED"; exit 1; }
./gradlew :app:testDebugUnitTest :app:assembleRelease -q -PversionCode="$VC" -PversionName="$VN" && echo "GAMESNIGHT BUILD OK" || { echo "GAMESNIGHT BUILD FAILED"; exit 1; }
KS=/app/android/vesper-tv/app/onnowtv-stable-debug.keystore
OUT=/app/android/gamesnight/test-artifacts; mkdir -p "$OUT"; rm -f "$OUT"/*.apk
DEST="$OUT/onnow-gamesnight-$VN-$VC.apk"
/android-sdk/build-tools/34.0.0/zipalign -f 4 /tmp/gamesnight-build/app/outputs/apk/release/app-release.apk "$DEST"
apksigner sign --ks "$KS" --ks-pass pass:onnowtv-debug --ks-key-alias onnowtv-debug --key-pass pass:onnowtv-debug --v1-signing-enabled true --v2-signing-enabled true "$DEST" && echo "GAMESNIGHT COPIED $DEST"
