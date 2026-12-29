#!/usr/bin/env bash
# Important task reminders must play in full and stay visible, whatever else is going on.
. tests/timer-lib.sh important
install_app
full() { until_true '[ -n "$(played)" ]' "$1"; local ms; ms=$(played); [ "$ms" -ge 2800 ] && [ "$ms" -le 6000 ] || { echo "it played for $ms ms, not 3 seconds"; exit 1; }; echo "ok: $2 plays in full, $ms ms"; }
# Android may add a summary of its own (ranker_group) once there are several.
notes() { records | grep -v 'tag=ranker_group ' | grep -c 'channel=alert_note_1 ' || true; }
named() { local all; all=$(records); grep -q "tag=$1 .*channel=alert_note_1 " <<<"$all"; }
task() { js "{ const d = new Date(Date.now() + 75e3); S.tasks.push(newTask({ id: '$1', title: '$2', date: key(d), time: String(d.getHours()).padStart(2, 0) + ':' + String(d.getMinutes()).padStart(2, 0), pri: 2, repeat: [] })); commit(); }" >/dev/null; }
tap() {
  for _ in $(seq 10); do
    adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1 || true; adb pull /data/local/tmp/ui.xml smoke/ui.xml >/dev/null
    xy=$(python3 -c "
import re,sys
m=re.search(r'text=\"%s\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"' % sys.argv[1],open('smoke/ui.xml').read(),re.I)
if m: a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)" "$1")
    if [ -n "$xy" ]; then adb shell input tap $xy; return 0; fi; sleep 1
  done
  echo "no button: $1"; adb exec-out screencap -p > smoke/no-button.png; return 1
}
adb shell cmd audio set-ringer-mode SILENT 2>/dev/null || true

# A real task, with the app killed and the phone asleep.
task one 'Call the bank'; adb shell input keyevent HOME; sleep 1; kill_app; adb logcat -c
adb shell input keyevent SLEEP; adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle deep
until_true 'playing || [ -n "$(played)" ]' 100; adb shell cmd notification post -t Other other 'A message from another app' >/dev/null
full 15 'an important task, on silent, in deep sleep, with the app killed,'
until_true '! serving' 10; [ "$(notes)" = 1 ]; echo 'ok: its notification stays'
adb shell dumpsys deviceidle unforce >/dev/null; adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell cmd statusbar expand-notifications; sleep 2; adb exec-out screencap -p > smoke/important-1.png
adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null; adb pull /data/local/tmp/ui.xml smoke/ui.xml >/dev/null
# Android only unfolds the top notification, so pull this one open as a person would.
if ! grep -qi 'text="Done"' smoke/ui.xml; then y=$(grep -oE 'text="Call the bank"[^>]*bounds="[^"]*"' smoke/ui.xml | head -1 | sed -E 's/.*bounds="\[[0-9]+,([0-9]+)\].*/\1/'); adb shell input swipe 500 $((y + 30)) 500 $((y + 430)) 400; sleep 1; fi
tap Done; until_true '[ "$(notes)" = 0 ]' 10; adb shell cmd statusbar collapse; open_app
until_true '[ "$(js "isDone(byId(S.tasks, \"one\"), byId(S.tasks, \"one\").date)")" = true ]' 10; echo 'ok: Done finishes the task and clears it'

# Two at the same minute, in the middle of a focus timer.
start_timer 110; task two 'Pay the rent'; task three 'Water the plants'; adb shell input keyevent HOME; adb shell input keyevent SLEEP
full 100 'the last of two at once'; until_true 'named two && named three' 10 || { records; exit 1; }; [ "$(notes)" = 2 ] || { records; exit 1; }; serving; echo 'ok: both stay visible, and the timer keeps running'
rings 'the focus timer after them' 120; dismiss; named two; named three; echo 'ok: dismissing the timer leaves the reminders'

# An urgent alarm keeps ringing when an important alert arrives.
adb logcat -c; js 'N.test(3)' >/dev/null; adb shell input keyevent HOME; until_true playing 15
js 'N.test(2)' >/dev/null; until_true 'shown alert_important_2' 15; sleep 6; playing || { sleep 1; playing; }; shown alarm_1; echo 'ok: an important alert does not silence an urgent alarm'
no_crash; echo 'ok: no crashes'
