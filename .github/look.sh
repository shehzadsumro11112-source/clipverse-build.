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
# a page with a video: the download button and the list of videos
adb shell am start -a android.intent.action.VIEW -d "https://www.w3schools.com/html/html5_video.asp" $A
sleep 25
adb exec-out screencap -p > look_video.png
# the menu
adb shell input keyevent KEYCODE_MENU
sleep 2
# the app icon in the app list
adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell input swipe 540 2000 540 400 300
sleep 4
adb exec-out screencap -p > look_icon.png
adb logcat -d | grep -iE "AndroidRuntime|FATAL" | tail -30 >> look.log
true
