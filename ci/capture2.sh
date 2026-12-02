#!/usr/bin/env bash
# Frame-by-frame captures for the website: astronauts, dancing bots and blobs, shadows.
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
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 80
# name char style frames beat script
clips=(
  "freefall 11 1 330 0 999:none"
  "cosmo 11 0 300 0 90:wave;190:faster"
  "bots 8 0 330 1 210:dance"
  "gloop 9 0 330 1 220:conga"
  "shadow-inferno 13 1 270 0 90:laugh;190:jumpscare"
  "shadow-neon 13 0 240 0 110:chomp"
  "shadow-crimson 13 2 240 0 120:rage"
  "shadow-glitch 13 4 240 0 110:laugh"
)
for spec in "${clips[@]}"; do
  read -r n ch st frames beat script <<< "$spec"
  echo "== $n (char $ch style $st, $frames frames, beat $beat)"
  adb shell am force-stop $PKG; sleep 1
  adb shell rm -rf $CAP
  extra=""; [ "$beat" = "1" ] && extra="--ez beat true"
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
