#!/usr/bin/env bash
# Opens Google sign-in in the GeckoView browser, types an email that does not exist and presses Next.
# Allowed browser  -> "Couldn't find your Google Account"
# Blocked browser  -> "Couldn't sign you in / This browser or app may not be secure"
A=com.clipverse.geckotest
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1; }
center() { set -- $(echo "$1" | grep -o '[0-9]\+' | tr '\n' ' '); echo "$(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))"; }
tap_text() {
  dump
  local b=$(grep -o "<node[^>]*text=\"$1\"[^>]*>" ui.xml | head -1 | grep -o 'bounds="[^"]*"')
  [ -z "$b" ] && return 1
  adb shell input tap $(center "$b")
}
close_popups() { tap_text "Wait" && echo "closed a not-responding popup" >> g.log; tap_text "Close app" >/dev/null 2>&1; true; }

: > g.log
adb install -r -g GeckoTest-emulator.apk
sleep 45
close_popups
adb shell monkey -p $A -c android.intent.category.LAUNCHER 1
sleep 45
close_popups
adb exec-out screencap -p > g_1_login.png
# the second text box on screen is Google's email box (the first is the address bar)
dump
box=$(grep -o '<node[^>]*class="android.widget.EditText"[^>]*>' ui.xml | sed -n 2p | grep -o 'bounds="[^"]*"')
echo "email box: $box" >> g.log
if [ -n "$box" ]; then adb shell input tap $(center "$box"); else adb shell input tap 540 907; fi
sleep 2
adb shell input text "clipverse.gecko.test.7781@gmail.com"
sleep 2
adb exec-out screencap -p > g_2_typed.png
tap_text "Next" || adb shell input keyevent KEYCODE_ENTER
sleep 20
close_popups
adb exec-out screencap -p > g_3_after_next.png
dump
grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' | head -40 >> g.log
true
