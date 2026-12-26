"""Synthesises the alert sounds into the Android project. Run: python3 tools/make_sounds.py"""
import math, struct, wave
from pathlib import Path

RATE, OUT = 22050, Path(__file__).parent.parent / 'android/app/src/main/res/raw'

def render(name, seconds, notes, partials, decay, drive):
    buf = [0.0] * int(RATE * seconds)
    for start, freq, length in notes:
        first = int(start * RATE)
        for i in range(min(int(length * RATE), len(buf) - first)):
            t = i / RATE
            env = min(1, t / .004) * math.exp(-decay * t) * min(1, (length - t) / .02)
            buf[first + i] += env * sum(a * math.sin(2 * math.pi * freq * m * t) for m, a in partials)
    peak = max(map(abs, buf))
    data = [math.tanh(drive * x / peak) / math.tanh(drive) * .97 for x in buf]
    with wave.open(str(OUT / name), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE)
        w.writeframes(b''.join(struct.pack('<h', int(x * 32767)) for x in data))

BELL = [(1, 1), (2.01, .5), (3.02, .3), (4.2, .15)]
render('alert_normal.wav', 1.5, [(0, 880, 1.2), (.18, 1318.5, 1.3)], BELL, 4, 1.5)
render('alert_important.wav', 3.0, [(b + o, f, .7) for b in (0, 1.0, 2.0) for o, f in ((0, 988), (.16, 1319), (.32, 1760))], BELL, 5, 2.5)
render('alert_urgent.wav', 2.0, [(b + o, f, .13) for b in (0, 1.0) for o, f in ((0, 1568), (.15, 2093), (.30, 1568), (.45, 2093))], [(1, 1), (2, .5), (3, .4)], 1, 3)
# The focus alarm: a rising siren of fast square-ish beeps, so it is hard to sleep or work through.
render('alert_focus.wav', 2.4, [(i * .1, f, .085) for i, f in enumerate([1200, 1500, 1800, 2200, 2600, 3000] * 2 + [2600, 3100] * 6)], [(1, 1), (3, .45), (5, .25), (.5, .4)], .5, 5)
