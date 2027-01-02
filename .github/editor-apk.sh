#!/bin/sh
# Runs on the emulator host. The Pro Editor in the finished, shrunk app, only driven from outside, in its LANDSCAPE layout: one video, a second layer on top, the timeline
# up and down, the upright layout in between, the saved project, an export. (How it opens since 5.11, upright, is walked by upright-apk.sh.)
# Why it is here: on 29 December 2026 a user wrote that Play does nothing. R8 had removed a part of the player that is looked up by its name, so the preview was dead
# in the Play build only; every test with the unshrunk app was fine.
# SDK is the Android version of the phone. Below 29 there is no "hold and drag" from outside: there the layer comes in through the upright layout.
. .github/editor-lib.sh
new_project; await 'content-desc="Landscape editor"' 60 && say "the editor is open" || { say "NO editor"; bad=1; shot 03_noeditor; }
sleep 3; tap 'content-desc="Landscape editor"'; await 'text="Import"' 40 || { say "NO landscape layout"; bad=1; }
sleep 5; shot 03_editor
play 04_one "one video" 45 150

# the second layer: into the Media panel, then held and dragged onto the track under the first video (that track has to come into view by itself)
back_to_start
if [ "$SDK" -ge 29 ] && [ -z "$SHOW_PROJECT" ]; then
  tap 'text="Import"'; await 'text="00:09"' 30; tap 'text="00:09"'; tap 'text="Add (1)"'; sleep 4
  seen 'text="Video"'; T=$(mid 'text="Video"'); [ -n "$T" ] || { say "NO tile"; bad=1; }; shot 05_media
  WH=$(page); adb shell input draganddrop ${T% *} ${T#* } 600 $((${WH#* } - 40)) 2500; sleep 4
else
  tap 'content-desc="Portrait editor"'; tap 'text="Overlay"'; tap 'text="Add overlay"'; await 'text="00:09"' 30; shot 05_media; tap 'text="00:09"'; tap 'text="Add (1)"'; sleep 6; tap 'content-desc="Landscape editor"'; sleep 5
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
tap 'content-desc="Landscape editor"'; sleep 5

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
  # since 5.14: the white edges of the chosen video in the first track, a finger that pulls them, and Undo
  total() { python3 - <<'PY'
import re
m = re.search(r'text="\d\d:\d\d / (\d\d):(\d\d)"', open('u.xml', encoding='utf-8', errors='ignore').read()); print(int(m[1]) * 60 + int(m[2]) if m else -1)
PY
  }
  back_to_start; seen 'content-desc="Clip start"' || { adb shell input tap 500 $SY; sleep 2; seen 'content-desc="Clip start"'; }; T0=$(total); XY=$(mid 'content-desc="Clip start"'); shot 19_edges
  if [ -n "$XY" ]; then
    adb shell input swipe $XY $((${XY% *} + 260)) ${XY#* } 1500; sleep 4; seen 'content-desc="Play"'; T1=$(total); shot 19_pulled; adb shell input tap $(mid 'content-desc="Undo"'); sleep 3; seen 'content-desc="Play"'; T2=$(total)
    [ "$T1" -lt "$T0" ] && [ "$T2" = "$T0" ] && say "landscape: the edge of the first video is pulled ($T0 -> $T1 s, and back)" || { say "landscape: the edge does NOT work ($T0 -> $T1 -> $T2 s)"; bad=1; }
  else say "landscape: NO edges on the chosen video"; bad=1; fi
  # the movie tools and the effects from outside
  tap 'content-desc="Done"'; sleep 1; back_to_start; shot 17_plain; ptap 'text="Movie"'; await 'text="Sound mixer"' 15 && say "Movie opens" || { say "Movie does NOT open"; bad=1; }; shot 17_movie
  for n in 1 2 3; do seen 'text="Night drama"' && break; adb shell input swipe 780 560 780 260 400; sleep 1; done; tap 'text="Night drama"'; sleep 2
  for n in 1 2 3; do seen 'text="2.39 : 1"' && break; adb shell input swipe 780 560 780 260 400; sleep 1; done; tap 'text="2.39 : 1"'; sleep 2; shot 17_bars
  for n in 1 2 3; do adb shell input keyevent BACK; sleep 2; seen 'text="Film look"' || break; done; seen 'text="Sound mixer"' && { adb shell input keyevent BACK; sleep 2; }; shot 17_looks; play 17_film "with a film look and bars" 45 150
  back_to_start; adb shell input tap $(mid 'content-desc="Undo"'); sleep 2; adb shell input tap $(mid 'content-desc="Undo"'); sleep 3; shot 17_undone          # the rest of the walk has the plain picture again
  ptap 'text="My effects"'; await 'text="Add from phone"' 15 && say "My effects opens" || { say "My effects does NOT open"; bad=1; }; shot 18_myfx; adb shell input keyevent BACK; sleep 2
  adb shell input tap 500 $SY; sleep 2; seen 'content-desc="Clip start"' || { adb shell input tap 500 $SY; sleep 2; }
  shot 20_before
  ptap 'text="Effects"'; tap 'text="4 Screens"'; sleep $((WAIT * 3)); shot 21_panel; tap 'content-desc="Done"'; sleep 2; shot 21_effect; look 20_before 21_effect "an effect"
  back_to_start; play 22_effect "with an effect" 45 150; shot 23_before
  ptap 'text="Original"'; sleep 2; ptap 'text="All"'; ptap 'Black &amp; White'; sleep 4; shot 23_filter; look 23_before 23_filter "a filter"
  ptap 'content-desc="Done"'; back_to_start; play 24_filter "with a filter" 45 150
  # a cut where the playhead is (in the middle of the timeline), and a transition on it: the panel plays the cut by itself
  # (a short way from the start the playhead is not in the middle yet: a finger pulls the time on)
  C=$(clock); [ "$C" -lt 5 ] && { adb shell input swipe $((CX + 300)) $SY $((CX - 300)) $SY 900; sleep $((WAIT * 2)); seen 'text="TRACKS"'; C=$(clock); }
  [ "$C" -gt 9 ] && { adb shell input swipe $((CX - 300)) $SY $((CX + 300)) $SY 900; sleep $((WAIT * 2)); seen 'text="TRACKS"'; C=$(clock); }          # (nor shortly before the end)
  ptap 'text="Split"'; sleep 3; shot 25_split
  for n in 1 2 3 4 5; do seen 'content-desc="Done"' && { adb shell input tap $(mid 'content-desc="Done"'); break; }; adb shell input swipe $PX $((PH * 30 / 100)) $PX $((PH * 60 / 100)) 300; sleep 1; done; sleep 2; adb shell input tap $CX $SY; await 'text="Zoom Swipe"' 20 || { say "NO transitions panel"; bad=1; }
  Q=$(mid 'text="Zoom Swipe"'); [ -n "$Q" ] && adb shell input tap ${Q% *} $((${Q#* } - 90)); sleep $((WAIT * 3)); shot 25_panel; tap 'content-desc="Done"'; sleep 2
  back_to_start; back_to_start; play 26_cut "over a cut with a transition at $C s" 45 150
fi

export_film
ending
exit $bad
