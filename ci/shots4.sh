#!/usr/bin/env bash
# Real app screenshots for the website, round 4: the Phantoms and Boo on the home screen and as the live wallpaper.
set -u
PKG=app.pulsify.v3
OUT=shots-out
mkdir -p $OUT
adb wait-for-device
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb shell settings put global hide_error_dialogs 1
adb install -r -g pulsify-v3.apk > $OUT/install.txt 2>&1
adb shell wm size 1080x2400; adb shell wm density 420
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 80
adb shell cmd statusbar collapse > /dev/null 2>&1 || true
n=0
shot() { n=$((n+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $n)-$1.png"; echo "shot $n $1"; }
dumpui() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml > /dev/null 2>&1; }
tapText() {
  dumpui
  xy=$(python3 - "$1" <<'PY'
import re, sys
s = open('ui.xml', encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s):
    if m.group(1).strip().lower() == sys.argv[1].lower():
        x1, y1, x2, y2 = map(int, m.groups()[1:]); print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
  if [ -n "$xy" ]; then adb shell input tap $xy; echo "tapped $1 at $xy"; else echo "no '$1' on screen"; fi
}
texts() { dumpui; python3 -c "import re;print(' | '.join(t for t in re.findall(r'text=\"([^\"]+)\"', open('ui.xml',encoding='utf-8').read())[:60]))" >> $OUT/texts.txt; echo >> $OUT/texts.txt; }


home_shot() { # $1 = name prefix
  shot $1-home; texts
  sleep 6; shot $1-home-b
}
set_live() { # $1 = name prefix: set the current pal as the live wallpaper, then show the launcher
  for k in 1 2 3 4 5; do adb shell input swipe 540 700 540 2000 300; done; sleep 3
  tapText "Set wallpaper"; sleep 8; shot $1-picker; texts
  tapText "Set wallpaper"; sleep 4; texts
  tapText "Home and lock screens" || true; tapText "Home and lock screen"; sleep 4; texts
  adb shell input keyevent 3; sleep 10; shot $1-launcher
  sleep 6; shot $1-launcher-b
  adb shell input swipe 900 1300 150 1300 500; sleep 6; shot $1-launcher-swiped
  adb shell input keyevent 3; sleep 3
}

# 1) the intro: pick the Phantoms
adb shell am start -W -n $PKG/app.pulsify.MainActivity > /dev/null
sleep 12
tapText "Skip"; sleep 5; shot pick; texts
tapText "Phantoms"; sleep 4; shot pick-phantoms
tapText "Start with Phantoms"; sleep 6; texts
tapText "Skip for now"; sleep 12
home_shot phantoms
for k in 1 2 3 4 5 6 7 8; do adb shell input swipe 540 1900 540 1150 700; sleep 4; shot scroll-$k; texts; done
set_live phantoms

# 2) Boo, the ghost: pick him from the Phantoms shelf, then the same shots
adb shell am force-stop $PKG; sleep 1
adb shell am start -W -n $PKG/app.pulsify.MainActivity > /dev/null; sleep 10
for k in 1 2 3 4 5 6 7 8; do
  dumpui; grep -q 'text="Boo"' ui.xml && break
  adb shell input swipe 540 1900 540 1150 700; sleep 3
done
shot boo-shelf; tapText "Boo"; sleep 10; shot boo-studio; texts
adb shell input keyevent 4; sleep 6
home_shot boo
set_live boo

adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null || true
ls -la $OUT
