#!/usr/bin/env bash
# Checks how each priority alerts: channel sound and vibration, what actually plays, and the full-screen alarm.
set -euo pipefail
P=io.github.snoopyzak.duskwarden
js() { node tests/cdp.js "$1"; }
trap 'adb logcat -d > smoke/logcat-alerts.txt; adb shell dumpsys notification --noredact > smoke/notifications.txt; adb shell dumpsys audio > smoke/audio.txt' EXIT
until_true() { for _ in $(seq 30); do if eval "$1"; then return 0; fi; sleep 1; done; echo "timed out: $1"; adb exec-out screencap -p > smoke/timeout.png; return 1; }
# These read all the output first: with pipefail, "dumpsys | grep -q" fails when grep finds its match and quits early.
records() { local all; all=$(adb shell dumpsys notification --noredact | sed -n '/Notification List:/,/^  [A-Z]/p'); grep "NotificationRecord(.*pkg=$P " <<<"$all" || true; }
shown() { local all; all=$(records | grep -v 'tag=ranker_group ' || true); grep -q "channel=$1 " <<<"$all"; }
playing() { local all; all=$(adb shell dumpsys audio | grep 'state:started' || true); grep -q "$1" <<<"$all"; }
resumed() { local all; all=$(adb shell dumpsys activity activities | grep ResumedActivity || true); grep -q "$1" <<<"$all"; }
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
until_true 'resumed AlarmActivity'; echo 'ok: urgent alert wakes the phone full screen'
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

# Focus: a countdown in the panel with the app closed, then an alarm that comes back until dismissed.
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell am start -W -n $P/.MainActivity; sleep 2
js 'A.focuspri({ p: 3 }); S.focus = { end: Date.now() + 25000, min: 1 }; syncFocus(); commit()' >/dev/null
until_true 'shown focus_1'; adb shell input keyevent HOME; sleep 1
adb shell run-as $P kill -9 $(adb shell pidof $P | tr -d '\r'); sleep 1
until_true 'shown focus_1'; echo 'ok: the countdown comes back after the app is killed'
all=$(records); grep -q 'channel=focus_1 .*groupKey=focus ' <<<"$all" || { echo "countdown is grouped with others: $all"; exit 1; }; echo 'ok: the countdown stands on its own'
adb shell cmd statusbar expand-notifications; sleep 2; adb exec-out screencap -p > smoke/focus-1-countdown.png; adb shell cmd statusbar collapse
adb shell input keyevent SLEEP
until_true 'playing USAGE_ALARM'; echo 'ok: the focus alarm rings with the app closed'
if shown focus_1; then echo 'countdown still there'; exit 1; fi
sleep 3; adb exec-out screencap -p > smoke/focus-2-alarm.png
for _ in $(seq 40); do playing USAGE_ALARM || { sleep 1; playing USAGE_ALARM || break; }; sleep 1; done
if playing USAGE_ALARM; then echo 'no pause between rounds'; exit 1; fi; echo 'ok: it pauses'
for _ in $(seq 45); do if playing USAGE_ALARM; then break; fi; sleep 1; done
playing USAGE_ALARM; echo 'ok: it rings again when ignored'
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell am start -W -n $P/.MainActivity
until_true '[ "$(js "!document.querySelector(\"#timeup\").hidden" 2>/dev/null)" = true ]'; playing USAGE_ALARM || sleep 2
echo 'ok: opening the app does not silence it, and shows Dismiss'; adb exec-out screencap -p > smoke/focus-3-app.png
js 'document.querySelector("#timeup .btn").click()' >/dev/null; until_true '! shown alarm_1'; sleep 3
if playing USAGE_ALARM; then echo 'still ringing after Dismiss'; exit 1; fi
[ "$(js 'S.focusMin === 1 && !S.focus && document.querySelector("#timeup").hidden')" = true ]; echo 'ok: Dismiss ends it, and the minute counts'

# The icon as the launcher draws it.
adb shell input keyevent HOME; sleep 1; adb shell input swipe 540 1900 540 500 300; sleep 3; adb exec-out screencap -p > smoke/icon-launcher.png; adb shell input keyevent HOME; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 1

# Look: a chosen theme is kept after the app is killed.
js 'A.look({ k: "theme", v: "dawn" }); A.look({ k: "rows", v: "cards" })' >/dev/null; sleep 2; adb exec-out screencap -p > smoke/look-1-dawn.png
adb shell input keyevent HOME; sleep 1; adb shell run-as $P kill -9 $(adb shell pidof $P | tr -d '\r'); sleep 1; adb shell am start -W -n $P/.MainActivity
until_true '[ "$(js "typeof S" 2>/dev/null)" = object ]'
[ "$(js 'S.look.theme + getComputedStyle(document.documentElement).getPropertyValue("--bg")')" = 'dawn#f7efe6' ]; sleep 2
adb exec-out screencap -p > smoke/look-2-restart.png; echo 'ok: the chosen look survives a restart'
js 'A.page({ p: "look" })' >/dev/null; sleep 1; adb exec-out screencap -p > smoke/look-3-page.png
adb shell dumpsys notification --noredact | grep -E '(alert_(normal|important|urgent)|alarm)_1' | grep -oE "mId='[^']*'|mSound=[^,]*|mVibrationPattern=[^]]*\]|mVibrationEnabled=[a-z]*" | sort -u
if adb logcat -d | grep -E "FATAL EXCEPTION|chromium.*Uncaught"; then exit 1; fi
echo 'ok: no crashes'
