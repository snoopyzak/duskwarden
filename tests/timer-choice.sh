#!/usr/bin/env bash
# The focus timer alerts the way that was chosen, important by default, even with the app killed and the phone asleep.
. tests/timer-lib.sh timer-choice
install_app
records() { local all; all=$(adb shell dumpsys notification --noredact | sed -n '/Notification List:/,/^  [A-Z]/p'); grep "NotificationRecord(.*pkg=$P " <<<"$all" || true; }
shown() { local all; all=$(records); grep -q "channel=$1 " <<<"$all"; }
[ "$(js 'fresh().focusPri + "/" + clean({ focusPri: 9 }).focusPri + "/" + clean({ focusPri: 3 }).focusPri')" = 2/2/3 ]; echo 'ok: important is the default'
js 'A.tab({ t: "focus" }); document.querySelector(".bell").click()' >/dev/null; sleep 1; adb exec-out screencap -p > smoke/focus-choice.png
adb shell input keyevent BACK; until_true '[ "$(js "!document.querySelector(\".menu\") && tab === \"focus\"")" = true ]' 10; echo 'ok: Back closes the alert menu'
[ "$(js 'document.querySelector(".bell").click(); document.querySelector(".menu [data-p=\"2\"]").click(); S.focusPri === 2 && !document.querySelector(".menu")')" = true ]; echo 'ok: picking an alert closes the menu'
adb shell cmd audio set-ringer-mode SILENT 2>/dev/null || true

start_timer 20; adb shell input keyevent HOME; sleep 1; kill_app; adb shell input keyevent SLEEP; adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle deep
until_true '[ -n "$(late)" ]' 35; adb shell cmd notification post -t Other other 'A message from another app' >/dev/null
[ "$(late)" -le 2000 ]; echo "ok: the important alert starts on silent, in deep sleep, with the app killed, $(late) ms late"
played() { adb logcat -d -s Duskwarden:I | sed -n 's/.*alert played for \([0-9]*\) ms.*/\1/p' | head -1; }
until_true '[ -n "$(played)" ]' 15; ms=$(played); [ "$ms" -ge 2800 ] && [ "$ms" -le 6000 ] || { echo "it played for $ms ms, not 3 seconds"; exit 1; }; echo "ok: it plays in full, $ms ms, while another app notifies"
until_true 'shown focus_alert_1' 5; until_true '! serving' 10; sleep 35
if playing; then echo 'the important alert came back'; exit 1; fi; [ "$(adb logcat -d -s Duskwarden:I | grep -c 'alert played')" = 1 ]; shown focus_alert_1; echo 'ok: it sounds once, and its notification stays'
dismiss; until_true '! shown focus_alert_1' 10; [ "$(js 'S.focusMin')" = 1 ]; echo 'ok: Dismiss clears it, and the minute counts once'

js 'A.focuspri({ p: 1 })' >/dev/null; start_timer 12; adb shell input keyevent HOME
until_true 'shown alert_normal_1' 25; [ "$(late)" -le 2000 ]; if playing; then echo 'the normal alert used the alarm volume'; exit 1; fi; echo "ok: the normal alert shows, $(late) ms late"
dismiss

# Several in a row, with the app open: the sound must never be cut short.
js 'A.focuspri({ p: 2 })' >/dev/null
for n in 1 2 3; do start_timer 4; until_true '[ -n "$(played)" ]' 20; ms=$(played); [ "$ms" -ge 2800 ] && [ "$ms" -le 6000 ] || { echo "run $n played for $ms ms"; exit 1; }; dismiss; done; echo 'ok: three more in a row play in full'

# Changing it while the timer runs counts for that timer.
start_timer 20; js 'A.focuspri({ p: 3 })' >/dev/null; adb shell input keyevent HOME
rings 'urgent, chosen while the timer runs' 35; shown alarm_1; dismiss
no_crash; echo 'ok: no crashes'
