#!/usr/bin/env bash
# A phone that started with 1.2.0 must play the right sound for each priority after updating.
. tests/timer-lib.sh sounds
channels() { adb shell dumpsys notification --noredact | grep "NotificationChannel{" | grep -E "mId='alert_" || true; }
sound() { local all; all=$(channels); grep "mId='$1'" <<<"$all" | grep -oE 'mSound=[^,]*' | head -1; }
adb install -r smoke/v1.2.0.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS; open_app
was=$(sound alert_normal_1); echo "in 1.2.0, normal tasks: $was"; [[ "$was" =~ /[0-9]+$ ]]
js 'document.querySelector("#fwelcome .go").click()' >/dev/null
adb install -r smoke/old.apk; adb logcat -c; open_app; channels > smoke/channels.txt
for s in normal important urgent; do now=$(sound "alert_${s}_2"); echo "now, $s: $now"; [ "$now" = "mSound=android.resource://$P/raw/alert_$s" ]; done
echo 'ok: each priority has its own sound again'
[ -z "$(grep -E "mId='alert_(normal|important|urgent)_1'.*mDeleted=false" smoke/channels.txt || true)" ]; echo 'ok: the old channels are gone'

# The sound named that way really plays, for as long as the soft chime lasts (1.5 s; the important one takes 3).
adb shell cmd audio set-ringer-mode NORMAL 2>/dev/null || true
js 'N.test(1)' >/dev/null; until_true 'shown alert_normal_2' 15; sleep 6; adb shell dumpsys audio > smoke/audio-normal.txt
python3 - <<'PY'
import re, datetime
t = lambda s: datetime.datetime.strptime(s, '%H:%M:%S:%f')
s = open('smoke/audio-normal.txt').read(); ids = re.findall(r'player piid:(\d+) new AudioAttributes.*USAGE_NOTIFICATION ', s) or re.findall(r'new player piid:(\d+).*systemui|new player piid:(\d+) uid/pid:101\d\d/', s)
ids = [i if isinstance(i, str) else next(filter(None, i)) for i in ids]; assert ids, 'no notification sound was played'
i = ids[-1]; ev = re.findall(r'\d\d-\d\d (\d\d:\d\d:\d\d:\d+) (?:player piid:%s event:(\w+)|(releasing) player piid:%s)' % (i, i), s); print(ev)
start = next(t(a) for a, b, c in ev if b == 'started'); end = next(t(a) for a, b, c in ev if (b in ('paused', 'stopped') or c) and t(a) > start)
n = (end - start).total_seconds(); assert n < 2.6, 'it played for %.1f s, like the important sound' % n; print('ok: the soft chime plays, %.1f s' % n)
PY
[ -z "$(adb logcat -d | grep -E "error loading sound for android.resource://$P" || true)" ]; echo 'ok: Android could load it' # the emulator lacks its own default sound

# An important task after the same update.
adb logcat -c; js 'N.test(2)' >/dev/null; until_true '[ -n "$(played)" ]' 20; ms=$(played); [ "$ms" -ge 2800 ] && [ "$ms" -le 6000 ]; echo "ok: the important sound plays in full, $ms ms"
no_crash; echo 'ok: no crashes'
