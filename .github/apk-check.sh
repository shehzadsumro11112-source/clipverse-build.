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

# 1) the first page, as somebody who has just installed the app and has no account
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'Watch everything without an account' 24 && say "guest: the first line is there" || say "guest: the first line was not seen"; shot 01_start; sleep 12
swipe() { adb shell input swipe 360 950 360 200 300; }          # starts above the ad under the feed, also on the lower screens of the old emulators
tap 'content-desc="Like"'; await 'Continue with Google' 24 && say "guest: the heart asks to join" || { say "guest: the heart does NOT ask to join"; bad=1; }; sleep 2; shot 01b_join
tap 'Is it safe'; await 'shehzadsumro11112@gmail.com' 16 && say "guest: the plain words open, with the address" || { say "guest: NO plain words"; bad=1; }; shot 01c_words; adb shell input keyevent BACK; sleep 2
tap 'content-desc="Close"'; sleep 2; shot 01d_feed
n=0; while [ $n -lt 9 ]; do swipe; sleep 3; n=$((n + 1)); [ $n -ge 5 ] && seen 'Enjoying ClipVerse' && break; done; seen 'Enjoying ClipVerse' && say "guest: the invitation came after $n videos" || say "guest: no invitation after $n videos (fewer videos in the feed?)"; shot 01e_invite; seen 'content-desc="Close"' && adb shell input tap $(mid 'content-desc="Close"'); sleep 2
tap 'text="My Verse"'; await 'Your place in ClipVerse' 20 && say "guest: My Verse shows the invitation" || { say "guest: My Verse is WRONG"; bad=1; }; shot 01f_verse
tap 'text="Use e-mail"'; await 'Join ClipVerse' 20 && say "guest: the join page opens" || { say "guest: NO join page"; bad=1; }; shot 01g_page; adb shell input keyevent BACK; sleep 2
# "Continue with Google": a window of Google has to come (no account is on this phone), and the button is free again when it is closed
if await 'Continue with Google' 16; then
  adb shell input tap $(mid 'text="Continue with Google"'); i=0; while [ $i -lt 40 ] && front | grep -q "$P/"; do sleep 1; i=$((i + 1)); done
  if front | grep -q "$P/"; then seen 'text="'; say "Google: NO window came: $(grep -o 'text="[^"]*Google[^"]*"' u.xml | tr '\n' ' ')"; bad=1; else say "Google: a window came after about $i s: $(front | sed 's/.*u0 //' | cut -c1-120)"; fi; sleep 5; shot 01h_google
  n=0; while [ $n -lt 6 ] && ! seen 'text="Continue with Google"'; do adb shell input keyevent BACK; sleep 3; n=$((n + 1)); done
  seen 'text="Continue with Google"' && say "Google: closed, the button is free again; another way offered: $(grep -c 'Try another way' u.xml)" || { say "Google: the button did NOT come back"; bad=1; }; shot 01i_closed
  adb logcat -d | grep GoogleSignIn | cut -c1-220 | tail -8
fi
tap 'text="Home"'; sleep 8; shot 02_home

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
# ... and post it without an account: the video is ready first, then the question comes
tap 'text="Post"'; await 'New post' 60 && say "guest: the post page opens" || { say "guest: NO post page"; bad=1; }; sleep 2; shot 13b_post; swipe; sleep 1; swipe; sleep 2
tap 'text="Post to ClipVerse"'; await 'Your video is ready' 24 && say "guest: Post asks to join, the video is kept" || { say "guest: Post does NOT ask"; bad=1; }; sleep 1; shot 13c_ready

# 4) One Roof
adb shell am force-stop $P; sleep 2; link "https://v.clipverse.click/r"; await 'Take my seat' 40 && say "One Roof: the link opens the page" || { say "One Roof: the link does NOT open the page"; bad=1; }; shot 14_roof
seen 'text="Birthday"' && adb shell input tap $(mid 'text="Birthday"'); sleep 4; shot 15_roof_birthday
tap 'text="Take my seat"'; sleep 14; shot 16_roof_camera; seen 'content-desc="Record"' && say "One Roof: the camera is there" || { say "One Roof: NO camera"; bad=1; }

# 5) crashes?
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
grep -E " W (HandFinder|PlayRecorder|Shadow|RoofFilm|Catch|PlayEngine|FilmJoin)" all.log | cut -c1-260 | head -20
exit $bad
