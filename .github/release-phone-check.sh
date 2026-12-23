#!/bin/sh
# Runs on the emulator host. See release-phone-check.yml.
P=com.clipverse.app
bad=0
say() { echo "CHECK $*"; }
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity|ResumedActivity" | tr -d '\r'; }
shot() { adb exec-out screencap -p > "shot_$1.png"; ls -l "shot_$1.png"; }

adb install -r -g app-release.apk || exit 1
say "version: $(adb shell dumpsys package $P | grep -m1 versionName | tr -d '\r') $(adb shell dumpsys package $P | grep -m1 versionCode | tr -d '\r')"
adb logcat -c

# 1) App Links: does Android itself confirm that v.clipverse.click belongs to this app?
for i in 1 2 3 4 5 6 7 8 9 10; do
  adb shell pm verify-app-links --re-verify $P >/dev/null 2>&1
  sleep 6
  adb shell pm get-app-links $P | tr -d '\r' > links.txt
  grep -q "v.clipverse.click: verified" links.txt && break
done
cat links.txt
if grep -q "v.clipverse.click: verified" links.txt; then say "app links: VERIFIED"; else say "app links: NOT verified"; bad=1; fi

# 2) a normal start
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 20; say "normal start -> $(front)"; shot 1_home

# 3) a share link while the app is closed
adb shell am force-stop $P; sleep 2
adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d "https://v.clipverse.click/s/D8cDLT2m3naWvpSZnQSW"
sleep 25; say "link, app closed -> $(front)"; shot 2_link_closed
front | grep -q "$P" || bad=1

# 4) another share link while the app is open
adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d "https://v.clipverse.click/s/tvFJsDHAp7KfN6gufRwg"
sleep 15; say "link, app open -> $(front)"; shot 3_link_open
front | grep -q "$P" || bad=1

# 5) a profile link
adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d "https://v.clipverse.click/u/rWMk4MDGGOM9xVlqIK9a291jfDU2/profile"
sleep 15; say "profile link -> $(front)"; shot 4_profile

# 6) crashes?
adb logcat -d > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
exit $bad
