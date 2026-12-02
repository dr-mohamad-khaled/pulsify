#!/usr/bin/env bash
# Real app screenshots for the website: intro, permissions, home and its shelves, friends.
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

adb shell am start -W -n $PKG/app.pulsify.MainActivity > /dev/null
sleep 12; shot intro-1; texts
for k in 2 3 4; do tapText "Next"; sleep 7; shot intro-$k; texts; done
tapText "Skip"; sleep 5
tapText "Start with Mochi"; sleep 6; shot perms; texts
tapText "Skip for now"; sleep 12; shot home; texts
sleep 8; shot home-b
for k in 1 2 3 4; do adb shell input swipe 540 1900 540 1000 700; sleep 5; shot home-scroll-$k; texts; done
for k in 1 2 3 4 5; do adb shell input swipe 540 700 540 2000 300; done; sleep 3
tapText "Settings"; sleep 5; shot settings; texts
adb shell input keyevent 4; sleep 3
adb shell am force-stop $PKG; sleep 1
adb shell am start -W -n $PKG/app.pulsify.MainActivity --es open friends > /dev/null; sleep 12; shot friends; texts
adb shell input swipe 540 1900 540 1000 700; sleep 5; shot friends-scroll; texts
adb logcat -d -b crash > $OUT/crash.txt 2>/dev/null || true
ls -la $OUT
