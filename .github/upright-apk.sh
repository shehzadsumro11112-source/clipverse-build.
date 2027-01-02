#!/bin/sh
# Runs on the emulator host. The Pro Editor in the finished, shrunk app the way it opens since 5.11: upright, with the playhead in the middle. Everything is done with a finger
# from outside: the time, the edges of a clip, a cut with a transition, a clip that is carried to another place, a layer, a filter, an effect, the big picture, the way back, an export.
. .github/editor-lib.sh
new_project; await 'text="Captions"' 60 && say "the editor is open" || { say "NO editor"; bad=1; shot 03_noeditor; }
sleep 4; shot 30_open; seen 'content-desc="Add clip"'; WH=$(page); W=${WH% *}; H=${WH#* }; [ "$W" -lt "$H" ] && say "it opens upright" || { say "it does NOT open upright ($WH)"; bad=1; }
DP=$((W / 36)); [ "$W" = 720 ] && DP=20; [ "$(adb shell wm density | tail -1 | tr -dc 0-9)" = 280 ] && DP=17          # ten dp in pixels
S=$((DP * 64 / 10)); MID=$((W / 2))                                                                                   # one second and the playhead on the page
strip() { mid 'content-desc="Add clip"' | cut -d' ' -f2; }
SY=$(strip); [ -n "$SY" ] || { say "NO timeline"; bad=1; SY=$((H * 65 / 100)); }
total() { python3 - <<'PY'
import re
m = re.search(r'text="\d\d:\d\d / (\d\d):(\d\d)"', open('u.xml', encoding='utf-8', errors='ignore').read()); print(int(m[1]) * 60 + int(m[2]) if m else -1)
PY
}
# the finger moves the time: from <x> to <x> on the first track
pull() { adb shell input swipe $1 $SY $2 $SY ${3:-900}; sleep 1; }
# a thrown track runs on for a moment: wait until it stands
stands() { _a=-2; for _n in 1 2 3 4 5 6; do sleep 1; seen 'content-desc="Play"'; _b=$(grep -o 'content-desc="Clip end"[^>]*' u.xml | head -1)$(clock); [ "$_a" = "$_b" ] && return 0; _a=$_b; done; }
# (on the ruler above the first track: a finger that comes down on a white edge pulls it, and that is right)
RY=$((SY - DP * 49 / 10))
start() { for _s in 1 2 3 4; do adb shell input swipe $((W / 6)) ${1:-$RY} $((W * 5 / 6)) ${1:-$RY} 160; done; stands; [ "$(clock)" = 0 ]; }
finish() { for _s in 1 2 3 4 5 6 7 8; do adb shell input swipe $((W * 5 / 6)) $RY $((W / 6)) $RY 160; done; stands; }

play 31_one "upright, one video" 90 300
start && say "a finger brings the time back to the start" || { say "the time does NOT go back to the start ($(clock) s)"; bad=1; }

# the edges: two seconds away at the beginning, back again, two seconds away at the end
T0=$(total); tap 'text="Edit"'; await 'content-desc="Clip start"' 12 || { say "NO edge to pull"; bad=1; }; shot 32_chosen
XY=$(mid 'content-desc="Clip start"'); adb shell input swipe $XY $((${XY% *} + 2 * S)) ${XY#* } 1500; sleep 4; seen 'content-desc="Play"'; T1=$(total); shot 33_start_pulled
adb shell input tap $(mid 'content-desc="Undo"'); sleep 3; seen 'content-desc="Play"'; T2=$(total)
[ "$T1" -lt "$T0" ] && [ "$T1" -ge $((T0 - 4)) ] && [ "$T2" = "$T0" ] && say "the left edge: $T0 -> $T1 s, and back ($T2 s)" || { say "the left edge does NOT work: $T0 -> $T1 -> $T2 s"; bad=1; }
finish; await 'content-desc="Clip end"' 8 || { say "NO right edge"; bad=1; }
XY=$(mid 'content-desc="Clip end"'); [ -n "$XY" ] && adb shell input swipe $XY $((${XY% *} - 2 * S)) ${XY#* } 1500; sleep 4; seen 'content-desc="Play"'; T1=$(total); shot 34_end_pulled
adb shell input tap $(mid 'content-desc="Undo"'); sleep 3; seen 'content-desc="Play"'; T2=$(total)
[ "$T1" -lt "$T0" ] && [ "$T1" -ge $((T0 - 4)) ] && [ "$T2" = "$T0" ] && say "the right edge: $T0 -> $T1 s, and back ($T2 s)" || { say "the right edge does NOT work: $T0 -> $T1 -> $T2 s"; bad=1; }

# quick throws back to the start while the clip is still chosen: an edge that passes under the finger must not be caught
start $SY; T3=$(total); [ "$T3" = "$T0" ] && say "quick throws leave the clip alone" || { say "a quick throw PULLED AN EDGE: $T0 -> $T3 s"; bad=1; }

# a cut where the playhead is, the white button on it, a transition
pull $((W * 9 / 10)) $((W * 9 / 10 - 5 * S)) 2000; seen 'content-desc="Play"'; C=$(clock); seen 'text="Split"' || tap 'text="Edit"'; tap 'text="Split"'; sleep 3; tap 'content-desc="Done"'; sleep 1; shot 35_split
tap 'content-desc="Add transition"'; await 'text="Zoom Swipe"' 20 || { say "NO transitions"; bad=1; }; Q=$(mid 'text="Zoom Swipe"'); [ -n "$Q" ] && adb shell input tap ${Q% *} $((${Q#* } - 90)); sleep $((WAIT * 3)); shot 36_transition
adb shell input keyevent BACK; sleep 2; seen 'content-desc="Transition Zoom Swipe"' && say "a transition on the cut at $C s" || { say "NO transition on the cut"; bad=1; shot 36_none; }

# a clip that is held goes to another place (and back with Undo)
if [ "$SDK" -ge 29 ]; then
  XY=$(mid 'content-desc="Transition Zoom Swipe"'); CX=${XY% *}; [ -n "$CX" ] || CX=$MID
  adb shell input draganddrop $((CX - 3 * DP * 2)) $SY $((CX + 8 * DP)) $SY 2500; sleep 4; shot 37_carried
  adb shell "cat /data/data/$P/files/breadcrumbs.txt" >/dev/null 2>&1; seen 'content-desc="Transition Zoom Swipe"' && { say "the held clip did NOT move"; bad=1; } || say "a held clip goes to another place"
  adb shell input tap $(mid 'content-desc="Undo"'); sleep 3; seen 'content-desc="Transition Zoom Swipe"' && say "Undo brings it back" || { say "Undo does NOT bring it back"; bad=1; }
  seen 'content-desc="Done"' && { adb shell input tap $(mid 'content-desc="Done"'); sleep 1; }
fi

# a layer, two seconds after the start
start; pull $((W * 9 / 10)) $((W * 9 / 10 - 2 * S)) 1500; tap 'text="Overlay"'; tap 'text="Add overlay"'; await 'text="00:09"' 30; tap 'text="00:09"'; tap 'text="Add (1)"'; await 'text="Overlay  ' 40 && say "the layer lies on its track" || { say "NO layer"; bad=1; }
sleep 3; shot 38_layer; tap 'content-desc="Done"'; start; play 39_two "upright, two layers" 90 300

# a filter and an effect: they have to be seen, and it has to play
look2() { D=$(changed "apk_$1.png" "apk_$2.png" $((VX - 90)) $((VY - 340)) $((VX + 90)) $((VY - 60)) ${WH% *}); if [ "${D:-0}" -ge 25 ]; then say "$3: seen in the preview ($D %)"; else say "$3: NOT seen in the preview ($D %)"; bad=1; fi; }
start; sleep 2; shot 40_before; WH=$(page); tap 'text="Effects"'; tap 'text="Video effects"'; tap 'text="4 Screens"'; sleep $((WAIT * 3)); tap 'content-desc="Done"'; sleep 2; start; sleep 3; shot 41_effect; look2 40_before 41_effect "an effect"
seen 'content-desc="Done"' && { adb shell input tap $(mid 'content-desc="Done"'); sleep 1; }; play 42_effect "with an effect" 90 300
start; sleep 2; shot 43_before; X=0; while ! seen 'text="Filters"' && [ $X -lt 4 ]; do adb shell input swipe $((W * 9 / 10)) $((H - 3 * DP)) $((W / 3)) $((H - 3 * DP)) 300; sleep 1; X=$((X + 1)); done
tap 'text="Filters"'; tap 'text="All"'; i=0; while ! seen 'Black &amp; White' && [ $i -lt 6 ]; do adb shell input swipe $MID $((H * 85 / 100)) $MID $((H * 65 / 100)) 400; sleep 1; i=$((i + 1)); done
tap 'Black &amp; White'; sleep 4; tap 'content-desc="Done"'; sleep 3; shot 44_filter; look2 43_before 44_filter "a filter"
seen 'content-desc="Done"' && { adb shell input tap $(mid 'content-desc="Done"'); sleep 1; }; play 45_filter "with a filter" 90 300

# the big picture and back; every part of the bar at the bottom opens and closes
tap 'content-desc="Big preview"'; sleep 3; shot 46_big; whole apk_46_big.png 13 && say "the big picture shows the whole frame" || { say "the big picture is CUT OFF"; bad=1; }; seen 'content-desc="Add clip"' && { say "the big picture does NOT open"; bad=1; } || say "the big picture opens"; adb shell input keyevent BACK; sleep 2; seen 'content-desc="Add clip"' || { say "NO way back from the big picture"; bad=1; }
for k in Audio:Record Text:Templates Effects:Transitions; do tap "text=\"${k%:*}\""; await "text=\"${k#*:}\"" 8 && say "${k%:*} opens" || { say "${k%:*} does NOT open"; bad=1; }; adb shell input keyevent BACK; sleep 1; done
seen 'text="Captions"' || { say "NO first level of the bar"; bad=1; }

[ "$SDK" -ge 29 ] || EXPORT=0          # (the film of the old Android is looked at in the other walk)
export FILM_AT=3.2                    # after the layer has come (2 s) and before the cut (4 to 6 s): only the first clip has the filter
export_film
SHOW_PROJECT=; [ "$SDK" -ge 29 ] || SHOW_PROJECT=1
ending
exit $bad
