#!/usr/bin/env bash
# Checks the in-app update: the installed app finds, downloads and installs a newer build, and keeps its data.
# Expects the current build in smoke/old.apk and a 9.9.9 build in smoke/new.apk.
set -euo pipefail
# Reads everything before searching: with pipefail, "| grep -q" can fail on a match because it quits early.
has() { local all; all=$(cat); grep -q "$1" <<<"$all"; }
P=io.github.snoopyzak.duskwarden
js() { node tests/cdp.js "$1"; }
wait_js() { for _ in $(seq 30); do if [ "$(js "$1" 2>/dev/null)" = true ]; then return 0; fi; sleep 2; done; echo "timed out: $1"; js 'JSON.stringify(U)' || true; return 1; }
tap() { # taps the first system button with this exact text
  for _ in $(seq 15); do
    adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1 || true; adb pull /data/local/tmp/ui.xml smoke/ui.xml >/dev/null
    xy=$(python3 - "$1" <<'PY'
import re, sys
s = open('smoke/ui.xml').read()
m = re.search(r'text="%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % re.escape(sys.argv[1]), s, re.I)
if m:
    a, b, c, d = map(int, m.groups()); print((a + c) // 2, (b + d) // 2)
PY
)
    if [ -n "$xy" ]; then adb shell input tap $xy; return 0; fi
    sleep 2
  done
  echo "no button: $1"; adb exec-out screencap -p > smoke/no-button.png; return 1
}

python3 - <<'PY'
import hashlib, json
b = open('smoke/new.apk', 'rb').read()
def release(digest):
    return json.dumps({'tag_name': 'v9.9.9', 'body': 'A test update.', 'assets': [{'name': 'new.apk', 'size': len(b), 'digest': 'sha256:' + digest, 'browser_download_url': 'http://10.0.2.2:8099/new.apk'}]})
open('smoke/latest.json', 'w').write(release('0' * 64))
open('smoke/good.json', 'w').write(release(hashlib.sha256(b).hexdigest()))
PY
python3 -m http.server 8099 -d smoke >/dev/null 2>&1 & server=$!
trap 'adb logcat -d > smoke/logcat-update.txt; kill $server' EXIT
adb install -r smoke/old.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c

adb shell am start -W -n $P/.MainActivity
wait_js 'typeof U === "object"'
# Finish the welcome screen as a person would, with a name and one habit.
js 'document.querySelector("#wname").value = "Keeps data"; document.querySelector("[data-act=pick]").click(); document.querySelector("#fwelcome .go").click()'
wait_js 'S.ver === VERSION && S.tasks.length === 1'; echo 'ok: the welcome screen sets things up'
js 'A.check()'
wait_js 'U.state === "ready" && U.v === "9.9.9"'; echo 'ok: the app found the new version'
wait_js 'document.querySelector(".upd").textContent.includes("Update now")'
adb exec-out screencap -p > smoke/5-update-card.png

js 'A.update()'
wait_js 'U.state === "permit"'; echo 'ok: it asks for permission first'
adb shell appops set $P REQUEST_INSTALL_PACKAGES allow; sleep 3
if ! adb shell pidof $P >/dev/null; then adb shell am start -W -n $P/.MainActivity; wait_js 'U.state === "ready"'; fi

js 'A.update()'
wait_js 'U.state === "error"'; echo 'ok: a download with the wrong fingerprint is refused'
cp smoke/good.json smoke/latest.json
js 'document.querySelector("[data-act=update]").click()'
tap Update
for _ in $(seq 30); do adb shell dumpsys package $P | has 'versionName=9.9.9' && break; sleep 2; done
adb shell dumpsys package $P | has 'versionName=9.9.9'; echo 'ok: the app updated itself'
for _ in $(seq 10); do adb shell dumpsys notification --noredact | has 'Duskwarden is up to date' && break; sleep 2; done
adb shell dumpsys notification --noredact | has 'Duskwarden is up to date'; echo 'ok: a notification offers to reopen it'
# The emulator's Play services sometimes crash and take connected apps down, so reopen if needed.
grep_dead() { adb logcat -d | has 'in dying proc com.google.android.gms'; }
for _ in $(seq 20); do
  if ! adb shell pidof $P >/dev/null || ! adb shell dumpsys activity activities | grep ResumedActivity | has $P; then adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 4; fi
  seen=$(js 'JSON.stringify([VERSION, S.name, S.ver, S.tasks.length])' || true); echo "after update: $seen"
  if [ "$seen" = '["9.9.9","Keeps data","9.9.9",1]' ]; then break; fi
  sleep 3
done
[ "$seen" = '["9.9.9","Keeps data","9.9.9",1]' ]; echo 'ok: data survived the update'
if grep_dead; then echo 'note: Play services crashed on the emulator, skipping the first-open message'
else [ "$(js 'document.querySelector("#sheet").textContent.includes("new in 9.9.9")')" = true ]; echo 'ok: it says what is new'; fi

# Look at every screen on a real device.
alive() { if ! adb shell pidof $P >/dev/null; then echo 'note: the app was gone, reopening it'; adb logcat -d | grep -E "Killing .*$P" || true; adb shell am start -W -n $P/.MainActivity >/dev/null; wait_js 'typeof U === "object"'; fi; }
alive
js 'hide(); A.rankok(); S = fresh(); demo(); commit()' >/dev/null
for t in home list note focus me; do alive; js "A.tab({ t: '$t' })" >/dev/null; sleep 1; adb exec-out screencap -p > smoke/screen-$t.png; done
alive; js 'A.page({ p: "settings" })' >/dev/null; sleep 1; adb exec-out screencap -p > smoke/screen-settings.png
alive; js 'A.tab({ t: "home" }); taskSheet()' >/dev/null; sleep 3; adb exec-out screencap -p > smoke/screen-form.png
alive; js 'S = fresh(); hide(); draw(); welcome()' >/dev/null; sleep 2; adb exec-out screencap -p > smoke/screen-welcome.png
adb logcat -d > smoke/logcat-update.txt
if grep -E "FATAL EXCEPTION|chromium.*Uncaught" smoke/logcat-update.txt; then exit 1; fi
echo 'ok: no crashes while updating'
