#!/bin/sh
# Part of a walk: the page Notifications, an example, its button, and the real job on the next evening. Needs walk-lib.sh and
# "settings put global clipverse_try_notes 1" before the first start of the app (else a computer that tries a version gets no note).
notes() { adb shell dumpsys notification --noredact 2>/dev/null | tr -d '\r' | grep -A60 "NotificationRecord.*pkg=$P " ; }
there() { notes | grep -q "clipverse_picks"; }
words() { notes | grep -m2 -E 'android.title=|android.text=' | sed 's/.*String (//; s/)$//' | tr '\n' '|'; }
jobs() { adb shell dumpsys jobscheduler | tr -d '\r' | grep -E "JOB #.*$P/androidx.work"; }
tapnote() { for t in 'A video you may like' 'new videos on ClipVerse'; do if seen "$t"; then X=$(mid "$t"); [ -n "$X" ] && { adb shell input tap $X; return 0; }; fi; done; return 1; }

tap 'text="My Verse"'; sleep 3; tap 'content-desc="Settings"'; await 'text="Notifications"' 20; shot 12_settings; tap 'text="Notifications"'; await 'See an example' 20 && say "the page Notifications is there" || { say "NO page Notifications"; bad=1; }; sleep 1; shot 13_notes
tap 'See an example'; i=0; while [ $i -lt 20 ]; do there && break; i=$((i + 1)); sleep 2; done
[ $i -lt 20 ] && say "the example came after about $((i * 2)) seconds: $(words)" || { say "NO example"; bad=1; }
adb shell cmd statusbar expand-notifications; sleep 4; shot 14_shade; seen 'Turn these off' && say "the button to turn them off is there" || say "the button is not on the screen"
tapnote && { sleep 8; shot 16_opened; front | grep -q "$P" && ! seen 'text="Notifications"' && say "a tap opens the video" || { say "a tap does NOT open the video"; bad=1; }; } || { say "the note is NOT in the list"; bad=1; }
there && { say "the note did NOT go away"; bad=1; } || say "the note is gone after the tap"

adb shell input keyevent HOME; sleep 3; J=$(jobs | head -1 | tr -s ' '); ID=$(echo "$J" | sed -n 's/.*JOB #[^/]*\/\([0-9]*\).*/\1/p'); [ -n "$ID" ] && say "the job of the next day waits (number $ID)" || { say "NO job waits"; adb shell dumpsys jobscheduler | tr -d '\r' | grep -F "$P" | head -5; bad=1; }
adb shell dumpsys jobscheduler | tr -d '\r' | grep -A45 -E "JOB #.*$P/androidx.work" | grep -E "atency|earliest" | head -2
# a day later, twenty past seven in the evening in Karachi (14:20 UTC)
adb root >/dev/null 2>&1; sleep 5; adb wait-for-device; adb shell settings put global auto_time 0; adb shell settings put global auto_time_zone 0; adb shell service call alarm 3 s16 Asia/Karachi >/dev/null; sleep 1; adb shell date -u "$(date -u -d '+1 day' +%m%d)1420$(date -u -d '+1 day' +%Y)" >/dev/null; sleep 3; say "the phone's clock: $(adb shell date | tr -d '\r')"
adb shell am kill $P; sleep 1; [ -n "$ID" ] && adb shell cmd jobscheduler run -f $P "$ID"; i=0; while [ $i -lt 25 ]; do there && break; i=$((i + 1)); sleep 2; done
[ $i -lt 25 ] && say "the note of the next day came by itself: $(words)" || { say "NO note of the next day"; adb logcat -d | grep -E "WM-|DailyNote|JobScheduler" | tail -25 | cut -c1-220; bad=1; }
adb shell cmd statusbar expand-notifications; sleep 4; shot 17_next_day
[ -n "$(jobs)" ] && say "and the job of the day after waits" || { say "NO job for the day after"; bad=1; }
if seen 'Turn these off'; then tap 'Turn these off' 6; sleep 3; shot 18_off; there && { say "Turn these off: the note is STILL there"; bad=1; } || say "Turn these off: the note is gone"; fi
adb shell cmd statusbar collapse; sleep 1; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6; tap 'text="My Verse"'; sleep 3; tap 'content-desc="Settings"'; await 'text="Notifications"' 20; shot 19_settings_off; seen 'Everything is off' && say "Settings says that it is off" || { say "Settings does NOT say that it is off"; bad=1; }
