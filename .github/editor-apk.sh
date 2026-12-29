#!/bin/sh
# Runs on the emulator host. The Pro Editor in the finished, shrunk app, only driven from outside: one video, a second layer on top, the timeline up and down,
# the upright layout, the saved project, an export.
# Why it is here: on 29 December 2026 a user wrote that Play does nothing. R8 had removed a part of the player that is looked up by its name, so the preview was dead
# in the Play build only; every test with the unshrunk app was fine.
# SDK is the Android version of the phone. Below 29 there is no "hold and drag" from outside: there the layer comes in through "Add overlay".
#   PKG  the app's id (default: the test copy)      APK  the file (default: the test copy that was just built)
. .github/walk-lib.sh
adb install -r -g "$APK" || exit 1
adb logcat -G 8M; adb logcat -c; adb shell wm size 720x1560; adb shell wm density 320; sleep 3
case "$(adb shell wm size)" in *640x1280*) adb shell wm density 280; sleep 3;; esac       # the panel of an old emulator is smaller: smaller letters, the same page
# a recording like the one of a phone's screen (720x1624, uneven times) and a 1080x1920 film for the layer; both are only test pictures
adb shell mkdir -p /sdcard/Movies
for f in main layer; do adb push .github/editor/$f.mp4 /sdcard/Movies/cv_$f.mp4 >/dev/null; done
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1
for f in main layer; do adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/cv_$f.mp4 >/dev/null 2>&1; done; sleep 5

SDK=$(adb shell getprop ro.build.version.sdk | tr -dc 0-9); WAIT=4; [ "$SDK" -lt 34 ] && WAIT=6         # the older emulators draw slowly
# the clock of the play row in the last look at the page: seconds (-1 = no clock)
clock() { python3 - <<'PY'
import re
m = re.search(r'text="(\d\d):(\d\d) / \d\d:\d\d"', open('u.xml', encoding='utf-8', errors='ignore').read()); print(int(m[1]) * 60 + int(m[2]) if m else -1)
PY
}
# size of the page in the last look at it: "wide high" (an old Android has other pictures than pages: its pictures have the size of the panel)
page() { python3 - <<'PY'
import re
m = re.search(r'bounds="\[0,0\]\[(\d+),(\d+)\]"', open('u.xml', encoding='utf-8', errors='ignore').read()); print(*(m.groups() if m else (1560, 720)))
PY
}
# changed <a.png> <b.png> x0 y0 x1 y1 <width of the page>: how much of the picture is different, in percent
changed() { python3 - "$@" <<'PY'
import struct, sys, zlib
def rows(p, last):
    d = open(p, 'rb').read(); i = 8; z = b''
    while i < len(d):
        n, t = struct.unpack('>I4s', d[i:i + 8]); c = d[i + 8:i + 8 + n]; i += 12 + n
        if t == b'IHDR': w, h, bit, col = struct.unpack('>IIBB', c[:10])
        if t == b'IDAT': z += c
    b = {6: 4, 2: 3}[col]; r = zlib.decompress(z); out = []; prev = bytearray(w * b); k = 0
    for y in range(min(h, last)):
        f = r[k]; line = bytearray(r[k + 1:k + 1 + w * b]); k += 1 + w * b
        for x in range(w * b):
            a = line[x - b] if x >= b else 0; u = prev[x]; c = prev[x - b] if x >= b else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + u) & 255
            elif f == 3: line[x] = (line[x] + (a + u) // 2) & 255
            elif f == 4:
                q = a + u - c; pa, pb, pc = abs(q - a), abs(q - u), abs(q - c); line[x] = (line[x] + (a if pa <= pb and pa <= pc else u if pb <= pc else c)) & 255
        out.append(line); prev = line
    return w, b, out
k = struct.unpack('>I', open(sys.argv[1], 'rb').read(20)[16:20])[0] / float(sys.argv[7])
x0, y0, x1, y1 = [int(float(v) * k) for v in sys.argv[3:7]]; st = 4 if k > .9 else 2
w, b, A = rows(sys.argv[1], y1); w2, b2, B = rows(sys.argv[2], y1); n = m = 0
for y in range(max(0, y0), min(len(A), len(B), y1), st):
    for x in range(max(0, x0), min(w, w2, x1), st):
        n += 1; m += sum(abs(A[y][x * b + i] - B[y][x * b2 + i]) for i in range(3)) > 60
print(100 * m // max(1, n))
PY
}
# play <name of the pictures> <words> <half width of the preview> <height of the preview>: Play, two pictures, Pause. The clock and the picture have to move.
play() {
  seen 'content-desc="Play"' || { say "$2: NO Play button"; shot "$1_noplay"; bad=1; return 1; }
  XY=$(mid 'content-desc="Play"'); X=${XY% *}; Y=${XY#* }; A=$(clock); WH=$(page)
  VX=$X; VY=$Y; adb shell input tap $XY; sleep $WAIT; shot "$1_a"; sleep 1; shot "$1_b"; adb shell input tap $XY; sleep 2
  seen 'content-desc="Pause"' && { adb shell input tap $XY; sleep 1; seen 'content-desc="Play"'; }          # it had only started with the second tap
  B=$(clock); D=$(changed "apk_$1_a.png" "apk_$1_b.png" $((X - $3)) $((Y - $4 - 45)) $((X + $3)) $((Y - 50)) ${WH% *})
  if [ "$B" -gt "$A" ] && [ "${D:-0}" -ge 1 ]; then say "$2: it PLAYS (clock $A -> $B s, $D % of the picture moves)"; else say "$2: Play does NOTHING (clock $A -> $B s, $D % of the picture moves)"; bad=1; [ -n "$STUCK" ] || stuck; fi
}
# once, when Play does not work: what the threads of the app wait for
stuck() { STUCK=1; adb root >/dev/null 2>&1; sleep 4; adb wait-for-device; echo "---- the threads"
  adb shell debuggerd -j "$(adb shell pidof $P | tr -d '\r')" 2>/dev/null | tr -d '\r' | awk 'BEGIN{RS="";ORS="\n\n"} /ExoPlayer|Effect:|GlThread|MediaCodec|"main"/' | cut -c1-200 | head -150
  adb shell debuggerd -b "$(adb shell pidof $P | tr -d '\r')" 2>/dev/null | tr -d '\r' | awk 'BEGIN{RS="";ORS="\n\n"} /ExoPlayer|Effect:|GlThread|MediaCodec|Codec/' | cut -c1-170 | head -150
  echo "---- the log"; adb logcat -d -t 4000 | grep -iE "codec|omx|goldfish|c2\.|videoframe|exoplayer|surfacetexture|bufferqueue|graphicbuffer" | cut -c1-220 | tail -60; echo "----"; }
# an open keyboard covers the page
nokeys() { adb shell dumpsys input_method | grep -q "mInputShown=true" && { adb shell input keyevent BACK; sleep 1; }; }
back_to_start() { seen 'content-desc="Previous clip"' && { adb shell input tap $(mid 'content-desc="Previous clip"'); sleep 1; }; }

adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60 || say "no feed"; sleep 4
# the plus button has no words: it is in the middle of the lower bar. The door to the editor is the last thing on its page
plus() { seen 'text="Home"'; WH=$(page); Y=$(mid 'text="Home"' | cut -d' ' -f2); [ -n "$Y" ] && adb shell input tap $((${WH% *} / 2)) $((Y - 20)); await 'text="Record a video"' 24; }
plus || plus || plus || { say "NO create page"; bad=1; }
i=0; while [ $i -lt 8 ] && ! seen 'text="Open the Pro Editor"'; do adb shell input swipe 360 1150 360 450 300; sleep 1; i=$((i + 1)); done; sleep 1; shot 01_create
tap 'text="Open the Pro Editor"'; tap 'text="New project"'; await 'text="00:14"' 40 || { say "the test video is not in the list"; bad=1; }; shot 02_pick
tap 'text="00:14"'; tap 'text="Add (1)"'; await 'text="Import"' 60 && say "the editor is open" || { say "NO editor"; bad=1; shot 03_noeditor; }
sleep 5; shot 03_editor
play 04_one "one video" 45 150

# the second layer: into the Media panel, then held and dragged onto the track under the first video (that track has to come into view by itself)
back_to_start
if [ "$SDK" -ge 29 ] && [ -z "$SHOW_PROJECT" ]; then
  tap 'text="Import"'; await 'text="00:09"' 30; tap 'text="00:09"'; tap 'text="Add (1)"'; sleep 4
  seen 'text="Video"'; T=$(mid 'text="Video"'); [ -n "$T" ] || { say "NO tile"; bad=1; }; shot 05_media
  WH=$(page); adb shell input draganddrop ${T% *} ${T#* } 600 $((${WH#* } - 40)) 2500; sleep 4
else
  tap 'content-desc="Portrait editor"'; tap 'text="Add overlay"'; tap 'text="Video"'; await 'text="cv_layer' 30; shot 05_media; tap 'text="cv_layer'; sleep 6; tap 'content-desc="Landscape editor"' 6 || tap 'content-desc="Landscape"' 6; sleep 5
fi
shot 06_layer; seen 'text="Overlay"' && say "the layer lies on its track" || { say "NO layer"; bad=1; }
play 07_two "two layers" 45 150

# up and down in the timeline: the lowest track has to come up, and the first one has to come back
low() { seen 'text="TEXT"' && mid 'text="TEXT"' | cut -d' ' -f2 || echo 9999; }
L0=$(low); WH=$(page); H=${WH#* }
updown() { for n in 1 2 3 4; do adb shell input swipe 700 $1 700 $2 400; sleep 1; done; }      # not from the lowest edge: there the swipe belongs to the phone
updown $((H - 70)) $((H - 160)); L1=$(low); shot 08_down; updown $((H - 160)) $((H - 70)); seen 'text="TRACKS"' && F=1 || F=0; shot 09_up
[ "$L1" -lt "$H" ] && [ "$F" = 1 ] && say "timeline: up and down work (TEXT $L0 -> $L1)" || { say "timeline: up and down do NOT work (TEXT $L0 -> $L1, the top is back: $F)"; bad=1; }

# upright, like a phone is held
back_to_start; tap 'content-desc="Portrait editor"'; sleep 6; shot 10_upright; play 11_upright "upright layout" 90 300; back_to_start
tap 'content-desc="Landscape editor"' 6 || tap 'content-desc="Landscape"' 6; sleep 5

# the page is made anew (here because the size of the letters changes): both videos start at the same time, like in a saved project that is opened
adb shell settings put system font_scale 1.05; sleep 9; nokeys; updown $((H - 70)) $((H - 160)); shot 13_anew; seen 'text="Overlay"' && say "the edit is still there" || { say "the edit is LOST"; bad=1; }
back_to_start; play 14_anew "made anew" 45 150; adb shell settings put system font_scale 1.0; sleep 8; nokeys

# ptap <text>: a tool in the panel on the right side; the panel is rolled up until it is there
ptap() {
  PX=$((${WH% *} * 86 / 100)); PH=${WH#* }; adb shell input swipe $PX $((PH * 36 / 100)) $PX $((PH * 60 / 100)) 250; adb shell input swipe $PX $((PH * 36 / 100)) $PX $((PH * 60 / 100)) 250; sleep 1
  i=0; w=0; while [ $i -lt 9 ]; do
    seen "$1"; [ -s u.xml ] || { w=$((w + 1)); [ $w -lt 12 ] && { sleep 3; continue; }; }          # the page is still busy (small pictures of the filters): only wait
    Q=$(python3 - "$1" $WH <<'PY'
import re, sys
s = open('u.xml', encoding='utf-8', errors='ignore').read(); w, h = int(sys.argv[2]), int(sys.argv[3])
for n in re.findall(r'<node [^>]*>', s):
    b = re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n)
    if not b: continue                 # (an old Android also names parts that lie outside of the page)
    x, y = (int(b[1]) + int(b[3])) // 2, (int(b[2]) + int(b[4])) // 2
    if sys.argv[1] in n and x > w * .54 and h * .15 < y < h * .64 and int(b[4]) - int(b[2]) > 8: print(x, y); break
PY
)
    [ -n "$Q" ] && { adb shell input tap $Q; return 0; }
    adb shell input swipe $PX $((PH * 56 / 100)) $PX $((PH * 38 / 100)) 400; sleep 1; i=$((i + 1))
  done; say "NOT found in the panel: $1"; shot "missing_$(echo "$1" | tr -dc 'a-zA-Z' | cut -c1-14)"; bad=1; return 1
}
# the tools that draw with the graphics chip: an effect, a filter, a cut with a transition. Each one has to be seen in the picture, and then it has to play
look() {
  D=$(changed "apk_$1.png" "apk_$2.png" $((VX - 45)) $((VY - 150)) $((VX + 45)) $((VY - 50)) ${WH% *})
  if [ "${D:-0}" -ge 25 ]; then say "$3: seen in the preview ($D %)"; elif [ "${PLAIN:-0}" = 1 ]; then say "$3: not shown, as it should be here ($D %)"; else say "$3: NOT seen in the preview ($D %)"; bad=1; fi
}
if [ -z "$SHOW_PROJECT" ] && [ "$SDK" -ge 29 ]; then
  # the first video is chosen: its strip lies under the word TRACKS
  updown $((H - 160)) $((H - 70)); back_to_start; seen 'text="TRACKS"'; WH=$(page); SY=$(($(mid 'text="TRACKS"' | cut -d' ' -f2) + 95)); CX=$(( (${WH% *} + 168) / 2 ))
  adb shell input tap 500 $SY; sleep 2; shot 20_before
  ptap 'text="Effects"'; tap 'text="4 Screens"'; sleep $((WAIT * 3)); shot 21_panel; tap 'content-desc="Done"'; sleep 2; shot 21_effect; look 20_before 21_effect "an effect"
  back_to_start; play 22_effect "with an effect" 45 150; shot 23_before
  ptap 'text="Original"'; sleep 2; ptap 'text="All"'; ptap 'Black &amp; White'; sleep 4; shot 23_filter; look 23_before 23_filter "a filter"
  ptap 'content-desc="Done"'; back_to_start; play 24_filter "with a filter" 45 150
  # a cut where the playhead is (in the middle of the timeline), and a transition on it: the panel plays the cut by itself
  # (a short way from the start the playhead is not in the middle yet: a finger pulls the time on)
  C=$(clock); [ "$C" -lt 5 ] && { adb shell input swipe $((CX + 300)) $SY $((CX - 300)) $SY 900; sleep $((WAIT * 2)); seen 'text="TRACKS"'; C=$(clock); }
  ptap 'text="Split"'; sleep 3; shot 25_split; adb shell input tap $CX $SY; await 'text="Zoom Swipe"' 20 || { say "NO transitions panel"; bad=1; }
  Q=$(mid 'text="Zoom Swipe"'); [ -n "$Q" ] && adb shell input tap ${Q% *} $((${Q#* } - 90)); sleep $((WAIT * 3)); shot 25_panel; tap 'content-desc="Done"'; sleep 2
  back_to_start; back_to_start; play 26_cut "over a cut with a transition at $C s" 45 150
fi

# an export with both layers
if [ "${EXPORT:-1}" = 1 ]; then
  back_to_start; tap 'text="Export"'; tap 'text="720p"'; sleep 3; i=0; ok=0
  while [ $i -lt 90 ]; do
    case "$(front)" in *AdActivity*) sleep 7; shot 15_ad; adb shell input keyevent BACK; sleep 2;; esac
    if seen 'Export mode: '; then
      M="$(grep -o 'Export mode: [A-Z_]*' u.xml | head -1), $(grep -o 'Layers in the file: [0-9]* of [0-9]*' u.xml | head -1)"; shot 16_report
      case "$M" in *FULL*"1 of 1"|*FALLBACK*"1 of 1") say "$M";; *) say "NOT all is in the file: $M"; bad=1;; esac; tap 'text="OK"'; sleep 2
    fi
    seen 'Post to My World' && { ok=1; break; }; i=$((i + 1)); sleep 3
  done
  shot 17_exported; [ $ok = 1 ] && say "export: DONE" || { say "export: NOT done"; bad=1; }
fi

adb logcat -d > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
# what the player wrote about itself
adb root >/dev/null 2>&1; sleep 5; adb wait-for-device
# the names in a saved project may never change, or an update loses the projects of the people (see ProjectNamesTest)
K=$(adb shell "cat /data/data/$P/files/projects/*/project.json" 2>/dev/null | head -c 200000 | python3 -c 'import json,sys; o=json.JSONDecoder().raw_decode(sys.stdin.read())[0]; print("".join(o), len(o.get("i",{}).get("overlays",[])))' 2>/dev/null)
[ "$K" = "abcdefghi 1" ] && say "saved project: the names are right and the layer is in it" || { say "saved project: WRONG names or no layer ($K)"; bad=1; }
# the file itself, as an example for the unit test (only the two test pictures are in it)
[ -n "$SHOW_PROJECT" ] && { echo "PROJECT $(adb shell "cat /data/data/$P/files/projects/*/project.json" 2>/dev/null | head -c 6000)"; }
E=$(adb shell cat /data/data/$P/files/breadcrumbs_prev.txt /data/data/$P/files/breadcrumbs.txt 2>/dev/null | grep -E "PLAYER ERROR|stands still|watchdog|WITHOUT the effect" | grep -v "Detaching surface timed out" | wc -l)
[ "$E" = 0 ] && say "the player had no error" || { say "the player had $E errors (see the notes)"; [ "${PLAIN:-0}" = 1 ] || [ "$SDK" -lt 34 ] || bad=1; }         # an old emulator is slow to give back a screen; what counts is that it plays
# the exported film itself: the picture has to be as long as the sound (until 5.10.0 it stopped where the layer stopped), and "4 Screens" belongs to the main video only
film() {
  command -v ffmpeg >/dev/null || { timeout 200 sudo apt-get update -qq; timeout 300 sudo apt-get install -y -qq ffmpeg; } >/dev/null 2>&1
  command -v ffmpeg >/dev/null || { say "the film: not looked at (no ffmpeg here)"; return 0; }
  python3 - <<'PY'
import subprocess, sys
def dur(k): return float((subprocess.run(['ffprobe', '-v', 'error', '-select_streams', k, '-show_entries', 'stream=duration', '-of', 'csv=p=0', 'apk_film.mp4'], capture_output=True, text=True).stdout.replace(',', ' ').split() or ['0'])[0])
v, a = dur('v'), dur('a'); w, h = 180, 320; bad = 0
ok = v > 13.2 and abs(v - a) < .4; bad |= not ok; print(f'CHECK the film: picture {v:.1f} s, sound {a:.1f} s' + ('' if ok else ': NOT the whole project'))
p = subprocess.run(['ffmpeg', '-v', 'error', '-ss', '4.8', '-i', 'apk_film.mp4', '-frames:v', '1', '-vf', f'scale={w}:{h}', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], capture_output=True).stdout
col = [[max(p[i:i + 3]) - min(p[i:i + 3]) > 60 for i in range(3 * w * y, 3 * w * (y + 1), 3)] for y in range(h)] if len(p) == 3 * w * h else []
if col:
    side = sum(r[x] for r in col for x in list(range(27)) + list(range(w - 27, w))) / (54 * h); all_ = sum(map(sum, col)) / (w * h)
    ok = side < .04 and all_ > .05; bad |= not ok; print(f'CHECK the film: colours in the layer only (sides {side:.0%}, all {all_:.0%})' if ok else f'CHECK the film: the layer is NOT once in the middle of a grey picture (colour at the sides {side:.0%}, all {all_:.0%})')
sys.exit(bad)
PY
}
F=$(adb shell "find /data/data/$P -name '*.mp4' -mmin -9 2>/dev/null | xargs ls -t 2>/dev/null | head -1" | tr -d '\r'); [ "${EXPORT:-1}" = 1 ] && [ -n "$F" ] && { timeout 180 adb exec-out cat "$F" > apk_film.mp4; ls -l apk_film.mp4; [ "$SDK" -ge 29 ] && [ -z "$SHOW_PROJECT" ] && { film || bad=1; }; }
echo "---- the editor's own notes"; adb shell cat /data/data/$P/files/breadcrumbs_prev.txt /data/data/$P/files/breadcrumbs.txt 2>/dev/null | grep -vE "video layers|app start" | cut -c1-330 | tail -${NOTES_LINES:-60}
exit $bad
