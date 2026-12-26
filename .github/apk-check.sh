#!/bin/sh
# Runs on the emulator host. The finished app exactly as it is sent to a phone or to Play (shrunk), only driven from outside.
#   PKG  the app's id (default: the test copy)      APK  the file (default: the test copy that was just built)
P=${PKG:-com.clipverse.app.test}
APK=${APK:-$(find app/build/outputs/apk/local -name '*.apk' 2>/dev/null | head -1)}
bad=0
say() { echo "CHECK $*"; }
shot() { adb exec-out screencap -p > "apk_$1.png"; }
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity|ResumedActivity" | tr -d '\r'; }
seen() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | tr -d '\r' > u.xml; grep -q "$1" u.xml; }
mid() { python3 - "$1" <<'PY'
import re, sys
s = open('u.xml', encoding='utf-8', errors='ignore').read()
for n in re.findall(r'<node [^>]*>', s):
    if sys.argv[1] in n:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        print((int(b[1]) + int(b[3])) // 2, (int(b[2]) + int(b[4])) // 2); break
PY
}
# tap <text> [seconds]: waits for it and touches it
tap() { i=0; while [ $i -lt "${2:-20}" ]; do if seen "$1"; then X=$(mid "$1"); [ -n "$X" ] && { adb shell input tap $X; return 0; }; fi; i=$((i + 2)); sleep 1; done; say "NOT found: $1"; shot "missing_$(echo "$1" | tr -dc 'a-zA-Z' | cut -c1-12)"; bad=1; return 1; }
await() { i=0; while [ $i -lt "$2" ]; do seen "$1" && return 0; i=$((i + 3)); sleep 2; done; return 1; }
link() { adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -p $P -d "$1" >/dev/null; }

adb install -r -g "$APK" || exit 1
adb logcat -G 8M; adb logcat -c
adb shell wm size 720x1560; adb shell wm density 320; sleep 4

# 1) the first page with the new doors
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 25; shot 01_start
seen 'text="Home"' && adb shell input tap $(mid 'text="Home"'); sleep 8; shot 02_home

# 2) Catch It: throw, give the phone to the next one, the film of both
link "https://v.clipverse.click/c"; await 'A friend threw' 30 && say "Catch It: the link opens the page" || { say "Catch It: the link does NOT open the page"; bad=1; }; shot 03_catch
tap 'text="Throw it"'; sleep 9; shot 04_camera
tap 'content-desc="Record"'; sleep 4; shot 05_recording
tap 'text="Throw"'; await 'Send it to a friend' 60 && say "Catch It: a clip was MADE" || { say "Catch It: NO clip"; bad=1; }; shot 06_thrown
tap 'text="Pass the phone"'; sleep 3; shot 07_who; tap 'text="I am ready"'; sleep 9; shot 08_coming; sleep 3; shot 09_after
tap 'text="Throw"' 30; await 'See the film' 60 && say "Catch It: the second clip was MADE" || { say "Catch It: NO second clip"; bad=1; }
tap 'text="See the film"'; await 'Send on WhatsApp' 200 && say "Catch It: the film was MADE" || { say "Catch It: NO film"; bad=1; }; sleep 2; shot 10_film
adb logcat -d | grep -E "tflite|HandFinder|LiteRT" | cut -c1-200 | sort -u -k6 | head -8
adb logcat -d | grep -q "HandFinder" && { say "hand finder: PROBLEM"; bad=1; } || say "hand finder: loaded"

# 3) Living Shadow
adb shell am force-stop $P; sleep 2; link "https://v.clipverse.click/shadow"; sleep 14; shot 11_shadow
tap 'content-desc="Record"'; sleep 9; shot 12_shadow_rec; tap 'content-desc="Stop"'; await 'Send on WhatsApp' 60 && say "Living Shadow: MADE" || { say "Living Shadow: NOT made"; bad=1; }; shot 13_shadow_film

# 4) One Roof
adb shell am force-stop $P; sleep 2; link "https://v.clipverse.click/r"; await 'Take my seat' 40 && say "One Roof: the link opens the page" || { say "One Roof: the link does NOT open the page"; bad=1; }; shot 14_roof
seen 'text="Birthday"' && adb shell input tap $(mid 'text="Birthday"'); sleep 4; shot 15_roof_birthday
tap 'text="Take my seat"'; sleep 14; shot 16_roof_camera; seen 'content-desc="Record"' && say "One Roof: the camera is there" || { say "One Roof: NO camera"; bad=1; }

# 5) crashes?
adb logcat -d > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
grep -E " W (HandFinder|PlayRecorder|Shadow|RoofFilm|Catch|PlayEngine|FilmJoin)" all.log | cut -c1-260 | head -20
exit $bad
