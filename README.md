# Duskwarden

A dark fantasy daily planner for Android. Finish tasks to earn XP, and watch Vesper, a hooded lantern-bearer, gather wisps, an owl and antlers as you climb seven ranks.

<p><img src="docs/home.png" width="240" alt="Tasks screen"> <img src="docs/list.png" width="240" alt="Checklists screen"> <img src="docs/me.png" width="240" alt="Warden screen with level and stats"></p>

## Install

1. On your phone, download the APK from the [latest release](https://github.com/snoopyzak/duskwarden/releases/latest).
2. Open it and allow installs from your browser when Android asks.
3. Allow notifications the first time you add a timed task.

Requires Android 8.0 or newer.

## Features

- **Tasks** with dates, times, three priorities, weekday repeats and notes. Unfinished ones carry over.
- **Quick add**: type `gym 6pm tomorrow !!` or `standup 9:15 weekdays`.
- **Reminders** that ring with the app closed and survive a restart, with Done and Snooze buttons.
- **Checklists** you can reuse, duplicate, or fill by pasting several lines.
- **Notes** with search and pinning. Share text from any app to save it here.
- **Focus timer**, streaks, levels and a seven-day chart.
- **Your own hero picture**, plus backup and restore to a file.

The app works offline. It has no accounts, ads or tracking, and does not request internet access.

## Try it in a browser

```sh
python3 -m http.server -d web 8000
```

Open <http://localhost:8000> for a simulated phone running the same code.

## Build

You need JDK 17 and the Android SDK (platform 35).

```sh
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

For a signed release, create `android/keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then run `./gradlew assembleRelease`.

## How it is organised

| Path | What it holds |
| --- | --- |
| `web/app` | The app: rules in `logic.js`, screens in `app.js`, hero drawing in `art.js` |
| `web/index.html` | The phone simulator |
| `android` | The Android shell: storage, alarms, notifications, sharing |
| `tests` | Logic tests and the emulator check that CI runs |

Run the logic tests with `node --test tests/logic.test.js`.

The bundled fonts, Chakra Petch and Barlow, use the SIL Open Font License. Their licences are in `web/app/fonts`.
