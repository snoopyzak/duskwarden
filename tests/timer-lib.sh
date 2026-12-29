# Shared by the timer tests: starting a focus timer and measuring how late it rings.
set -euo pipefail
P=io.github.snoopyzak.duskwarden
trap 'adb logcat -d > smoke/logcat-'"$1"'.txt; adb shell dumpsys activity services io.github.snoopyzak.duskwarden > smoke/services.txt; adb shell dumpsys alarm > smoke/alarm.txt; adb shell dumpsys audio > smoke/audio.txt; adb shell dumpsys notification --noredact > smoke/notifications.txt' EXIT
js() { node tests/cdp.js "$1"; }
until_true() { for _ in $(seq "${2:-30}"); do if eval "$1"; then return 0; fi; sleep 1; done; echo "timed out: $1"; adb exec-out screencap -p > smoke/timeout.png; return 1; }
# These read all the output first: with pipefail, "dumpsys | grep -q" fails when grep quits early.
playing() { local all; all=$(adb shell dumpsys audio | grep 'state:started' || true); grep -q USAGE_ALARM <<<"$all"; }
serving() { local all; all=$(adb shell dumpsys activity services $P); grep -q 'isForeground=true' <<<"$all"; }
open_app() { adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell am start -W -n $P/.MainActivity >/dev/null; until_true '[ "$(js "typeof S" 2>/dev/null)" = object ]'; }
# The emulator's Play services sometimes crash and take the open app down, so make sure it runs before a timer starts.
start_timer() {
  if ! adb shell pidof $P >/dev/null; then echo 'note: the app was gone between two timers'; adb logcat -d | grep -E "Killing .*$P|has died" || true; open_app; fi
  adb logcat -d >> smoke/logcat-before.txt; adb logcat -c; js "S.focus = { end: Date.now() + $1 * 1000, min: 1 }; syncFocus(); commit()" >/dev/null; until_true serving 10
}
kill_app() { adb shell run-as $P kill -9 $(adb shell pidof $P | tr -d '\r'); }
late() { adb logcat -d -s Duskwarden:I | sed -n 's/.*noticed after \(-*[0-9]*\) ms.*/\1/p' | head -1; }
rings() { # rings LABEL SECONDS_TO_WAIT: the alarm must sound, and at most 2 seconds late
  until_true '[ -n "$(late)" ]' "$2"; local ms; ms=$(late)
  [ "$ms" -le 2000 ] || { echo "$1: $ms ms late"; exit 1; }
  until_true playing 10; echo "ok: $1, $ms ms late"
}
dismiss() { open_app; until_true '[ "$(js "!document.querySelector(\"#timeup\").hidden" 2>/dev/null)" = true ]'; js 'document.querySelector("#timeup .btn").click()' >/dev/null; until_true '! serving' 10; sleep 1; if playing; then echo 'still ringing after Dismiss'; exit 1; fi; }
no_crash() { local all; all=$(adb logcat -d); if grep -E "FATAL EXCEPTION|chromium.*Uncaught" <<<"$all"; then exit 1; fi; }
install_app() {
  adb install -r smoke/old.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS; open_app
  js 'document.querySelector("#fwelcome .go").click(); A.focuspri({ p: 3 })' >/dev/null # the full alarm, unless a test chooses another
}
records() { local all; all=$(adb shell dumpsys notification --noredact | sed -n '/Notification List:/,/^  [A-Z]/p'); grep "NotificationRecord(.*pkg=$P " <<<"$all" || true; }
shown() { local all; all=$(records); grep -q "channel=$1 " <<<"$all"; }
played() { adb logcat -d -s Duskwarden:I | sed -n 's/.*alert played for \([0-9]*\) ms.*/\1/p' | head -1; }
