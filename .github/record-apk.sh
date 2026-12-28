#!/bin/sh
# Runs on the emulator host. Does the finished app really get pictures and sound into a film? With the whole log of the camera library.
. .github/walk-lib.sh
adb install -r -g "$APK" || exit 1
adb logcat -G 16M; adb logcat -c; adb logcat -v time > all.log 2>/dev/null &
adb shell wm size 720x1560; adb shell wm density 320; sleep 4
for x in CAMERA RECORD_AUDIO; do adb shell pm grant $P android.permission.$x; done
camera() {
  adb shell am force-stop $P; sleep 2; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60; sleep 4
  seen 'text="Home"'; Y=$(mid 'text="Home"' | cut -d' ' -f2); adb shell input tap 360 $((Y - 20)); await 'text="Record a video"' 30 || { say "NO create page"; bad=1; }
  tap 'text="Record a video"'; await 'Tap to record' 40 || { say "NO camera page"; bad=1; }; sleep 3
}
shutter() { seen "$1"; S=$(mid "$1"); adb shell input tap ${S% *} $((${S#* } - 100)); }
part() { grep -E "[VDIWE]/(Recorder|AudioSource|AudioEncoder|VideoEncoder|AudioStream|BufferedAudio|AudioRecord|VideoCapture|VideoEncoderSession|VideoConfigUtil|AudioConfigUtil|ACodec|CCodec|MediaCodec|CameraX|Camera2|SurfaceProcessor|DefaultSurface|StreamSharing|XXAF)[^:]*:" all.log | tail -n +"$1" | cut -c1-210 | head -"$2"; }
for what in plain filter song; do
  camera
  # the back camera of these test phones (a virtual room) tells a wrong time with its pictures (before the start of the phone), so the camera library throws them away;
  # the front one is right. Real cameras are like the front one.
  seen 'content-desc="Flip"' && tap 'content-desc="Flip"' 6 || tap 'text="Flip"' 6; sleep 4
  [ $what = song ] && { tap 'text="Add sound"'; await 'Search sounds' 30; tap 'text="Desi"'; sleep 4; tap 'ClipVerse AI Songs' 10; sleep 3; tap 'text="Use"' 20; await 'Tap to record' 60; sleep 2; }
  [ $what = filter ] && { tap 'text="Beauty"'; sleep 6; }
  N=$(part 1 99999 | wc -l); shutter 'text="Tap to record"'; await 'Tap to pause' 30; sleep 6; shot "$what"
  if seen 'content-desc="Done"'; then say "$what: it films"; tap 'content-desc="Done"' 10; await 'New post' 60 && say "$what: the film is READY" || { say "$what: NO film"; bad=1; }; else say "$what: no picture arrives"; bad=1; fi
  [ "$bad" = 1 ] && { echo "---- log of $what"; part $((N + 1)) 90; echo "---- end"; }
done
grep -A25 "FATAL EXCEPTION" all.log | head -40
exit $bad
