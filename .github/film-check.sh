#!/bin/sh
# Films on an emulator: every test in its own process, so that one crash does not hide the others.
P=com.clipverse.app; bad=0
adb install -r -g "$(find app/build/outputs/apk/debug -name '*.apk' | head -1)" || exit 1
adb install -r -g "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)" || exit 1
adb logcat -G 8M
adb push film3h.mp4 /data/local/tmp/film3h.mp4 >/dev/null
adb shell "run-as $P mkdir -p files; cat /data/local/tmp/film3h.mp4 | run-as $P sh -c 'cat > files/film3h.mp4'"; adb shell rm /data/local/tmp/film3h.mp4; adb shell run-as $P ls -l files
for t in $(grep -o 'fun [a-z]_[a-z_]*' app/src/androidTest/java/com/clipverse/app/FilmPhoneTest.kt | cut -d' ' -f2 | grep -E "^${ONLY:-[a-z]}_"); do
  adb logcat -c
  # once a minute: how much memory the app and the phone's video codecs hold (MB), and what is free
  ( while sleep 60; do echo "MEMORY $API $(adb shell 'for p in com.clipverse.app media.swcodec media.codec; do i=$(pidof $p | cut -d" " -f1); [ -n "$i" ] && echo "$p $(grep -E "VmRSS|VmSwap" /proc/$i/status 2>/dev/null | tr -s " \t" " " | tr "\n" " ")"; done; grep -E "MemAvailable|SwapFree" /proc/meminfo | tr -s " " | tr "\n" " "' | tr '\r\n' '  ')"; done ) & MEM=$!
  timeout 3000 adb shell am instrument -w -e class com.clipverse.app.FilmPhoneTest#$t $P.test/androidx.test.runner.AndroidJUnitRunner > inst.txt
  kill $MEM 2>/dev/null
  adb logcat -d > all.log
  grep FILMTEST all.log | sed 's/^.*FILMTEST *: */CHECK '$API' /' | cut -c1-900
  [ -s inst.txt ] && grep -q "Tests run\|^OK (" inst.txt || { echo "---- it ended without a word"; adb devices; grep -E "lowmemorykiller|lmkd|am_kill|Killing|died|ANR in|signal" all.log | tail -25; }
  if grep -q "^OK (" inst.txt; then echo "CHECK $API ok $t"; else echo "CHECK $API FAILED $t"; bad=1; grep -vE "^ *$|INSTRUMENTATION" inst.txt | head -25 | sed 's/^/CHECK /'; grep -A25 "FATAL EXCEPTION" all.log | head -40; fi
done
adb exec-out run-as $P sh -c 'cd files && tar c film_*.png' > film_check_$API.tar; ls -l film_check_$API.tar
exit $bad
