#!/bin/sh
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
# a screen like a cheap phone of today
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
adb shell am instrument -w -e class com.clipverse.app.PlayPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | cut -c1-400
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
grep -iE "HandFinder|PlayRecorder|play camera|catch it:|one roof|living shadow|W Catch" all.log | cut -c1-300 | head -30
adb exec-out run-as $P tar c -C files glam-check > play_check_$API.tar; ls -l play_check_$API.tar
grep -q "^OK (" inst.txt || exit 1
