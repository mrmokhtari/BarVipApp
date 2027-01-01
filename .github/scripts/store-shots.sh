#!/usr/bin/env bash
# تصویرهای صفحهٔ بازار از نسخهٔ نمایشی؛ داخل android-emulator-runner اجرا می‌شود.
set -x
PKG=ir.ebjame.barvip.demo.debug
adb wait-for-device
adb install -r -g app/build/outputs/apk/demo/debug/app-demo-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/demo/debug/app-demo-debug-androidTest.apk
adb shell settings put secure location_mode 3
# موقعیت تهران، مدام (تا LocationManager همیشه fix تازه داشته باشد)
( for i in $(seq 1 300); do adb emu geo fix 51.389 35.689 >/dev/null 2>&1; sleep 2; done ) &
GEO=$!
sleep 4
adb shell am instrument -w -e class ir.ebjame.barvip.shots.StoreShots \
  "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tee instrument.txt
mkdir -p shots
adb pull "/sdcard/Android/data/$PKG/files/shots/." shots/ || true
adb logcat -d -s StoreShots AndroidRuntime TestRunner > shots/log.txt || true
cp instrument.txt shots/ || true
kill $GEO 2>/dev/null || true
ls -la shots
exit 0
