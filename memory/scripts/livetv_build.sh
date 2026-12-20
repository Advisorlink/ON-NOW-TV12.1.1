#!/usr/bin/env bash
set -u
LOG=/root/logs/lt_build.log
exec >"$LOG" 2>&1
echo "== start $(date)"
[ -d /android-sdk/platforms ] || bash /app/scripts/setup-vesper-build-env.sh
mkdir -p /android-sdk/licenses
printf '\n24333f8a63b6825ea9c5514f83c2829b004d1fee\n' > /android-sdk/licenses/android-sdk-license
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache
rm -f /app/android/onnowtv-livetv/test-artifacts/*.apk; rm -rf /tmp/ltbuild2 && mkdir -p /tmp/ltbuild2
tar -C /app/android --exclude=build --exclude=.gradle -cf - onnowtv-livetv | tar -xf - -C /tmp/ltbuild2
D=/tmp/ltbuild2/onnowtv-livetv
install -m755 /app/android/vesper-tv/gradlew $D/gradlew; mkdir -p $D/gradle; cp -r /app/android/vesper-tv/gradle/wrapper $D/gradle/
K=/app/android/onnowtv-launcher/app/onnow-launcher-debug.keystore
cd $D && ./gradlew assembleRelease -q -PversionCode=${VC} -PversionName=${VN} \
  -PRELEASE_STORE_FILE=$K -PRELEASE_STORE_PASSWORD=onnow-launcher-debug -PRELEASE_KEY_ALIAS=onnow-launcher-debug -PRELEASE_KEY_PASSWORD=onnow-launcher-debug && echo "LT BUILD OK"
cp $D/app/build/outputs/apk/release/app-release.apk /app/android/onnowtv-livetv/test-artifacts/onnowtv-livetv-${VN}-${VC}.apk && echo "LT COPIED"
# The phone download page (frontend/public/get-livetv.html) serves this copy.
APK=/app/android/onnowtv-livetv/test-artifacts/onnowtv-livetv-${VN}-${VC}.apk
if [ -f "$APK" ]; then ln -f "$APK" /app/frontend/public/downloads/ON-NOW-Live-TV.apk && python3 -c "import os,json,sys; json.dump({'version': sys.argv[1], 'size': os.path.getsize(sys.argv[2])}, open('/app/frontend/public/downloads/livetv.json','w'))" "$VN" "$APK" && echo "LT WEB COPY OK"; fi
echo "== done $(date)"
