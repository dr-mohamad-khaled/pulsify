#!/usr/bin/env bash
# 7.1 check: the rebuilt Reaper (entrance, idle, lift + throw -> falls on his back -> angry, kick the glass,
# kick a fireball at you, steal the fireball, dance, charging) and the new Gloop Gang, then the release build.
set -u
PKG=app.pulsify.v3
OUT=c69
mkdir -p $OUT
shot() { timeout 30 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
adb wait-for-device
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
# the emulator's launcher ANRs under load; its dialog covered every shot
adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
adb logcat -c
adb logcat -v time > $OUT/live_logcat.txt 2>&1 &
LCPID=$!
sleep 15
start() { adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/app.pulsify.MainActivity --ez portrait true "$@" > /dev/null 2>&1; }
adb shell dumpsys battery unplug
# Reaper: entrance, idle
start --ei char 6 --ei style 0; sleep 3; shot reaper_a_enter; sleep 3; shot reaper_b_enter2; sleep 5; shot reaper_c_idle
# lift him and throw him up
adb shell input swipe 540 1250 600 700 1800 & SW=$!; sleep 1.4; shot reaper_d_held; wait $SW
sleep .3; shot reaper_e_fly; sleep 1; shot reaper_f_down; sleep 2; shot reaper_g_getup; sleep 2; shot reaper_h_angry; sleep 3; shot reaper_i_after
# three quick taps knock him over
start --ei char 6 --ei style 0; sleep 9
adb shell input tap 540 1250; sleep .25; shot reaper_y_tap1; adb shell input tap 540 1250; sleep .25; adb shell input tap 540 1250; sleep .6; shot reaper_z_tapfall; sleep 2.5; shot reaper_z2_getup
# kick the glass
start --ei char 6 --ei style 0 --es trick kick --ei trickAt 2; sleep 5; shot reaper_j_run; sleep 1.5; shot reaper_k_kick; sleep 1; shot reaper_l_crack
# kick a fireball at you
start --ei char 6 --ei style 0 --es trick throw --ei trickAt 2; sleep 4; shot reaper_m_cast; sleep 1.5; shot reaper_n_kickball; sleep .4; shot reaper_o_splat; sleep 1; shot reaper_p_scorch
# a fireball you can steal
start --ei char 6 --ei style 0 --es trick fireball --ei trickAt 2; sleep 6; shot reaper_q_fireball
adb shell input swipe 540 1250 560 650 5000 & SW=$!; sleep 3; shot reaper_r_stolen; sleep 1.5; shot reaper_s_jump; wait $SW; sleep 1; shot reaper_t_after
# dance
start --ei char 6 --ei style 0 --es trick dance --ei trickAt 2; sleep 6; shot reaper_u_dance; sleep 2; shot reaper_v_dance2
# drop him from up high
start --ei char 6 --ei style 0 --es trick fall --ei trickAt 2; sleep 3; shot reaper_w_drop; sleep 1; shot reaper_x_fallen
# Bots charging: bolts rain on them
adb shell dumpsys battery set ac 1; adb shell dumpsys battery set status 2
start --ei char 8 --ei style 0; sleep 7; shot bots_charge_a; sleep 1.3; shot bots_charge_b; sleep 1.3; shot bots_charge_c
adb shell dumpsys battery unplug
# Crowawa on the black glass floor
start --ei char 14 --ei style 9; sleep 9; shot crowawa
# Gloop Gang: every gang size, and a fling
for c in 0 1 2 3; do start --ei char 9 --ei coat $c; sleep 7; shot gloop_coat$c; done
start --ei char 9 --ei coat 1; sleep 7
adb shell input swipe 540 1300 900 900 150; sleep .3; shot gloop_b; sleep .4; shot gloop_c; sleep 2; shot gloop_d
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
timeout 30 adb shell dumpsys meminfo $PKG > $OUT/meminfo_release.txt 2>/dev/null || true
timeout 60 adb logcat -d -b crash > $OUT/crash_release.txt 2>/dev/null
grep -c "FATAL EXCEPTION\|Fatal signal" $OUT/crash.txt $OUT/crash_release.txt > $OUT/crash_count.txt 2>/dev/null || true
kill $LCPID 2>/dev/null; true
