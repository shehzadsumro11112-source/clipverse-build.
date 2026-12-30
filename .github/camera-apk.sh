#!/bin/sh
# Runs on the emulator host. The camera page of the finished app (shrunk, as it goes to Play): a film with a filter, a film with a filter and a song of our own, Glam.
. .github/walk-lib.sh
adb install -r -g "$APK" || exit 1
adb logcat -G 8M; adb logcat -c; adb shell wm size 720x1560; adb shell wm density 320; sleep 4
for x in CAMERA RECORD_AUDIO; do adb shell pm grant $P android.permission.$x; done
# the plus button has no words: it is in the middle of the lower bar
camera() {
  adb shell am force-stop $P; sleep 2; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60; sleep 4
  seen 'text="Home"'; Y=$(mid 'text="Home"' | cut -d' ' -f2); adb shell input tap 360 $((Y - 20)); await 'text="Record a video"' 30 || { say "NO create page"; bad=1; shot 01_nocreate; }
  tap 'text="Record a video"'; await 'Tap to record' 40 || { say "NO camera page"; bad=1; }; sleep 3
}
shutter() { seen "$1"; S=$(mid "$1"); adb shell input tap ${S% *} $((${S#* } - 100)); }
# The back camera of these test phones (a virtual room) tells a wrong time with its pictures on Android 9 to 13, so the camera library throws them away: films are made with
# the front one, as record-apk.sh found out (28 December). Real cameras are right.
turn() { seen 'content-desc="Flip"' && tap 'content-desc="Flip"' 6 || tap 'text="Flip"' 6; sleep 4; }
# film <name of the pictures> <what it is>
film() {
  shutter 'text="Tap to record"'; await 'Tap to pause' 30 && say "$2: it films" || { say "$2: it does NOT film"; bad=1; }; sleep 5; shot "$1_filming"
  tap 'content-desc="Done"' 30; await 'New post' 90 && say "$2: the film is READY" || { say "$2: NO film"; bad=1; }; sleep 3; shot "$1_post"
}
camera; say "the camera page is there, its lowest line can be seen"; shot 02_camera
seen 'fps, intent' && { say "the test line is in the Play build"; bad=1; } || say "no test line"
turn; tap 'text="Beauty"'; sleep 6; shot 03_filter; film 04 "a filter"

camera; tap 'text="Add sound"'; await 'Search sounds' 30 || { say "NO sounds"; bad=1; }; tap 'text="Desi"'; sleep 4; shot 05_sounds; seen 'ClipVerse AI Songs' && say "own songs are there" || say "no own songs seen"
tap 'ClipVerse AI Songs' 10; sleep 3; tap 'text="Use"' 20; await 'Tap to record' 60 && say "a song is chosen" || { say "the song was NOT chosen"; bad=1; }; sleep 2; shot 06_song
turn; film 07 "a song"
[ "${MORE:-0}" = 1 ] && { camera; tap 'text="Add sound"'; await 'Search sounds' 30; tap 'text="Desi"'; sleep 4; tap 'ClipVerse AI Songs' 10; sleep 3; tap 'text="Use"' 20; await 'Tap to record' 60; turn; tap 'text="Beauty"'; sleep 6; film 08 "a filter and a song"; }

# Glam: the face looks of the camera
camera; tap 'content-desc="Glam"' 6; seen 'text="Lipstick"' || tap 'text="Glam"' 6; await 'text="Lipstick"' 20 && say "Glam opens" || { say "Glam does NOT open"; bad=1; }; sleep 1; shot 09_change; sleep 5; tap 'text="Red Glam"' 10; sleep 5; shot 10_glam

adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
grep -iE "glam camera failed|camera bind failed|effects failed" all.log | cut -c1-240 | head -5
[ "$bad" = 1 ] && grep -E " (Recorder|AudioSource|AudioEnc|VideoEnc|EncoderImpl|AudioStream|AudioRecord|VideoCapture|ACodec|MediaCodec|AudioTrack|audio_hw|APM_|AudioFlinger|ExoPlayer|MediaMuxer|MPEG4Writer)[^ ]* *:" all.log | grep -vE "setOnFrame|getTimestamp" | cut -c1-230 | tail -150
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
exit $bad
