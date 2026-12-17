#!/bin/bash
# 在模擬器上把小工具畫成圖片
P=com.yuchun1108.cwaweather
mkdir -p preview
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell appwidget grantbind --package $P --user 0
adb shell am instrument -w $P.test/androidx.test.runner.AndroidJUnitRunner > preview/log.txt 2>&1
for f in $(adb shell run-as $P ls files/shots | tr -d '\r'); do adb exec-out run-as $P cat files/shots/$f > preview/$f; done
adb shell am start -W -n $P/.ui.MainActivity
sleep 8
adb exec-out screencap -p > preview/app.png
# 退到桌面並放著，確認每 10 分鐘真的有執行
adb shell input keyevent KEYCODE_HOME
adb shell date > preview/schedule.txt
sleep 5
adb shell date >> preview/schedule.txt
adb logcat -d -v time -s WM-WorkerWrapper:I | grep -v beginning >> preview/schedule.txt
adb shell dumpsys jobscheduler $P | grep -E "PERIODIC|Period|latency|JOB #|Required constraints|CONNECTIVITY" | head -30 >> preview/schedule.txt
adb logcat -d -s AndroidRuntime:E | tail -40 > preview/crash.txt
ls preview | wc -l
