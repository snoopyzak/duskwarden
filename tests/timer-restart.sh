#!/usr/bin/env bash
# The focus timer must come back when the phone restarts.
. tests/timer-lib.sh timer-restart
install_app

# Restarted in the middle of a timer.
start_timer 150; sleep 3; adb reboot; sleep 5; adb wait-for-device
until_true '[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]' 120
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard
until_true serving 90; echo 'ok: the timer comes back after a restart'
rings 'rings on time after a restart' 200; dismiss
no_crash; echo 'ok: no crashes'
