#!/usr/bin/env bash
# Frame-by-frame captures for the website, round 4: Droppy in the rain while charging, Boo and the Phantoms dancing.
set -u
PKG=app.pulsify.v3
OUT=cap-out
CAP=/sdcard/Android/data/$PKG/files/cap
A() { timeout 60 adb "$@"; }
mkdir -p $OUT
adb wait-for-device
A root > /dev/null 2>&1; sleep 3; adb wait-for-device
A shell settings put global hide_error_dialogs 1
A shell settings put global anr_show_background 0
A install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
A shell dumpsys battery unplug; A shell dumpsys battery set level 55
A logcat -c
adb logcat -v time > $OUT/logcat.txt 2>&1 &
sleep 10
# name char style frames flags (b = music beat, c = charging)
clips=(
  "droppy-charging 15 0 330 c"
  "boo-dance 17 0 270 b"
  "droppy-honey-charging 15 1 330 c"
  "phantoms-dance 13 0 270 b"
)
for spec in "${clips[@]}"; do
  read -r n ch st frames beat <<< "$spec"
  echo "== $n (char $ch style $st, $frames frames, $beat)"
  A shell am force-stop $PKG; sleep 1
  A shell rm -rf $CAP
  extra=""; [ "$beat" = "b" ] && extra="--ez beat true"; [ "$beat" = "c" ] && extra="--ez charging true"
  A shell am start -n $PKG/app.pulsify.MainActivity --ez portrait true --ei char $ch --ei style $st $extra \
    --ei capture $frames --ei capfps 30 > /dev/null 2>&1
  t0=$(date +%s)
  sleep 15; timeout 30 adb exec-out screencap -p > $OUT/$n-check.png 2>/dev/null || true
  until A shell ls $CAP/done > /dev/null 2>&1; do
    sleep 20
    echo "   $(( $(date +%s) - t0 ))s: $(A shell ls $CAP 2>/dev/null | wc -l) frames"
    if [ $(( $(date +%s) - t0 )) -gt 1300 ]; then echo "timeout on $n"; break; fi
  done
  echo "   took $(( $(date +%s) - t0 ))s"
  rm -rf frames; mkdir frames
  timeout 300 adb pull $CAP/. frames > /dev/null 2>&1 || true
  ffmpeg -v error -y -framerate 30 -i frames/f%05d.jpg -vf "vflip,format=yuv420p" -c:v libx264 -preset slow -crf 17 -movflags +faststart $OUT/$n.mp4 || true
  cp frames/f00120.jpg $OUT/$n.jpg 2>/dev/null || true
  A shell am force-stop $PKG
done
A logcat -d -b crash > $OUT/crash.txt 2>/dev/null || true
ls -la $OUT
