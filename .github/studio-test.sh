#!/usr/bin/env bash
# Runs on the emulator. Each test runs in its own process, so a crash in one does not hide the others.
adb install -r -g app/build/outputs/apk/debug/*.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/*.apk
adb shell settings put secure immersive_mode_confirmations confirmed
# the emulator's home screen app sometimes stops answering; its popup then covers the app under test
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true
failed=0
: > test.log
: > crash.txt
tests=""
for class in StudioSmokeTest StudioToolsTest StudioTouchTest StudioSettingsTest StudioTimelineTest; do
  for t in $(grep -A1 '@Test' app/src/androidTest/java/com/clipverse/app/$class.kt | grep -o 'fun [A-Za-z0-9_]*' | cut -d' ' -f2); do
    tests="$tests $class#$t"
  done
done
# opening the editor is run again at the end: it must open every time
for test in $tests StudioSmokeTest#opensAndDraws StudioSmokeTest#opensAndDraws; do
    class=${test%#*}
    t=${test#*#}
    echo "===== $class#$t" | tee -a test.log
    for try in 1 2; do
      adb logcat -c || true
      adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
      out=$(timeout 600 adb shell am instrument -w -r -e class com.clipverse.app.$class#$t com.clipverse.app.test/androidx.test.runner.AndroidJUnitRunner)
      echo "$out" >> test.log
      echo "$out" | grep -q '^OK (' && break
      # a stuck test must not keep running behind the next one
      timeout 60 adb shell am force-stop com.clipverse.app || true
      echo "FAILED $class#$t (try $try)"
      { echo "===== $class#$t (try $try)"; echo "$out" | grep -E 'stack=|shortMsg|at com.clipverse' | head -30; timeout 60 adb logcat -d -b crash | tail -80;
        timeout 60 adb logcat -d | grep -E 'FATAL|DEBUG |Fatal signal|lowmemory|lmkd|Killing [0-9]+:com.clipverse|clipverse.*(died|crash)|Force stopping com.clipverse|Crash of app|ANR in com.clipverse' | tail -60; } | tee -a crash.txt
      # the emulator sometimes kills the app with Google Play services; a real fault fails twice
      if [ $try = 2 ]; then failed=$((failed + 1)); else echo "===== $class#$t again" | tee -a test.log; sleep 5; fi
    done
done
for f in studio captions urdu auto_captions tts tools_timeline stickers effects_grid more_menu touch big portrait portrait_effects portrait_big picker picker_land vfx settings timeline_mix matte clip_bar group_pick group_bar clip_settings adjustment sequences failed; do adb pull /sdcard/$f.png $f.png || true; done
for f in samples.png looks.png nastaleeq.png report.txt; do adb shell run-as com.clipverse.app ls files/$f >/dev/null 2>&1 && adb exec-out run-as com.clipverse.app cat files/$f > $f; done
cat report.txt || true
echo "failed tests: $failed"
test $failed -eq 0
