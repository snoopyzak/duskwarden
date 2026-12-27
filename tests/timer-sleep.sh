#!/usr/bin/env bash
# The focus timer must ring on time in deep sleep with every battery limit on, and again in the next round.
. tests/timer-lib.sh timer-sleep
install_app

js 'A.tab({ t: "focus" })' >/dev/null; sleep 1; adb exec-out screencap -p > smoke/timer-1-warning.png
[ "$(js 'document.querySelector("#view").textContent.includes("Your phone may stop the timer")')" = true ]; echo 'ok: the Focus page warns about battery limits'

# Screen off, deep sleep, battery saver and the strictest limits, all at once. The app has no exemption.
adb shell dumpsys battery unplug; adb shell cmd power set-mode 1 || true
start_timer 45; adb shell am set-standby-bucket $P restricted || true
all=$(adb shell dumpsys alarm); grep -q "Alarm clock" <<<"$all" || grep -q 'mNextAlarmClock' <<<"$all"
adb shell input keyevent HOME; adb shell input keyevent SLEEP; sleep 1; adb shell dumpsys deviceidle force-idle deep
rings 'rings in deep sleep with every battery limit on' 60
adb exec-out screencap -p > smoke/timer-2-ringing.png
# The second round must come with the phone in use elsewhere: Android refuses services that left the foreground.
adb shell dumpsys deviceidle unforce >/dev/null; adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell am start -a android.settings.SETTINGS >/dev/null
until_true '! playing' 45; until_true playing 45; serving; echo 'ok: it rings again while another app is open'
no_crash; dismiss; echo 'ok: Dismiss ends it'
no_crash; echo 'ok: no crashes'
