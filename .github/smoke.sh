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
adb shell settings put global hide_error_dialogs 1
# Live rates and the three widgets
tap() { # waits for the text to appear, the emulator is slow right after boot
  for _ in 1 2 3 4 5 6; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 || true
    adb pull -q /sdcard/u.xml u.xml >/dev/null 2>&1 || true
    if xy=$(python3 .github/find.py u.xml "$1" "${2:-0}" 2>/dev/null); then
      adb shell input tap $xy
      return 0
    fi
    sleep 4
  done
  echo "::warning::no '$1' on screen"
}
adb shell am force-stop $P
adb shell am start -W -n $P/app.ratecal.MainActivity
sleep 15; shot live-cbr
tap "Мосбиржа"; sleep 12; shot live-moex
tap "Yahoo"; sleep 20; shot live-yahoo
tap "Обновление"; sleep 2; adb shell input swipe 540 1700 540 700 200; shot live-status
tap "Yahoo · выбран"; sleep 10; shot sources-off
tap "Курсы"; shot sources-rates
tap "ЦБ РФ"; sleep 12
for kind in "Общий" "Календарь" "Курсы"; do
  tap "Вид"; sleep 2; tap "$kind"; sleep 2
  for n in 1 2 3 4; do adb shell input swipe 540 1700 540 500 150; done
  sleep 1; tap "На главный экран"; sleep 5; shot "pin-$kind"
  tap "Add to home screen"; sleep 4
  for n in 1 2 3 4; do adb shell input swipe 540 700 540 1800 150; done
done
adb shell input keyevent HOME; sleep 5; shot home-1
adb shell input swipe 900 1000 100 1000 200; shot home-2
adb shell input swipe 900 1000 100 1000 200; shot home-3
tabs phone 190
adb shell wm size 2000x1900
tabs fold 190
adb shell wm size reset
adb logcat -d > shots/logcat.txt
if grep -A20 "FATAL EXCEPTION" shots/logcat.txt; then echo "::error::The app crashed"; exit 1; fi
