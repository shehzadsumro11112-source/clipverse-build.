#!/bin/sh
# An old emulator sometimes starts Android before it has told it how much memory an app may use. Then every app gets 16 MB, no phone is like that, and apps (even Android itself) die
# of it. The number has come by now: Android is started once more.
[ "$(adb shell getprop ro.build.version.sdk | tr -dc 0-9)" -lt 34 ] || exit 0
adb root >/dev/null 2>&1; sleep 4; adb wait-for-device
H=$(adb shell getprop dalvik.vm.heapsize | tr -d '\r'); [ -n "$H" ] || { H=512m; adb shell setprop dalvik.vm.heapsize $H; }
adb shell stop; sleep 3; adb shell setprop sys.boot_completed 0; adb shell start
i=0; while [ $i -lt 90 ] && [ "$(adb shell getprop sys.boot_completed | tr -dc 0-9)" != 1 ]; do sleep 2; i=$((i + 1)); done; sleep 10
adb shell input keyevent 82
echo "memory for an app: $H (Android was there again after $((i * 2)) seconds)"
