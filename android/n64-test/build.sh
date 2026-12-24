#!/usr/bin/env bash
# N64 test app for the boxes. Usage: VC=1 VN=0.1.0 bash build.sh
exec >/root/logs/n64test_build.log 2>&1
VC=${VC:-1}; VN=${VN:-0.1.0}
[ -x /opt/native-tools/aapt2 ] && [ -d /android-sdk/platforms ] && [ -f /tmp/vesper-gradle-cache/gradle.properties ] || bash /app/scripts/setup-vesper-build-env.sh
export GRADLE_USER_HOME=/tmp/vesper-gradle-cache ANDROID_HOME=/android-sdk
C=/tmp/n64-cores
for a in armeabi-v7a arm64-v8a; do mkdir -p $C/$a; for c in mupen64plus_next_gles2 parallel_n64; do
  [ -s $C/$a/lib${c}_libretro_android.so ] || { curl -s -o /tmp/c.zip "https://buildbot.libretro.com/nightly/android/latest/$a/${c}_libretro_android.so.zip" && unzip -q -o /tmp/c.zip -d /tmp/cx && mv /tmp/cx/${c}_libretro_android.so $C/$a/lib${c}_libretro_android.so; }
done; cp -n /app/android/gamesnight/app/src/main/jniLibs/$a/libmupen64plus_next_gles3_libretro_android.so $C/$a/; done
cd /app/android/n64-test; [ -f local.properties ] || cp ../gamesnight/local.properties .
/app/android/vesper-tv/gradlew -p /app/android/n64-test :app:assembleRelease -q -PversionCode=$VC -PversionName=$VN && echo "N64TEST BUILD OK" || { echo "N64TEST BUILD FAILED"; exit 1; }
mkdir -p /tmp/n64-out; D=/tmp/n64-out/onnow-n64-test-$VN-$VC.apk
/android-sdk/build-tools/34.0.0/zipalign -f 4 /tmp/n64test-build/app/outputs/apk/release/app-release.apk $D
apksigner sign --ks /app/android/vesper-tv/app/onnowtv-stable-debug.keystore --ks-pass pass:onnowtv-debug --ks-key-alias onnowtv-debug --key-pass pass:onnowtv-debug --v1-signing-enabled true --v2-signing-enabled true $D && rm -f $D.idsig && apksigner verify $D && echo "SIGNED $D $(stat -c %s $D)"
