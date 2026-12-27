#!/bin/sh
# Runs on the emulator host. The new things of 5.7.0 in the finished, shrunk app, as somebody without an account: search, hashtag, the sheet of a video, Save video.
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

adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60 && say "the feed is there" || { say "NO feed"; bad=1; }; sleep 8; shot 01_feed
adb shell input swipe 360 700 360 700 1100; await 'text="Save video"' 20 && say "a finger that stays opens the sheet" || { say "NO sheet"; bad=1; }; sleep 1; shot 02_sheet
tap 'text="2x"'; sleep 2; shot 03_fast; seen '2x' && say "twice as fast" || { say "NOT twice as fast"; bad=1; }
tap 'content-desc="Share"'; tap 'text="Save video"'; sleep 2; shot 04_saving; await 'Saved to your gallery' 330 && say "Save video: DONE" || { say "Save video: NOT saved"; bad=1; }; shot 05_saved
adb shell content query --uri content://media/external/video/media --projection _display_name:_size:duration 2>/dev/null | grep -i clipverse_ | head -3
sleep 7; tap 'content-desc="Search"'; await 'Popular videos\|Hashtags people use now' 40 && say "the search page is there" || { say "NO search page"; bad=1; }; sleep 6; shot 06_search
tap 'class="android.widget.EditText"'; adb shell input text a; sleep 4; shot 07_typed; seen 'text="Top"' && say "results come while typing" || { say "NO results"; bad=1; }
adb shell input keyevent BACK; sleep 1; tap 'text="Hashtags"'; sleep 2; shot 08_tags; tap 'text="People"'; sleep 2; shot 09_people; adb shell input keyevent BACK; sleep 2
seen 'Hashtags people use now' && { X=$(python3 - <<'PY'
import re
s = open('u.xml', encoding='utf-8', errors='ignore').read(); on = False
for n in re.findall(r'<node [^>]*>', s):
    if 'Hashtags people use now' in n: on = True; continue
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    if on and re.search(r'text="[^"#]{2,}"', n): print((int(b[1]) + int(b[3])) // 2, (int(b[2]) + int(b[4])) // 2); break
PY
); [ -n "$X" ] && adb shell input tap $X; await 'Make a video with' 20 && say "a hashtag opens its page" || { say "NO hashtag page"; bad=1; }; sleep 5; shot 10_hashtag; adb shell input keyevent BACK; sleep 2; }
adb shell am force-stop $P; sleep 2; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Messages"' 60; tap 'content-desc="Messages"'; await 'Write to your friends' 20 && say "guest: Messages asks to join" || { say "guest: Messages does NOT ask"; bad=1; }; shot 11_join
adb logcat -d > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3; grep -E " W VideoSaver" all.log | cut -c1-260 | head
exit $bad
