#!/bin/sh
# Admin Panel and the question about ads in Europe on an emulator (nothing real is touched)
P=com.clipverse.app; T=com.clipverse.app.AdminPhoneTest
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M; adb logcat -c
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
: > inst.txt
for t in pakistan europe admin; do adb shell am force-stop $P; adb shell am instrument -w -e class $T#$t $P.test/androidx.test.runner.AndroidJUnitRunner | tee -a inst.txt; done
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep -E "GLAMCHECK|AdConsent|FeedAds|UserMessagingPlatform" all.log | sed 's/^[0-9-]* [0-9:.]* *[0-9]* *[0-9]* //' | cut -c1-500 | head -90
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
echo "---- why a process ended"; adb logcat -b crash -d | tail -60 | cut -c1-220; adb shell dumpsys activity exit-info $P 2>/dev/null | grep -E "reason=|description=|timestamp=" | head -24; grep -E "Process $P.*(died|exited)|Killing .*$P|lowmemorykiller|Fatal signal|am_proc_died|Force stopping $P" all.log | cut -c1-220 | tail -25
adb exec-out run-as $P tar c -C files glam-check > admin_check_$API.tar; ls -l admin_check_$API.tar
tail -12 emulators.log; tail -12 admin-server.log
[ "$(grep -c '^OK (' inst.txt)" = 3 ] || exit 1
