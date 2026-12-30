#!/bin/sh
P=com.clipverse.app
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -c
adb shell am instrument -w -e class com.clipverse.app.WishVideoTest $P.test/androidx.test.runner.AndroidJUnitRunner | tee inst.txt
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
echo "---- what the test says"; grep WISHCHECK all.log | cut -c1-200
echo "---- crashes"; grep -A30 "FATAL EXCEPTION" all.log | head -60
adb exec-out run-as $P tar c -C files wish-check > wish_check_$API.tar; ls -l wish_check_$API.tar
grep -E "WishExporter|WishViewModel|ExportAd|FeedAds" all.log | head -40
grep -q "^OK (" inst.txt || exit 1
