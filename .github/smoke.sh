#!/usr/bin/env bash
# Installs the release APK, opens every tab on a narrow and a wide screen and fails on a crash.
set -eu
P=app.ratecal.stable
mkdir -p shots
adb install -r apk/*.apk
adb shell pm grant $P android.permission.READ_CALENDAR
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c
shot() { sleep 3; adb exec-out screencap -p > "shots/$1.png"; }
tabs() {
  adb shell am force-stop $P
  adb shell am start -W -n $P/app.ratecal.MainActivity
  sleep 12
  size=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+')
  w=${size%x*}; h=${size#*x}
  i=0
  for name in rates look colors refresh events; do
    adb shell input tap $((w * (2 * i + 1) / 10)) $((h - $2))
    shot "$1-$name"
    i=$((i + 1))
  done
}
tabs phone 190
adb shell wm size 2000x1900
tabs fold 190
adb shell wm size reset
adb logcat -d > shots/logcat.txt
if grep -A20 "FATAL EXCEPTION" shots/logcat.txt; then echo "::error::The app crashed"; exit 1; fi
