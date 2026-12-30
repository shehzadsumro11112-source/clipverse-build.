#!/bin/sh
# Search, messages, followers, For You and "Save video" on an emulator, against Google's emulators of the login and the database (nothing real is touched)
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
adb shell am instrument -w -e class com.clipverse.app.SocialPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | sed 's/^[0-9-]* [0-9:.]* *[0-9]* *[0-9]* I //' | cut -c1-900
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
grep -E "VideoSaver|TransformerInternal|ExportException|PERMISSION_DENIED" all.log | cut -c1-260 | head -30
adb exec-out run-as $P tar c -C files glam-check > social_check_$API.tar; ls -l social_check_$API.tar
tail -12 emulators.log
grep -q "^OK (" inst.txt || exit 1
