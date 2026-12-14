#!/usr/bin/env bash
# Runs on the emulator. Each test runs in its own process, so a crash in one does not hide the others.
adb install -r -g app/build/outputs/apk/debug/*.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/*.apk
adb shell settings put secure immersive_mode_confirmations confirmed
failed=0
: > test.log
: > crash.txt
for class in StudioSmokeTest StudioToolsTest; do
  for t in $(grep -A1 '@Test' app/src/androidTest/java/com/clipverse/app/$class.kt | grep -o 'fun [A-Za-z0-9_]*' | cut -d' ' -f2); do
    echo "===== $class#$t" | tee -a test.log
    adb logcat -c || true
    out=$(timeout 600 adb shell am instrument -w -r -e class com.clipverse.app.$class#$t com.clipverse.app.test/androidx.test.runner.AndroidJUnitRunner)
    echo "$out" >> test.log
    if ! echo "$out" | grep -q '^OK ('; then
      failed=$((failed + 1))
      # a stuck test must not keep running behind the next one
      timeout 60 adb shell am force-stop com.clipverse.app || true
      echo "FAILED $class#$t"
      { echo "===== $class#$t"; echo "$out" | grep -E 'stack=|shortMsg|at com.clipverse' | head -30; timeout 60 adb logcat -d -b crash | tail -80;
        timeout 60 adb logcat -d | grep -E 'AndroidRuntime|DEBUG |libc |Fatal signal|lowmemory|am_kill|am_crash|ANR in|StudioGl' | tail -80; } | tee -a crash.txt
    fi
  done
done
for f in studio captions urdu auto_captions tts tools_timeline stickers effects_grid more_menu failed; do adb pull /sdcard/$f.png $f.png || true; done
for f in samples.png looks.png report.txt; do adb shell run-as com.clipverse.app ls files/$f >/dev/null 2>&1 && adb exec-out run-as com.clipverse.app cat files/$f > $f; done
cat report.txt || true
echo "failed tests: $failed"
test $failed -eq 0
