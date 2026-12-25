#!/bin/bash
# Installs the real APK in an emulator and uses it: practice picture, automatic tools, a shoot arriving over the network, takes, and results going back.
set -u
mkdir -p shots; pip install --quiet websocket-client numpy opencv-python-headless
adb shell dumpsys package com.google.android.webview | grep versionName
adb install -r out/*.apk || exit 1
P=com.eigervisuals.monitor
adb shell pm grant $P android.permission.CAMERA; adb shell pm grant $P android.permission.RECORD_AUDIO
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global hide_error_dialogs 1; adb shell settings put secure show_first_crash_dialog 0; cp out/*.apk shots/build.apk
adb shell wm size 540x1200; adb shell wm density 210      # a quarter of the pixels: there is no graphics chip here
sleep 40; adb devices; adb shell getprop sys.boot_completed      # let the emulator settle
adb logcat -c; (adb logcat -v time > shots/logcat.txt &)
timeout -k 10 1500 python3 -u tools/test/on_device.py 2>&1 | tee shots/result.txt; R=${PIPESTATUS[0]}
timeout 60 adb logcat -d -v brief | grep -E "Eiger|AndroidRuntime|FATAL|DEBUG  *:|chromium.*(Error|error)" | tail -120 > shots/errors.txt
[ $R = 0 ] || tail -60 shots/errors.txt
tail -c 300000 shots/logcat.txt | grep -iE 'eiger|chromium|WebView|cr_|ActivityTaskManager' | tail -300 > shots/log.txt; rm -f shots/logcat.txt
exit $R
