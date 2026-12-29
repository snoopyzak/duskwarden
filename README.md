# Duskwarden

A dark fantasy daily planner for Android. Finish tasks to earn XP, and watch Vesper, a hooded lantern-bearer, gather wisps, an owl and antlers as you climb seven ranks.

<p><img src="docs/home.png" width="240" alt="Tasks screen"> <img src="docs/list.png" width="240" alt="Checklists screen"> <img src="docs/me.png" width="240" alt="Warden screen with level and stats"></p>

## Install

1. On your phone, download the APK from the [latest release](https://github.com/snoopyzak/duskwarden/releases/latest).
2. Open it and allow installs from your browser when Android asks.
3. Allow notifications when the app asks, so reminders can ring.

You only do this once. When a new version is out, a card appears in the app: tap **Update now** and confirm. Your data stays. You can also check in Profile > Settings > App updates.

Requires Android 8.0 or newer.

## Features

- **Tasks** with dates, times, three priorities, daily, weekday or monthly repeats, and notes. Unfinished ones carry over.
- **Quick add**: type `gym 6pm tomorrow !!` or `standup 9:15 weekdays`.
- **Reminders** that ring with the app closed and survive a restart, with Done and Snooze buttons. Normal tasks chime, important ones ring at alarm volume, and urgent ones open a full-screen alarm that rings until you answer.
- **Checklists** you can reuse, duplicate, or fill by pasting several lines.
- **Notes** with search and pinning. Share text from any app to save it here.
- **All tasks** in one searchable list, and a morning reminder to plan the day.
- **Focus timer** that counts down in the notification panel with the app closed and the screen off, then alerts you on time. Pick a chime, a loud alert or an alarm that rings until you dismiss it. Streaks, levels and a seven-day chart too.
- **Make it yours:** 8 themes, any accent colour, four skies, animated or plain backgrounds, your own pictures, text size, task style and more.
- **Backup and restore** to a file.

The app works offline and has no accounts, ads or tracking. It goes online only to look for updates on GitHub, which you can switch off.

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

## Release a new version

1. Raise `versionCode` and `versionName` in `android/app/build.gradle`, and update `NEWS` in `web/app/app.js`.
2. Build with `./gradlew assembleRelease`, using the same signing key as before.
3. Create a GitHub release tagged `v` plus the version, such as `v1.2.0`, with the APK attached. Its notes appear in the app as plain text.

Installed apps then offer the update.

## How it is organised

| Path | What it holds |
| --- | --- |
| `web/app` | The app: rules in `logic.js`, screens in `app.js`, hero drawing in `art.js` |
| `web/index.html` | The phone simulator |
| `android` | The Android shell: storage, alarms, notifications, sharing |
| `tools` | The script that generates the alert sounds |
| `tests` | Logic tests and the emulator check that CI runs |

Run the logic tests with `node --test tests/logic.test.js`.

The bundled fonts, Chakra Petch and Barlow, use the SIL Open Font License. Their licences are in `web/app/fonts`.

## License

[MIT](LICENSE). The bundled fonts keep their own licence.
