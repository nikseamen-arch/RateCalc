#!/usr/bin/env bash
# Installs the release APK, opens every tab on a narrow and a wide screen and fails on a crash.
set -eu
P=app.ratecal.stable
mkdir -p shots
# A slow emulator may report that its own System UI hangs; that window would cover the app
adb shell settings put global hide_error_dialogs 1
sleep 30
adb install -r apk/*.apk
adb shell pm grant $P android.permission.READ_CALENDAR
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c
# Calendars with events: one visible, one hidden whose events must never be shown
SYNC='caller_is_syncadapter=true&account_name=test&account_type=LOCAL'
calendar() { # name, visible
  adb shell "content insert --uri 'content://com.android.calendar/calendars?$SYNC' --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:$1 --bind calendar_displayName:s:$1 --bind calendar_color:i:-16711936 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:$2 --bind sync_events:i:1"
  adb shell "content query --uri content://com.android.calendar/calendars --projection _id:name" | tr -d '\r' | sed -n "s/.*_id=\([0-9]*\), name=$1\$/\1/p" | head -1
}
event() { # calendar id, title, start in minutes from now
  local from=$(( ($(adb shell date +%s | tr -d '\r') + $3 * 60) * 1000 ))
  adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$1 --bind title:s:$2 --bind dtstart:l:$from --bind dtend:l:$((from + 3600000)) --bind eventTimezone:s:UTC"
}
OPEN=$(calendar Work 1 | tail -1) || true
HIDDEN=$(calendar Hidden 0 | tail -1) || true
echo "calendars: open=$OPEN hidden=$HIDDEN"
event "$OPEN" Meeting 90 || true
event "$HIDDEN" SECRET 60 || true
event "$OPEN" Tomorrow 1440 || true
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
# The app is not running: the background job has to notice the new event
adb shell am kill $P
adb shell input keyevent HOME
sleep 2
echo "running after kill: $(adb shell pidof $P || echo no)"
event "$OPEN" Added 30 || true
sleep 20
echo "running after the event: $(adb shell pidof $P || echo no)"
# HOME opened the first page, the widgets are on the next two
adb shell input swipe 900 1000 100 1000 200; shot home-4
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 && adb pull -q /sdcard/u.xml shots/home-4.xml || true
adb shell input swipe 900 1000 100 1000 200; shot home-5
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 && adb pull -q /sdcard/u.xml shots/home-5.xml || true
grep -q Added shots/home-4.xml shots/home-5.xml || { echo "::error::The closed app missed a new event"; exit 1; }
if grep -l SECRET shots/*.xml; then echo "::error::An event of a hidden calendar is shown"; exit 1; fi
# A call is an ongoing notification of the "live" kind: the widgets hide while the phone is locked and then return
adb shell cmd notification allow_listener $P/app.ratecal.work.LockWatch
sleep 5
adb shell am start -W -n $P/app.ratecal.MainActivity; sleep 8
tap "Вид"; sleep 2; tap "Экран блокировки"; shot lock-page
adb shell input keyevent HOME; sleep 2
adb emu gsm call 5551234; sleep 6
adb emu gsm accept 5551234; sleep 4
adb shell input keyevent SLEEP; sleep 6
adb shell input keyevent WAKEUP; sleep 3; shot lock-screen
adb shell wm dismiss-keyguard; sleep 4
adb shell input keyevent HOME; sleep 3; shot lock-after
adb shell am start -W -n $P/app.ratecal.MainActivity; sleep 5
adb shell input swipe 540 1700 540 500 200; shot lock-status
adb emu gsm cancel 5551234 || true; sleep 3
adb logcat -d > shots/lock.txt
grep "widgets on the lock screen" shots/lock.txt || true
grep -q "widgets on the lock screen: 0%" shots/lock.txt || { echo "::error::The widgets did not give way"; LOCKFAIL=1; }
grep -q "widgets on the lock screen: 100%" shots/lock.txt || { echo "::error::The widgets did not come back"; LOCKFAIL=1; }
if grep -E "ActionException|Error inflating|can't use method" shots/lock.txt; then echo "::error::The launcher refused the change"; LOCKFAIL=1; fi
adb shell cmd notification disallow_listener $P/app.ratecal.work.LockWatch
tabs phone 190
adb shell wm size 2000x1900
tabs fold 190
adb shell wm size reset
adb logcat -d > shots/logcat.txt
if grep -A20 "FATAL EXCEPTION" shots/logcat.txt; then echo "::error::The app crashed"; exit 1; fi
[ -z "${LOCKFAIL:-}" ] || exit 1
