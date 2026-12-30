#!/bin/sh
# Only the notifications, in the finished, shrunk app (see notes-part.sh).
. .github/walk-lib.sh
adb install -r -g "$APK" || exit 1
adb logcat -G 8M; adb logcat -c; karachi; adb shell wm size 720x1560; adb shell wm density 320; sleep 4
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; await 'content-desc="Like"' 60 && say "the feed is there" || { say "NO feed"; bad=1; }; sleep 6
. .github/notes-part.sh
adb logcat -d | grep -v "FATAL EXCEPTION: FinalizerWatchdogDaemon" > all.log
if grep -A25 "FATAL EXCEPTION" all.log | grep -q "Process: $P"; then say "CRASH:"; grep -A40 "FATAL EXCEPTION" all.log | head -90; bad=1; else say "no crash"; fi
exit $bad
