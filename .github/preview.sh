#!/bin/bash
# 在模擬器上把小工具畫成圖片
P=com.yuchun1108.cwaweather
mkdir -p preview
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w $P.test/androidx.test.runner.AndroidJUnitRunner > preview/log.txt 2>&1
for f in $(adb shell run-as $P ls files/shots | tr -d '\r'); do adb exec-out run-as $P cat files/shots/$f > preview/$f; done
adb shell am start -W -n $P/.ui.MainActivity
sleep 8
adb exec-out screencap -p > preview/app.png
adb logcat -d -s AndroidRuntime:E | tail -40 > preview/crash.txt
ls preview | wc -l
