#!/bin/bash
# Installs the real APK in an emulator and uses it: practice picture, automatic tools, a shoot arriving over the network, takes, and results going back.
set -u
mkdir -p shots; pip install --quiet playwright numpy opencv-python-headless
adb install -r out/*.apk || exit 1
P=com.eigervisuals.monitor
adb shell pm grant $P android.permission.CAMERA; adb shell pm grant $P android.permission.RECORD_AUDIO
adb logcat -c; (adb logcat -v time > shots/logcat.txt &)
python3 tools/test/on_device.py; R=$?
adb logcat -d -v brief | grep -E "Eiger|AndroidRuntime|FATAL|DEBUG  *:|chromium.*(Error|error)" | tail -120 > shots/errors.txt
[ $R = 0 ] || tail -60 shots/errors.txt
rm -f shots/logcat.txt
exit $R
