#!/usr/bin/env bash
# Opens ClipVerse Browser on the emulator and takes screenshots.
A=com.clipverse.browser
adb install -r -g DeskBrowser.apk
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell monkey -p $A -c android.intent.category.LAUNCHER 1
sleep 12
adb exec-out screencap -p > look_home.png
adb shell settings put system user_rotation 1
sleep 6
adb exec-out screencap -p > look_home_land.png
adb shell settings put system user_rotation 0
sleep 4
# the "use your computer" page of developer.mi.com should go to the real site in desktop mode
adb shell am start -a android.intent.action.VIEW -d "https://global.developer.mi.com/mobile" $A
sleep 30
adb exec-out screencap -p > look_mi.png
adb shell dumpsys window | grep -E "mCurrentFocus" > look.log
# a video: the download button on it, then tap it (found in the screen's layout dump)
adb shell am start -a android.intent.action.VIEW -d "https://www.w3schools.com/html/mov_bbb.mp4" $A
sleep 20
adb exec-out screencap -p > look_video.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
box=$(grep -o 'text="⬇"[^>]*bounds="[^"]*"' ui.xml | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
echo "download button: $box" >> look.log
if [ -n "$box" ]; then
  set -- $box
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 3
  adb exec-out screencap -p > look_video_list.png
  adb shell input keyevent KEYCODE_BACK
fi
# the app icon in the app list
adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell input swipe 540 2000 540 400 300
sleep 4
adb exec-out screencap -p > look_icon.png
adb logcat -d | grep -iE "AndroidRuntime|FATAL" | tail -30 >> look.log
true
