#!/bin/sh
# Small helpers for the walks through the finished app on an emulator (social-apk.sh, notes-walk.sh).
P=${PKG:-com.clipverse.app.test}
APK=${APK:-$(find app/build/outputs/apk/local -name '*.apk' 2>/dev/null | head -1)}
bad=0
say() { echo "CHECK $*"; }
shot() { adb exec-out screencap -p > "apk_$1.png"; }
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity|ResumedActivity" | tr -d '\r'; }
# seen <text>: looks at the page. A page that is still moving gives no answer: it is asked again (an old answer must not count)
seen() { for _t in 1 2 3; do adb shell "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml" >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | tr -d '\r' > u.xml; [ -s u.xml ] && break; sleep 1; done; grep -q "$1" u.xml; }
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

# Karachi, before the first start: the app plans its note of the next day for the evening there
karachi() { adb root >/dev/null 2>&1; sleep 5; adb wait-for-device; adb shell settings put global auto_time_zone 0; adb shell service call alarm 3 s16 Asia/Karachi >/dev/null; adb shell settings put global clipverse_try_notes 1; }
