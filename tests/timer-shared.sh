#!/usr/bin/env bash
# The focus timer must survive other alarms, and leave nothing behind when paused or stopped.
. tests/timer-lib.sh timer-shared
install_app

# An urgent task rings in the middle of a timer.
start_timer 30; js 'N.test(3)' >/dev/null; adb shell input keyevent HOME; until_true playing 15
open_app; until_true '! playing' 10; serving; echo 'ok: the timer survives another alarm'
rings 'rings after another alarm' 40; dismiss
[ "$(js 'S.focusMin')" = 1 ]; echo 'ok: every minute counted once'

# Pause and stop leave nothing behind.
start_timer 8; js 'A.pausefocus()' >/dev/null; until_true '! serving' 10; sleep 10; if playing; then echo 'rang while paused'; exit 1; fi; echo 'ok: a paused timer stays quiet'
js 'A.pausefocus()' >/dev/null; until_true serving 10; js 'A.stopfocus()' >/dev/null; until_true '! serving' 10; sleep 9; if playing; then echo 'rang after Stop'; exit 1; fi; echo 'ok: a stopped timer stays quiet'
no_crash; echo 'ok: no crashes'
