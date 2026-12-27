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

adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60 && say "the feed is there" || { say "NO feed"; bad=1; }; sleep 14; shot 01_feed
# the ad under the feed: it stays when the page changes, nothing is asked again, and quick taps to and fro do not lose it
asks() { adb logcat -d | grep -c "asks for a banner"; }
A=$(asks); tap 'text="Home"'; sleep 2; shot 01b_home; sleep 3; shot 01b_home2; sleep 4; shot 01b_home3; tap 'text="My World"'; sleep 1; shot 01c_back; adb shell input tap $(mid 'text="Home"'); adb shell input tap $(mid 'text="My World"'); sleep 1; shot 01d_quick
B=$(asks); say "banner: asked $A times before and $B times after going to Home and back twice"; [ "$A" = "$B" ] || bad=1
adb logcat -d | grep -E "FeedAds|Not enough space" | tail -4 | cut -c1-200
python3 - <<'PY' || bad=1
import struct, sys, zlib
def rows(p):
    d = open(p, 'rb').read(); i = 8; z = b''
    while i < len(d):
        n, t = struct.unpack('>I4s', d[i:i + 8]); c = d[i + 8:i + 8 + n]; i += 12 + n
        if t == b'IHDR': w, h, bit, col = struct.unpack('>IIBB', c[:10])
        if t == b'IDAT': z += c
    b = {6: 4, 2: 3}[col]; r = zlib.decompress(z); out = []; prev = bytearray(w * b); k = 0
    for y in range(h):
        f = r[k]; line = bytearray(r[k + 1:k + 1 + w * b]); k += 1 + w * b
        for x in range(w * b):
            a = line[x - b] if x >= b else 0; u = prev[x]; c = prev[x - b] if x >= b else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + u) & 255
            elif f == 3: line[x] = (line[x] + (a + u) // 2) & 255
            elif f == 4:
                q = a + u - c; pa, pb, pc = abs(q - a), abs(q - u), abs(q - c); line[x] = (line[x] + (a if pa <= pb and pa <= pc else u if pb <= pc else c)) & 255
        out.append(line); prev = line
    return w, h, b, out
# light rows (an ad is light, the page around it is black) in the part just above the menu
def ad(p):
    w, h, b, o = rows(p); n = 0
    for y in range(int(h * .78), int(h * .92)):
        l = o[y]; s = sum(l[x * b] + l[x * b + 1] + l[x * b + 2] for x in range(0, w, 8)) / (len(range(0, w, 8)) * 3); n += s > 120
    return n
r = {p: ad('apk_%s.png' % p) for p in ('01_feed', '01b_home', '01b_home2', '01b_home3', '01c_back', '01d_quick')}; print('CHECK banner rows', r)
# the first picture of Home may come while the ad is still being drawn (slow old phones)
sys.exit(0 if all(v >= 40 for k, v in r.items() if k != '01b_home') else 1)
PY
adb shell input swipe 360 700 360 700 1100; await 'text="Save video"' 20 && say "a finger that stays opens the sheet" || { say "NO sheet"; bad=1; }; sleep 1; shot 02_sheet
tap 'text="2x"'; sleep 2; shot 03_fast; seen '2x' && say "twice as fast" || { say "NOT twice as fast"; bad=1; }
tap 'content-desc="Share"'; tap 'text="Save video"'; sleep 2; shot 04_saving; i=0; while [ $i -lt 60 ]; do adb shell content query --uri content://media/external/video/media --projection _display_name 2>/dev/null | grep -qi clipverse_ && break; i=$((i + 1)); sleep 3; done; [ $i -lt 60 ] && say "Save video: DONE after about $((i * 3)) seconds" || { say "Save video: NOT saved"; bad=1; }; sleep 1; shot 05_saved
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
# ---- notifications: the page in Settings, an example, the button on it, and the real job of the next day
notes() { adb shell dumpsys notification --noredact 2>/dev/null | tr -d '\r' | grep -A60 "NotificationRecord.*pkg=$P" ; }
adb shell am force-stop $P; adb shell settings put global clipverse_try_notes 1; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60; sleep 3
tap 'text="My Verse"'; sleep 3; shot 11b_guest; tap 'content-desc="Settings"'; await 'text="Notifications"' 20; shot 12_settings; tap 'text="Notifications"'; await 'See an example' 20 && say "the page Notifications is there" || { say "NO page Notifications"; bad=1; }; sleep 1; shot 13_notes
tap 'See an example'; i=0; while [ $i -lt 20 ]; do notes | grep -q "clipverse_picks" && break; i=$((i + 1)); sleep 2; done
[ $i -lt 20 ] && say "the example came after about $((i * 2)) seconds: $(notes | grep -m2 -E 'android.title=|android.text=' | tr -s ' ' | tr '\n' ' ')" || { say "NO example"; bad=1; }
adb shell cmd statusbar expand-notifications; sleep 3; shot 14_shade; tap 'android:id/expand_button' 4 >/dev/null 2>&1 || true; sleep 2; shot 15_shade_open
seen 'Turn these off' && say "the button to turn them off is there" || say "the button is not on the screen (the note is small)"
tap 'videos on ClipVerse\|A video you may like' 10; sleep 6; shot 16_opened; front | grep -q "$P" && say "a tap opens the app" || { say "a tap does NOT open the app"; bad=1; }
adb shell input keyevent HOME; sleep 2; J=$(adb shell dumpsys jobscheduler | tr -d '\r' | grep -E "JOB #.*$P/androidx.work" | head -1); say "the job waits: $(echo "$J" | tr -s ' ' | cut -c1-120)"; ID=$(echo "$J" | sed -n 's/.*JOB #[^/]*\/\([0-9]*\).*/\1/p')
adb shell dumpsys jobscheduler | tr -d '\r' | grep -A40 -E "JOB #.*$P/androidx.work" | grep -E "Minimum latency|earliest|Earliest" | head -2
# the next evening
adb root >/dev/null 2>&1; sleep 4; adb wait-for-device; adb shell settings put global auto_time 0; adb shell setprop persist.sys.timezone Asia/Karachi; sleep 1; adb shell date "$(date -u -d '+1 day' +%m%d)1920$(date -u -d '+1 day' +%Y)" ; sleep 2
[ -n "$ID" ] && adb shell cmd jobscheduler run -f $P "$ID"; i=0; while [ $i -lt 25 ]; do notes | grep -q "clipverse_picks" && break; i=$((i + 1)); sleep 2; done
[ $i -lt 25 ] && say "the note of the next day came by itself: $(notes | grep -m2 -E 'android.title=|android.text=' | tr -s ' ' | tr '\n' ' ')" || { say "NO note of the next day"; adb logcat -d | grep -E "WM-|DailyNote" | tail -20 | cut -c1-220; bad=1; }
adb shell cmd statusbar expand-notifications; sleep 3; shot 17_next_day; adb shell cmd statusbar collapse
adb shell dumpsys jobscheduler | tr -d '\r' | grep -cE "JOB #.*$P/androidx.work" | sed 's/^/CHECK jobs waiting for the day after: /'
adb logcat -d > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3; grep -E " W VideoSaver" all.log | cut -c1-260 | head
exit $bad
