#!/bin/sh
# "Add sound" on an emulator: the chosen part of a song, videos with a song, the camera with a song, the page
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
adb shell am instrument -w -e class com.clipverse.app.SoundPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | sed 's/^[0-9-]* [0-9:.]* *[0-9]* *[0-9]* I /CHECK /' | cut -c1-900
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
adb exec-out run-as $P tar c -C files glam-check > sound_check_$API.tar; ls -l sound_check_$API.tar
sed 's/^/CHECK /' inst.txt | grep -vE "CHECK *$|INSTRUMENTATION" | head -60
grep -q "^OK (" inst.txt || exit 1
