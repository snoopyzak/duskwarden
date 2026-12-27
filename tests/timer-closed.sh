#!/usr/bin/env bash
# The focus timer must ring on time after the phone kills the app, or it is swiped away.
. tests/timer-lib.sh timer-closed
install_app

# The phone kills the app outright.
start_timer 30; adb shell input keyevent HOME; sleep 1; kill_app; adb shell input keyevent SLEEP
rings 'rings after the app was killed' 45; dismiss

# Swiped away from the recent apps.
start_timer 25; task=$(adb shell am stack list | grep -oE "taskId=[0-9]+: $P" | grep -oE '[0-9]+' | head -1); adb shell am stack remove "$task"
serving; echo 'ok: the timer keeps running when the app is swiped away'; adb shell input keyevent SLEEP
rings 'rings after the app was swiped away' 40; dismiss
no_crash; echo 'ok: no crashes'
