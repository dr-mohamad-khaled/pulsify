#!/usr/bin/env bash
# 7.5 check: Boo, the ghost rebuilt from the owner's painting: idle, eyes on a finger, BOO, sleep, vanish, summon, swipe.
set -u
PKG=app.pulsify.v3
OUT=c69
mkdir -p $OUT
shot() { timeout 30 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
adb wait-for-device
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
adb logcat -c
adb logcat -v time > $OUT/live_logcat.txt 2>&1 &
LCPID=$!
sleep 15
start() { adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/app.pulsify.MainActivity --ez portrait true "$@" > /dev/null 2>&1; }
adb shell dumpsys battery unplug
start --ei char 17 --ei style 0; sleep 8; shot boo_a_idle; sleep 3; shot boo_b_idle2
adb shell input swipe 150 600 160 610 2500 & SW=$!; sleep 1.5; shot boo_c_look_up_left; wait $SW
start --ei char 17 --ei style 0 --es trick boo --ei trickAt 3; sleep 3.3; shot boo_d_scare; sleep .5; shot boo_e_scare2; sleep 2; shot boo_f_after
start --ei char 17 --ei style 0 --es trick lurk --ei trickAt 2; sleep 3.2; shot boo_g_lurk1; sleep 1.2; shot boo_g_lurk2; sleep 1.5; shot boo_g_lurk3
start --ei char 17 --ei style 0 --es trick vanish --ei trickAt 2; sleep 4.5; shot boo_h_vanish; sleep 2.5; shot boo_i_vanish_boo
start --ei char 17 --ei style 3 --ei coat 1 --es trick summon --ei trickAt 2; sleep 6; shot boo_j_summon
start --ei char 17 --ei style 0 --es trick lurk --ei trickAt 2; sleep 5; shot boo_k_lurk
start --ei char 17 --ei style 0; sleep 7; adb shell input swipe 300 1300 900 1300 120; sleep .5; shot boo_l_swipe; sleep 2.5; shot boo_m_back
timeout 60 adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null
timeout 60 adb logcat -d -s Pulsify:V AndroidRuntime:E > $OUT/pulsify.txt 2>/dev/null
timeout 30 adb shell run-as $PKG cat files/gl_notes.txt > $OUT/gl_notes.txt 2>/dev/null || true
# the release build
adb uninstall $PKG > /dev/null 2>&1
adb install -r -g pulsify-v3-release.apk > $OUT/install_release.txt 2>&1
adb logcat -c
adb shell am start -n $PKG/app.pulsify.MainActivity > /dev/null 2>&1; sleep 12; shot rel_a_start
timeout 60 adb logcat -d -b crash > $OUT/crash_release.txt 2>/dev/null
grep -c "FATAL EXCEPTION\|Fatal signal" $OUT/crash.txt $OUT/crash_release.txt > $OUT/crash_count.txt 2>/dev/null || true
kill $LCPID 2>/dev/null; true
