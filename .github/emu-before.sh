#!/bin/sh
# Optional: runs on the emulator host before the phone tests (see GooglePhoneTest). Android's own sign-in needs these parts; on some phones they are missing or do nothing.
adb root; sleep 5; adb wait-for-device
adb shell pm disable com.google.android.gms/.auth.api.credentials.credman.service.GoogleIdService 2>&1 | sed 's/^/CHECK before: /'
sleep 5
