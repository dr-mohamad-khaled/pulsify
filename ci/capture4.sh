#!/usr/bin/env bash
# Frame-by-frame captures for the website, round 4: Droppy in the rain while charging, Boo and the Phantoms dancing.
set -u
PKG=app.pulsify.v3
OUT=cap-out
CAP=/sdcard/Android/data/$PKG/files/cap
mkdir -p $OUT
adb wait-for-device
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put global hide_error_dialogs 1
adb install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
adb shell wm size 720x1600; adb shell wm density 300
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 55
# name char style frames flags script (flags: b = music beat, c = charging)
clips=(
  "droppy-charging 15 0 360 c 999:none"
  "droppy-honey-charging 15 1 360 c 999:none"
  "droppy-slime-charging 15 3 360 c 999:none"
  "boo-dance 17 0 300 b 999:none"
  "phantoms-dance 13 0 300 b 999:none"
  "boo 17 0 300 0 999:none"
)
for spec in "${clips[@]}"; do
  read -r n ch st frames beat script <<< "$spec"
  echo "== $n (char $ch style $st, $frames frames, beat $beat)"
  adb shell am force-stop $PKG; sleep 1
  adb shell rm -rf $CAP
  extra=""; [ "$beat" = "b" ] && extra="--ez beat true"; [ "$beat" = "c" ] && extra="--ez charging true"
  adb shell am start -W -n $PKG/app.pulsify.MainActivity --ei portrait 1 --ei char $ch --ei style $st $extra \
    --ei capture $frames --ei capfps 30 --es capscript "'$script'" > /dev/null 2>&1
  t0=$(date +%s)
  until adb shell ls $CAP/done > /dev/null 2>&1; do
    sleep 10
    if [ $(( $(date +%s) - t0 )) -gt 900 ]; then echo "timeout on $n"; break; fi
  done
  echo "   took $(( $(date +%s) - t0 ))s"
  rm -rf frames; mkdir frames
  adb pull $CAP/. frames > /dev/null 2>&1 || true
  ffmpeg -v error -y -framerate 30 -i frames/f%05d.jpg -vf "vflip,format=yuv420p" -c:v libx264 -preset slow -crf 17 -movflags +faststart $OUT/$n.mp4 || true
  cp frames/f00120.jpg $OUT/$n.jpg 2>/dev/null || true
  adb shell am force-stop $PKG
done
adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null || true
ls -la $OUT
