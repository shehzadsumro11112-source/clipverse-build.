#!/bin/sh
# Runs on the emulator host. The camera page of the finished app (shrunk, as it goes to Play): a song of our own, a filter, Glam, a film with both.
. .github/walk-lib.sh
adb install -r -g "$APK" || exit 1
adb logcat -G 8M; adb logcat -c; adb shell wm size 720x1560; adb shell wm density 320; sleep 4
for x in CAMERA RECORD_AUDIO; do adb shell pm grant $P android.permission.$x; done
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60 && say "the feed is there" || { say "NO feed"; bad=1; }; sleep 4

# the plus button has no words: it is in the middle of the lower bar
seen 'text="Home"'; Y=$(mid 'text="Home"' | cut -d' ' -f2); adb shell input tap 360 $((Y - 20)); await 'text="Record a video"' 30 || { say "NO create page"; bad=1; shot 01_nocreate; }
tap 'text="Record a video"'; await 'Tap to record' 40 && say "the camera page is there, its lowest line can be seen" || { say "NO camera page"; bad=1; }; sleep 5; shot 02_camera
seen 'fps, intent' && { say "the test line is in the Play build"; bad=1; } || say "no test line"

# a song of our own
tap 'text="Add sound"'; await 'Search sounds' 30 || { say "NO sounds"; bad=1; }; tap 'text="Desi"'; sleep 4; shot 03_sounds; seen 'ClipVerse AI Songs' && say "own songs are there" || say "no own songs seen"
tap 'ClipVerse AI Songs' 10; sleep 3; tap 'text="Use"' 20; await 'Tap to record' 60 && say "a song is chosen" || { say "the song was NOT chosen"; bad=1; }; sleep 2; shot 04_song

# a filter, and a film with it
tap 'text="Beauty"'; sleep 6; shot 05_filter
shutter() { seen "$1"; S=$(mid "$1"); adb shell input tap ${S% *} $((${S#* } - 100)); }
shutter 'text="Tap to record"'; await 'Tap to pause' 30 && say "it films with a filter and a song" || { say "it does NOT film"; bad=1; }; sleep 5; shot 06_filming
tap 'content-desc="Done"'; await 'New post' 90 && say "the film is READY" || { say "NO film"; bad=1; }; sleep 4; shot 07_post
adb shell input keyevent BACK; sleep 3

# Glam: the face looks of the camera
adb shell am force-stop $P; sleep 2; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60; sleep 3
seen 'text="Home"'; Y=$(mid 'text="Home"' | cut -d' ' -f2); adb shell input tap 360 $((Y - 20)); await 'text="Record a video"' 30; tap 'text="Record a video"'; await 'Tap to record' 40; sleep 2
tap 'content-desc="Glam"' 6; seen 'text="Lipstick"' || tap 'text="Glam"' 6; await 'text="Lipstick"' 20 && say "Glam opens" || { say "Glam does NOT open"; bad=1; }; sleep 1; shot 08_change; sleep 5; tap 'text="Red Glam"' 10; sleep 5; shot 09_glam

adb logcat -d > all.log
grep -iE "glam camera failed|camera bind failed|effects failed" all.log | cut -c1-240 | head -5
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
exit $bad
