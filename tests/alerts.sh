#!/usr/bin/env bash
# Checks how each priority alerts: channel sound and vibration, what actually plays, and the full-screen alarm.
set -euo pipefail
P=io.github.snoopyzak.duskwarden
js() { node tests/cdp.js "$1"; }
trap 'adb logcat -d > smoke/logcat-alerts.txt; adb shell dumpsys notification --noredact > smoke/notifications.txt; adb shell dumpsys audio > smoke/audio.txt' EXIT
until_true() { for _ in $(seq 30); do if eval "$1"; then return 0; fi; sleep 1; done; echo "timed out: $1"; adb exec-out screencap -p > smoke/timeout.png; return 1; }
shown() { adb shell dumpsys notification --noredact | sed -n '/Notification List:/,/^  [A-Z]/p' | grep -A60 "pkg=$P" | grep -q "$1"; }
playing() { adb shell dumpsys audio | grep "state:started" | grep -q "$1"; }
adb install -r smoke/old.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS; adb logcat -c
adb shell am start -W -n $P/.MainActivity
until_true '[ "$(js "typeof S" 2>/dev/null)" = object ]'
js 'document.querySelector("#fwelcome .go").click()' >/dev/null

# Phone on silent: important and urgent must still sound.
adb shell cmd audio set-ringer-mode SILENT 2>/dev/null || true
js 'N.test(1)' >/dev/null; until_true 'shown alert_normal_1'; echo 'ok: normal alert shows'
adb exec-out screencap -p > smoke/alert-1.png
js 'N.test(2)' >/dev/null; until_true 'playing USAGE_ALARM'; echo 'ok: important alert plays on the alarm stream'
until_true 'shown alert_important_1'; adb exec-out screencap -p > smoke/alert-2.png; sleep 5

# Urgent, as a real task on a sleeping phone.
js 'S.tasks.push(newTask({ id: "urgent", title: "Submit the form", date: today(), time: "00:00", pri: 3, repeat: [] })); commit(); N.test(3)' >/dev/null
adb shell input keyevent SLEEP
until_true 'adb shell dumpsys activity activities | grep ResumedActivity | grep -q AlarmActivity'; echo 'ok: urgent alert wakes the phone full screen'
adb shell cmd notification post -t Other other 'A message from another app' >/dev/null
sleep 8; playing USAGE_ALARM || { sleep 1; playing USAGE_ALARM; }; echo 'ok: it keeps ringing while other apps notify'
adb exec-out screencap -p > smoke/alert-3.png
adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null; adb pull /data/local/tmp/ui.xml smoke/ui.xml >/dev/null
xy=$(python3 -c "
import re
m=re.search(r'text=\"Stop\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',open('smoke/ui.xml').read())
a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)")
adb shell input tap $xy; until_true '! shown alarm_1'; sleep 3
if playing USAGE_ALARM; then echo 'still ringing after Stop'; exit 1; fi; echo 'ok: Stop silences it'
adb shell dumpsys notification --noredact | grep -E '(alert_(normal|important|urgent)|alarm)_1' | grep -oE "mId='[^']*'|mSound=[^,]*|mVibrationPattern=[^]]*\]|mVibrationEnabled=[a-z]*" | sort -u
if adb logcat -d | grep -E "FATAL EXCEPTION|chromium.*Uncaught"; then exit 1; fi
echo 'ok: no crashes'
