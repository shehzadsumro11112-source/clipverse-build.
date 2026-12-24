#!/bin/sh
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
adb shell am instrument -w -e class com.clipverse.app.GlamPhoneTest,com.clipverse.app.HerPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | cut -c1-260
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
grep -iE "glam camera failed|camera bind failed|voice failed" all.log | head
adb exec-out run-as $P tar c -C files glam-check > glam_check_$API.tar; ls -l glam_check_$API.tar
grep -q "^OK (" inst.txt || exit 1
