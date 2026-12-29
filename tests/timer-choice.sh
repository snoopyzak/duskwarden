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
rings 'the important alert sounds on silent, in deep sleep, with the app killed' 35
shown alert_important_1; until_true '! serving' 10; until_true '! playing' 15; sleep 35
if playing; then echo 'the important alert came back'; exit 1; fi; echo 'ok: it sounds once and the timer is over'
dismiss; until_true '! shown alert_important_1' 10; [ "$(js 'S.focusMin')" = 1 ]; echo 'ok: Dismiss clears it, and the minute counts once'

js 'A.focuspri({ p: 1 })' >/dev/null; start_timer 12; adb shell input keyevent HOME
until_true 'shown alert_normal_1' 25; [ "$(late)" -le 2000 ]; if playing; then echo 'the normal alert used the alarm volume'; exit 1; fi; echo "ok: the normal alert shows, $(late) ms late"
dismiss

# Changing it while the timer runs counts for that timer.
start_timer 20; js 'A.focuspri({ p: 3 })' >/dev/null; adb shell input keyevent HOME
rings 'urgent, chosen while the timer runs' 35; shown alarm_1; dismiss
no_crash; echo 'ok: no crashes'
