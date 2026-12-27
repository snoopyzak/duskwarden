#!/usr/bin/env bash
# A changed clock must not move the focus timer, and a timer missed while the app could not run must say so.
. tests/timer-lib.sh timer-clock
install_app

# The clock jumps an hour ahead: the timer must neither ring at once nor an hour off.
adb shell settings put global auto_time 0
start_timer 30; began=$(date +%s); adb shell input keyevent HOME
adb shell cmd alarm set-time $(( $(adb shell date +%s | tr -d '\r') * 1000 + 3600000 ))
sleep 5; [ -z "$(late)" ]; if playing; then echo 'rang when the clock changed'; exit 1; fi
rings 'rings on time after the clock changed' 45; took=$(( $(date +%s) - began )); [ "$took" -ge 28 ] && [ "$took" -le 45 ]
dismiss; no_crash

# Off for longer than the timer had left: say so, and do not ring.
start_timer 20; sleep 2; kill_app; adb shell cmd activity force-stop $P 2>/dev/null || adb shell am force-stop $P; sleep 90
open_app; until_true '[ "$(js "document.querySelector(\"#timeup\").textContent.includes(\"It ended at\")" 2>/dev/null)" = true ]'
sleep 3; if playing; then echo 'rang late on opening'; exit 1; fi; echo 'ok: a missed timer says when it ended, without ringing'
adb exec-out screencap -p > smoke/restart-missed.png; no_crash; echo 'ok: no crashes'
