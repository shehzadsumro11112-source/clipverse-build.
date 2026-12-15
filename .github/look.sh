#!/usr/bin/env bash
# Opens ClipVerse Browser (GeckoView) on the emulator and takes screenshots.
A=com.clipverse.browser
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1; }
center() { set -- $(echo "$1" | grep -o '[0-9]\+' | tr '\n' ' '); echo "$(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))"; }
tap_text() {
  dump
  local b=$(grep -o "<node[^>]*text=\"$1\"[^>]*>" ui.xml | head -1 | grep -o 'bounds="[^"]*"')
  [ -z "$b" ] && return 1
  adb shell input tap $(center "$b")
}
close_popups() { tap_text "Wait" && echo "closed a not-responding popup" >> look.log; true; }

: > look.log
adb install -r -g ClipVerse-Browser-emulator.apk || echo "INSTALL FAILED" >> look.log
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
sleep 40
close_popups
adb shell monkey -p $A -c android.intent.category.LAUNCHER 1
sleep 5
# the emulator's own launcher keeps freezing ("isn't responding") and its popup steals the typing
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher >/dev/null 2>&1 || true
adb shell settings put global anr_show_background 0
sleep 20
close_popups
adb exec-out screencap -p > look_home.png

# Google sign-in inside the browser: an email that does not exist must get "Couldn't find" (not "not secure")
adb shell am start -a android.intent.action.VIEW -d "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmyaccount.google.com%2F" $A
sleep 35
close_popups
adb exec-out screencap -p > look_google.png
dump
box=$(grep -o '<node[^>]*class="android.widget.EditText"[^>]*>' ui.xml | grep -v 'etAddress\|etHomeSearch' | head -1 | grep -o 'bounds="[^"]*"')
echo "email box: $box" >> look.log
if [ -n "$box" ]; then
  close_popups
  adb shell input tap $(center "$box")
  sleep 4
  adb shell input text "clipverse.gecko.test.7781@gmail.com"
  sleep 4
  adb exec-out screencap -p > look_google_typed.png
  dump
  echo "--- after typing:" >> look.log
  grep -o 'text="[^"]*gmail[^"]*"' ui.xml >> look.log
  tap_text "Next" || adb shell input keyevent KEYCODE_ENTER
  sleep 20
fi
adb exec-out screencap -p > look_google_next.png
dump
echo "--- google page text:" >> look.log
grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' | head -30 >> look.log

# developer.mi.com/mobile must go to the real site in desktop mode
adb shell am start -a android.intent.action.VIEW -d "https://global.developer.mi.com/mobile" $A
sleep 35
close_popups
adb exec-out screencap -p > look_mi.png
dump
echo "--- mi page text:" >> look.log
grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' | head -15 >> look.log

# a page with a dropdown (<select>)
adb shell am start -a android.intent.action.VIEW -d "https://www.w3schools.com/tags/tag_select.asp" $A
sleep 30
adb exec-out screencap -p > look_select_page.png

adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: (java|kotlin|Caused)|GeckoView.*(Error|Crash)" | tail -40 >> look.log
true
