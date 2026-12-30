#!/bin/sh
# What the two walks through the Pro Editor share: upright-apk.sh (how it opens since 5.11) and editor-apk.sh (the landscape layout).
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
# whole <picture> <high, in percent of the page>: at that height the test video begins red at the left side of the page and ends cyan at the right side (a preview that is too big shows only a part of it)
whole() { python3 - "$1" "$2" <<'PY'
import struct, sys, zlib
d = open(sys.argv[1], 'rb').read(); i = 8; z = b''
while i < len(d):
    n, t = struct.unpack('>I4s', d[i:i + 8]); c = d[i + 8:i + 8 + n]; i += 12 + n
    if t == b'IHDR': w, h, bit, col = struct.unpack('>IIBB', c[:10])
    if t == b'IDAT': z += c
b = {6: 4, 2: 3}[col]; r = zlib.decompress(z); prev = bytearray(w * b); k = 0; at = h * int(sys.argv[2]) // 100
for y in range(at + 1):
    f = r[k]; line = bytearray(r[k + 1:k + 1 + w * b]); k += 1 + w * b
    for x in range(w * b):
        a = line[x - b] if x >= b else 0; u = prev[x]; c = prev[x - b] if x >= b else 0
        if f == 1: line[x] = (line[x] + a) & 255
        elif f == 2: line[x] = (line[x] + u) & 255
        elif f == 3: line[x] = (line[x] + (a + u) // 2) & 255
        elif f == 4:
            q = a + u - c; pa, pb, pc = abs(q - a), abs(q - u), abs(q - c); line[x] = (line[x] + (a if pa <= pb and pa <= pc else u if pb <= pc else c)) & 255
    prev = line
p = lambda x: tuple(prev[int(w * x) * b:int(w * x) * b + 3]); l, m = p(.04), p(.96)
sys.exit(0 if l[0] > 200 and l[1] < 80 and l[2] < 80 and m[0] < 80 and m[1] > 200 and m[2] > 200 else 1)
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
new_project() { tap 'text="Open the Pro Editor"'; tap 'text="New project"'; await 'text="00:14"' 40 || { say "the test video is not in the list"; bad=1; }; shot 02_pick; tap 'text="00:14"'; tap 'text="Add (1)"'; }

export_film() {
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
}

# the end of a walk: crashes, the saved project, what the player wrote about itself, the exported film
ending() {
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
grep -E "ANR in $P" all.log | head -3
# what the player wrote about itself
adb root >/dev/null 2>&1; sleep 5; adb wait-for-device
# the names in a saved project may never change, or an update loses the projects of the people (see ProjectNamesTest)
K=$(adb shell "cat /data/data/$P/files/projects/*/project.json" 2>/dev/null | head -c 200000 | python3 -c 'import json,sys; o=json.JSONDecoder().raw_decode(sys.stdin.read())[0]; print("".join(o), len(o.get("i",{}).get("overlays",[])))' 2>/dev/null)
[ "$K" = "abcdefghi 1" ] && say "saved project: the names are right and the layer is in it" || { say "saved project: WRONG names or no layer ($K)"; bad=1; }
# the file itself, as an example for the unit test (only the two test pictures are in it)
[ -n "$SHOW_PROJECT" ] && { echo "PROJECT $(adb shell "cat /data/data/$P/files/projects/*/project.json" 2>/dev/null | head -c 6000)"; }
E=$(adb shell cat /data/data/$P/files/breadcrumbs_prev.txt /data/data/$P/files/breadcrumbs.txt 2>/dev/null | grep -E "PLAYER ERROR|stands still|watchdog|WITHOUT the effect" | grep -vE "Detaching surface timed out|Decoder failed: [a-zA-Z0-9.]*goldfish" | wc -l)          # (goldfish = the decoder of the emulator itself, no phone has it)
[ "$E" = 0 ] && say "the player had no error" || { say "the player had $E errors (see the notes)"; [ "${PLAIN:-0}" = 1 ] || [ "$SDK" -lt 34 ] || bad=1; }         # an old emulator is slow to give back a screen; what counts is that it plays
# the exported film itself: the picture has to be as long as the sound (until 5.10.0 it stopped where the layer stopped), and "4 Screens" belongs to the main video only
film() {
  command -v ffmpeg >/dev/null || { timeout 200 sudo apt-get update -qq; timeout 300 sudo apt-get install -y -qq ffmpeg; } >/dev/null 2>&1
  command -v ffmpeg >/dev/null || { say "the film: not looked at (no ffmpeg here)"; return 0; }
  python3 - <<'PY'
import os, subprocess, sys
def dur(k): return float((subprocess.run(['ffprobe', '-v', 'error', '-select_streams', k, '-show_entries', 'stream=duration', '-of', 'csv=p=0', 'apk_film.mp4'], capture_output=True, text=True).stdout.replace(',', ' ').split() or ['0'])[0])
v, a = dur('v'), dur('a'); w, h = 180, 320; bad = 0
ok = v > 13.2 and abs(v - a) < .4; bad |= not ok; print(f'CHECK the film: picture {v:.1f} s, sound {a:.1f} s' + ('' if ok else ': NOT the whole project'))
p = subprocess.run(['ffmpeg', '-v', 'error', '-ss', os.environ.get('FILM_AT') or '4.8', '-i', 'apk_film.mp4', '-frames:v', '1', '-vf', f'scale={w}:{h}', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], capture_output=True).stdout
col = [[max(p[i:i + 3]) - min(p[i:i + 3]) > 60 for i in range(3 * w * y, 3 * w * (y + 1), 3)] for y in range(h)] if len(p) == 3 * w * h else []
if col:
    side = sum(r[x] for r in col for x in list(range(27)) + list(range(w - 27, w))) / (54 * h); all_ = sum(map(sum, col)) / (w * h)
    ok = side < .04 and all_ > .05; bad |= not ok; print(f'CHECK the film: colours in the layer only (sides {side:.0%}, all {all_:.0%})' if ok else f'CHECK the film: the layer is NOT once in the middle of a grey picture (colour at the sides {side:.0%}, all {all_:.0%})')
sys.exit(bad)
PY
}
F=$(adb shell "find /data/data/$P -name '*.mp4' -mmin -9 2>/dev/null | xargs ls -t 2>/dev/null | head -1" | tr -d '\r'); [ "${EXPORT:-1}" = 1 ] && [ -n "$F" ] && { timeout 180 adb exec-out cat "$F" > apk_film.mp4; ls -l apk_film.mp4; [ "$SDK" -ge 29 ] && [ -z "$SHOW_PROJECT" ] && { film || bad=1; }; }
echo "---- the editor's own notes"; adb shell cat /data/data/$P/files/breadcrumbs_prev.txt /data/data/$P/files/breadcrumbs.txt 2>/dev/null | grep -vE "video layers|app start" | cut -c1-330 | tail -${NOTES_LINES:-60}
}
