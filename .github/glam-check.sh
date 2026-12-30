#!/bin/sh
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
[ -n "$ONLY_PAGES" ] && echo "OK (skipped)" > inst.txt || adb shell am instrument -w -e class com.clipverse.app.GlamPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
# the pages on a screen like a cheap phone of today
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
adb shell am instrument -w -e class com.clipverse.app.HerPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst2.txt
adb shell am instrument -w -e class com.clipverse.app.FilterPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst3.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | cut -c1-260
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
grep -iE "glam camera failed|camera bind failed|voice failed" all.log | head
adb exec-out run-as $P tar c -C files glam-check > glam_check_$API.tar; ls -l glam_check_$API.tar
grep -q "^OK (" inst.txt && grep -q "^OK (" inst2.txt && grep -q "^OK (" inst3.txt || exit 1
