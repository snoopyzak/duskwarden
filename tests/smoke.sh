#!/usr/bin/env bash
# Installs the app on an emulator and checks that a reminder rings while the app is closed.
set -euo pipefail
# Reads everything before searching: with pipefail, "| grep -q" can fail on a match because it quits early.
has() { local all; all=$(cat); grep -q "$1" <<<"$all"; }
P=io.github.snoopyzak.duskwarden
mkdir -p smoke
trap 'adb logcat -d > smoke/logcat.txt' EXIT
state() { adb shell run-as $P cat files/state.json; }
adb install -r smoke/old.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c

# A task due about three minutes from now, on the device's own clock.
now=$(adb shell date +%s | tr -d '\r')
at=$((now + 180))
day=$(adb shell date -d @$at +%Y-%m-%d | tr -d '\r'); time=$(adb shell date -d @$at +%H:%M | tr -d '\r')
version=$(sed -n "s/.*?: '\(.*\)'.*/\1/p" android/app/build.gradle)
printf '{"v":1,"ver":"%s","tasks":[{"id":"smoke","title":"Smoke task","date":"%s","time":"%s","pri":1,"repeat":[]}]}' "$version" "$day" "$time" > /tmp/state.json
adb push /tmp/state.json /data/local/tmp/state.json
adb shell chmod 644 /data/local/tmp/state.json
adb shell run-as $P mkdir -p files
adb shell run-as $P cp /data/local/tmp/state.json files/state.json

# Sharing text opens the app and saves a note.
adb shell "am start -W -a android.intent.action.SEND -t text/plain -n $P/.MainActivity --es android.intent.extra.TEXT 'Shared note'"
for _ in $(seq 20); do state | has 'Shared note' && break; sleep 2; done
state | has 'Shared note'; echo 'ok: shared text became a note'
sleep 6 # let the "Saved" message go, so only Back can change the screen
adb exec-out screencap -p > smoke/1-notes.png
adb shell input keyevent BACK
for _ in $(seq 10); do
  sleep 2; adb exec-out screencap -p > smoke/2-tasks.png
  # Ignore the status bar clock by comparing which screen is much larger: Tasks has the hero art.
  if [ $(stat -c %s smoke/2-tasks.png) -gt $(($(stat -c %s smoke/1-notes.png) * 3 / 2)) ]; then break; fi
done
[ $(stat -c %s smoke/2-tasks.png) -gt $(($(stat -c %s smoke/1-notes.png) * 3 / 2)) ]
adb shell dumpsys activity activities | grep -E 'ResumedActivity' | has $P; echo 'ok: Back returns to Tasks'

# Leave and kill the process; the alarm must survive.
adb shell input keyevent HOME; sleep 2
pid=$(adb shell pidof $P | tr -d '\r')
adb shell run-as $P kill -9 $pid; sleep 1 # unlike force-stop, this keeps alarms, as Android does when it reclaims memory
if adb shell pidof $P; then echo 'app process still running'; exit 1; fi
for _ in $(seq 40); do adb shell dumpsys notification --noredact | has 'Smoke task' && break; sleep 4; done
adb shell dumpsys notification --noredact | has 'Smoke task'; echo 'ok: reminder rang with the app closed'

# Tick it off from the notification.
adb shell cmd statusbar expand-notifications; sleep 3
adb exec-out screencap -p > smoke/3-reminder.png
for _ in 1 2 3; do
  adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null; adb pull /data/local/tmp/ui.xml smoke/ui.xml >/dev/null
  xy=$(python3 -c "
import re
s=open('smoke/ui.xml').read()
m=re.search(r'text=\"Done\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',s,re.I)
if m: a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)")
  if [ -n "$xy" ]; then break; fi
  sleep 2
done
adb shell input tap $xy; sleep 2
adb shell cmd statusbar collapse
adb shell am start -W -n $P/.MainActivity
for _ in $(seq 15); do state | has '"xp":10' && break; sleep 2; done
state | has '"xp":10'; echo 'ok: Done on the notification finished the task'
for _ in $(seq 10); do
  adb exec-out screencap -p > smoke/4-done.png
  if [ $(stat -c %s smoke/4-done.png) -gt 120000 ]; then break; fi # a blank screen is far smaller
  sleep 1
done
[ $(stat -c %s smoke/4-done.png) -gt 120000 ]; echo 'ok: the app draws after a cold start'
if adb logcat -d | grep -E "FATAL EXCEPTION|chromium.*Uncaught"; then exit 1; fi
echo 'ok: no crashes'
