#!/bin/sh
# Joining from the heart to the member card on an emulator, against Google's emulators of the login and the database (nothing real is touched)
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
curl -s -o /dev/null -w "database emulator: %{http_code}\n" http://127.0.0.1:8080/; curl -s http://127.0.0.1:9099/ | head -c 200; echo
adb shell am instrument -w -e class com.clipverse.app.JoinPhoneTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep GLAMCHECK all.log | sed 's/^[0-9-]* [0-9:.]* *[0-9]* *[0-9]* I //' | cut -c1-900
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
grep -E " W (Join|FeedAds|ExportAd)| E (Join)" all.log | cut -c1-200 | head -10
adb exec-out run-as $P tar c -C files glam-check > join_check.tar; ls -l join_check.tar
tail -20 emulators.log
grep -q "^OK (" inst.txt || exit 1
