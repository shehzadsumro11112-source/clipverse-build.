#!/usr/bin/env bash
# Opens Google sign-in in the GeckoView browser, types an email that does not exist and presses Next.
# Allowed browser  -> "Couldn't find your Google Account"
# Blocked browser  -> "Couldn't sign you in / This browser or app may not be secure"
A=com.clipverse.geckotest
adb install -r -g GeckoTest-emulator.apk
adb shell monkey -p $A -c android.intent.category.LAUNCHER 1
sleep 40
adb exec-out screencap -p > g_1_login.png
adb shell input text "clipverse.gecko.test.7781@gmail.com"
sleep 2
adb exec-out screencap -p > g_2_typed.png
adb shell input keyevent KEYCODE_ENTER
sleep 15
adb exec-out screencap -p > g_3_after_next.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' | head -40 > g.log
adb logcat -d | grep -iE "FATAL|AndroidRuntime: " | tail -20 >> g.log
true
