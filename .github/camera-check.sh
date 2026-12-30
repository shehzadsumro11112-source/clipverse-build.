#!/bin/sh
# runs only the phone tests that are named in .github/camera-tests.txt
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton; sleep 6
adb logcat -G 8M; adb logcat -c
adb shell am instrument -w -e class "$(tr -d '\n' < .github/camera-tests.txt)" $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | cut -c1-260
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
grep -iE "glam camera failed|camera bind failed" all.log | head
adb exec-out run-as $P tar c -C files glam-check > camera_check_$API.tar; ls -l camera_check_$API.tar
grep -q "^OK (" inst.txt || exit 1
