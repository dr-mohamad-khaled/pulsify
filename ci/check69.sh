#!/usr/bin/env bash
# 6.9 check, direct pass: each liquid, each fireworks look and the Jelly Bean, full screen (debug "portrait" mode), poked.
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
run() { # name, extras...
  local n=$1; shift
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -n $PKG/app.pulsify.MainActivity --ez portrait true "$@" > /dev/null 2>&1; sleep 9
  shot ${n}_a
  adb shell input tap 540 1000; sleep 0.6; shot ${n}_b
  adb shell input swipe 250 1500 850 1300 600; sleep 0.8; shot ${n}_c
  sleep 3; shot ${n}_d
}
for v in 3 5 6 7 8 9 10 11; do run v$v --ei char 0 --ei variant $v; done
run jelly --ei char 1 --ei style 0 --ei env 0
run droppy_low --ei char 15 --ei style 0 --ei env 0
timeout 60 adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null
timeout 60 adb logcat -d -s Pulsify:V AndroidRuntime:E > $OUT/pulsify.txt 2>/dev/null
timeout 30 adb shell run-as $PKG cat files/gl_notes.txt > $OUT/gl_notes.txt 2>/dev/null || true
grep -c "FATAL EXCEPTION\|Fatal signal" $OUT/crash.txt > $OUT/crash_count.txt 2>/dev/null || true
kill $LCPID 2>/dev/null; true
