#!/usr/bin/env bash
# 6.9 check on the emulator: the new intro page by page, Home shelves, a liquid, fireworks, the jelly bean,
# Settings (frame-rate cap, About) and the demo beat. Screenshots and logs into c69/.
set -u
PKG=app.pulsify.v3
OUT=c69
mkdir -p $OUT
shot() { adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1; timeout 30 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
ui() { timeout 60 python3 ci/ui.py "$@" || true; }
adb wait-for-device
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
adb logcat -c
# stream the log live, so if the device dies we still have its last words
adb logcat -v time > $OUT/live_logcat.txt 2>&1 &
LCPID=$!
# the emulator's own launcher sometimes hangs and leaves an "isn't responding" box over everything: keep closing it
( while true; do adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1; adb shell am force-stop com.google.android.apps.nexuslauncher > /dev/null 2>&1; sleep 3; done ) &
DLGPID=$!
sleep 20
adb shell am start -n $PKG/app.pulsify.MainActivity > /dev/null 2>&1; sleep 8
shot i1_logo; sleep 0.5; shot i1_reel_a; sleep 0.4; shot i1_reel_b; sleep 0.7; shot i1_reel_c
ui tap "Next"; sleep 5; shot i2_touch_a
adb shell input tap 540 1150; sleep 1; adb shell input swipe 420 1150 700 900 400; sleep 1; shot i2_touch_b
ui tap "Jelly Bean"; sleep 5; shot i2_jelly
ui tap "Bot"; sleep 5; shot i2_bot
ui tap "Next"; sleep 3; shot i3_low; sleep 4; shot i3_charge_a; sleep 3; shot i3_charge_b; sleep 4; shot i3_music_a; sleep 3; shot i3_music_b
ui tap "Next"; sleep 2; shot i4_a; sleep 2; shot i4_lock; sleep 3; shot i4_unlock; sleep 3; shot i4_swipe1; sleep 3; shot i4_swipe2
ui tap "Next"; sleep 3; shot i5_pick
ui tap "Pick your first Screen Pal"; sleep 1; shot i5_nudge
ui tap "Droppy"; sleep 1; shot i5_picked
ui tap "Start with Droppy"; sleep 4; shot p1_perms
ui tap "Skip for now"; sleep 1; ui tap "Skip for now"; sleep 1; ui tap "Skip for now"; sleep 1; ui tap "Skip for now"; sleep 1; ui tap "Continue"; sleep 6
shot h1_home
for k in 1 2 3 4 5 6 7 8; do adb shell input swipe 540 1900 540 700 500; sleep 2; shot h2_scroll_$k; done
ui tap "Liquid Obsidian"; sleep 6; shot l1_obsidian_idle
adb shell input tap 540 900; sleep 0.4; shot l2_obsidian_tap; sleep 1.2; shot l3_obsidian_after; sleep 3; shot l4_obsidian_rest
ui tap "Honey"; sleep 4; adb shell input swipe 300 900 800 1100 600; sleep 0.5; shot l5_honey
ui tap "Watercolors"; sleep 4; adb shell input tap 400 900; adb shell input tap 700 1100; sleep 1; shot l6_water
ui tap "Liquid Fire"; sleep 4; adb shell input tap 540 1000; sleep 0.5; shot l7_fire
ui tap "Deep Water"; sleep 4; adb shell input tap 540 1000; sleep 0.8; shot l8_deep
adb shell input keyevent KEYCODE_BACK; sleep 3
ui tap "Golden Night"; sleep 5; shot f1_idle; adb shell input swipe 200 700 900 800 700; sleep 0.6; shot f2_drag; sleep 1.5; shot f3_after
ui tap "Sound"; sleep 2; ui tap "Demo beat"; sleep 3; shot f4_demo
adb shell dumpsys audio | grep -i -m5 "player\|state:started" > $OUT/audio.txt 2>&1
adb shell input keyevent KEYCODE_BACK; sleep 3
for k in 1 2 3 4 5 6 7 8; do adb shell input swipe 540 700 540 1900 300; done; sleep 2
ui tap "Jelly Bean"; sleep 6; shot j1_jelly; adb shell input tap 540 1500; sleep 1; shot j2_jelly_tap
adb shell input keyevent KEYCODE_BACK; sleep 3
for k in 1 2 3 4 5 6 7 8; do adb shell input swipe 540 700 540 1900 300; done; sleep 2
ui tap "Settings"; sleep 3; shot s1_settings
adb shell input swipe 540 1900 540 500 400; sleep 1; adb shell input swipe 540 1900 540 500 400; sleep 2; shot s2_about
ui tap "40 fps"; sleep 1; shot s3_fps
timeout 60 adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null
timeout 60 adb logcat -d -s Pulsify:V AndroidRuntime:E > $OUT/pulsify.txt 2>/dev/null
timeout 30 adb shell run-as $PKG cat files/last_crash.txt > $OUT/app_crash.txt 2>/dev/null || true
timeout 30 adb shell run-as $PKG cat files/gl_notes.txt > $OUT/gl_notes.txt 2>/dev/null || true
grep -c "FATAL EXCEPTION\|Fatal signal" $OUT/crash.txt > $OUT/crash_count.txt 2>/dev/null || true
kill $LCPID $DLGPID 2>/dev/null; pkill -P $$ 2>/dev/null; true
