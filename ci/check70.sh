#!/usr/bin/env bash
# 7.0 check: the new Reaper (idle, tap the floor, long swipe, fireball while charging, dance), the Gloop Gang wobble,
# Peachy / Kiwi taps (no touch marks), then the release build: Home and the Studio, no crash.
set -u
PKG=app.pulsify.v3
OUT=c69
mkdir -p $OUT
shot() { timeout 30 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
adb wait-for-device
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
adb logcat -c
adb logcat -v time > $OUT/live_logcat.txt 2>&1 &
LCPID=$!
sleep 15
start() { adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/app.pulsify.MainActivity --ez portrait true "$@" > /dev/null 2>&1; }
# Reaper
adb shell dumpsys battery unplug
start --ei char 6 --ei style 0; sleep 10; shot reaper_a
adb shell input tap 300 1700; sleep 3; shot reaper_b_tapfloor
adb shell input swipe 900 1500 150 1250 350; sleep 1.2; shot reaper_c_swipe_mid; sleep 3; shot reaper_d_swipe_end
adb shell input tap 540 1300; sleep 1; shot reaper_e_tapbody
start --ei char 6 --ei style 0 --es trick fireball --ei trickAt 3; sleep 9; shot reaper_f_fireball
adb shell input swipe 200 1400 800 1300 300; sleep 4; shot reaper_g_fireball_swipe
start --ei char 6 --ei style 0 --es trick dance --ei trickAt 3; sleep 7; shot reaper_h_dance; sleep 3; shot reaper_i_dance2
# Gloop Gang: fling one
start --ei char 9 --ei coat 1; sleep 8; shot gloop_a
adb shell input swipe 540 1300 900 900 150; sleep .3; shot gloop_b; sleep .4; shot gloop_c; sleep 2; shot gloop_d
# Peachy and Kiwi: tap empty space, there must be no ring under the finger
start --ei char 1 --ei style 1 --ei env 0; sleep 8; adb shell input tap 200 600; sleep .25; shot peachy_tap
start --ei char 4 --ei style 0 --ei env 0; sleep 8; adb shell input tap 200 600; sleep .25; shot kiwi_tap
timeout 60 adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null
timeout 60 adb logcat -d -s Pulsify:V AndroidRuntime:E > $OUT/pulsify.txt 2>/dev/null
timeout 30 adb shell run-as $PKG cat files/gl_notes.txt > $OUT/gl_notes.txt 2>/dev/null || true
timeout 30 adb shell dumpsys meminfo $PKG > $OUT/meminfo_debug.txt 2>/dev/null || true
# the release build (minified): Home, scroll, a pal in the Studio
adb uninstall $PKG > /dev/null 2>&1
adb install -r -g pulsify-v3-release.apk > $OUT/install_release.txt 2>&1
adb logcat -c
adb shell am start -n $PKG/app.pulsify.MainActivity > /dev/null 2>&1; sleep 12; shot rel_a_start
adb shell input tap 540 2000; sleep 3; shot rel_b
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input swipe 540 1800 540 500 400; sleep 2; shot rel_c_home_scroll
adb shell input swipe 540 1800 540 500 400; sleep 2; shot rel_d_home_scroll2
timeout 30 adb shell dumpsys gfxinfo $PKG > $OUT/gfxinfo_release.txt 2>/dev/null || true
timeout 30 adb shell dumpsys meminfo $PKG > $OUT/meminfo_release.txt 2>/dev/null || true
timeout 60 adb logcat -d -b crash > $OUT/crash_release.txt 2>/dev/null
grep -c "FATAL EXCEPTION\|Fatal signal" $OUT/crash.txt $OUT/crash_release.txt > $OUT/crash_count.txt 2>/dev/null || true
kill $LCPID 2>/dev/null; true
