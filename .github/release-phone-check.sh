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
# "none" = Android has not looked yet (a fresh emulator needs minutes), a number = it looked and did not agree
for i in $(seq 1 40); do
  [ $((i % 5)) = 1 ] && adb shell pm verify-app-links --re-verify $P >/dev/null 2>&1
  sleep 8
  adb shell pm get-app-links $P | tr -d '\r' > links.txt
  grep -q "v.clipverse.click: verified" links.txt && { say "verified after about $((i * 8)) s"; break; }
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

# 6) a wish link: the design opens, a name is written, and THIS build makes the video (the Play build is shrunk, test builds are not)
adb shell am force-stop $P; sleep 2
adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -p $P -d "https://v.clipverse.click/w/neon"
sleep 20; say "wish link -> $(front)"; shot 5_wish
seen() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | tr -d '\r' > u.xml; grep -q "$1" u.xml; }
# the middle of the element with this text, from the screen's own list of elements
mid() { python3 - "$1" <<'PY'
import re, sys
s = open('u.xml', encoding='utf-8', errors='ignore').read()
for n in re.findall(r'<node [^>]*>', s):
    if sys.argv[1] in n:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        print((int(b[1]) + int(b[3])) // 2, (int(b[2]) + int(b[4])) // 2); break
PY
}
seen "Make video" || { say "wish screen: NOT found"; bad=1; }
adb shell input tap $(mid 'class="android.widget.EditText"'); sleep 3
adb shell input text "Hamza"; sleep 4; shot 6_wish_typing
adb shell input keyevent 4; sleep 5
seen "Make video"; adb shell input tap $(mid "Make video"); sleep 4; shot 7_wish_making
ok=0; for i in $(seq 1 30); do sleep 4; if seen "Send on WhatsApp"; then ok=1; break; fi; done
sleep 3; shot 8_wish_done
[ $ok = 1 ] && say "wish video: MADE" || { say "wish video: NOT made"; bad=1; }
adb root >/dev/null 2>&1; sleep 5
F=$(adb shell ls -t /data/data/$P/cache/wish/ 2>/dev/null | tr -d '\r' | head -1)
[ -n "$F" ] && adb pull "/data/data/$P/cache/wish/$F" shot_wish.mp4 && ls -l shot_wish.mp4

# 7) photo effects: a photo from the gallery, a filter on it (THIS shrunk build must find the face and draw), and the video. The face is a drawing.
adb push .github/test-photo.jpg /sdcard/Pictures/test-photo.jpg >/dev/null 2>&1
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1; sleep 4
adb shell am force-stop $P; sleep 2
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
seen 'text="Home"'; adb shell input tap $(mid 'text="Home"'); sleep 8; shot 9_home_cards
size=$(adb shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1); SW=${size%x*}
# the row of cards starts with "Catch It": its height is the height of the whole row
seen 'text="Throw it"'; Y=$(mid 'text="Throw it"'); Y=${Y#* }; [ -n "$Y" ] || Y=$((${size#*x} * 50 / 100))
fx=0; for i in 1 2 3 4 5 6 7 8 9 10; do
  if seen 'Photo effects' && X=$(mid 'Photo effects') && [ -n "$X" ] && [ "${X% *}" -lt $((SW * 7 / 10)) ]; then adb shell input tap $X; fx=1; break; fi
  adb shell input swipe $((SW * 8 / 10)) $Y $((SW * 2 / 10)) $Y 300; sleep 3
done
sleep 8; shot 10_photo_effects
if [ $fx = 1 ] && seen 'Add photos'; then
  adb shell input tap $(mid 'text="Add photos"'); sleep 7; shot 11_picker
  seen 'Photo taken'; adb shell input tap $(mid 'Photo taken'); sleep 3
  seen 'text="Add'; adb shell input tap $(mid 'text="Add'); sleep 6; shot 12_photo_in
  seen 'text="Filter"'; adb shell input tap $(mid 'text="Filter"'); sleep 4
  seen 'Porcelain'; adb shell input tap $(mid 'text="Porcelain"'); sleep 12; shot 13_filter
  seen 'text="Make video"'; adb shell input tap $(mid 'text="Make video"')
  ok=0; for i in $(seq 1 40); do sleep 4; if seen "Post on ClipVerse"; then ok=1; break; fi; done
  sleep 3; shot 14_fx_done
  [ $ok = 1 ] && say "photo effect: MADE" || { say "photo effect: NOT made"; bad=1; }
else say "photo effects page: NOT found"; bad=1; fi

# 8) crashes?
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
exit $bad
