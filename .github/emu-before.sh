#!/bin/sh
# Optional: runs on the emulator host before the phone tests (see GooglePhoneTest). Android's own sign-in needs these parts; on some phones they are missing or do nothing.
adb root; sleep 5; adb wait-for-device
for p in com.android.credentialmanager com.google.android.credentialmanager; do adb shell pm disable $p 2>&1 | sed 's/^/CHECK before: /' | cut -c1-200; done
sleep 5
