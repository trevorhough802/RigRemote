# Rig Remote

A native Android controller for the Dr. Dabber Switch 2 over Bluetooth Low Energy.
Kotlin + Jetpack Compose, minSdk 26, targetSdk 37. The wire protocol is documented in `PROTOCOL.md`.

- Works fully offline. The internet is used only for the optional firmware check/download.
- No accounts, no analytics.
- Remembers the last rig and reconnects straight to it (no scan) whenever the app is in the foreground.

## Build

Needs JDK 21 and the Android SDK (platform 37.2).

```
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk` (package `app.rigremote.debug`).
Install with `adb install -r app/build/outputs/apk/debug/app-debug.apk`, or copy it to the phone and open it.

Tests (protocol, estimator, and a full UI run against the mock rig; screenshots go to `app/build/screenshots/`):

```
./gradlew testDebugUnitTest
```

## Automatic builds

GitHub Actions (`.github/workflows/build.yml`) builds the debug APK and runs every test on each push and pull request.

- **Every push:** the APK is attached to the workflow run (Actions tab → the run → Artifacts), named `RigRemote-0.1.<build>-<commit>.apk`.
  Test reports and the mock-rig screenshots are attached too.
- **Pushes to `main`:** after a green build, the `latest` release is replaced with the new APK at a fixed link:
  `https://github.com/trevorhough802/rigremote/releases/download/latest/RigRemote-latest.apk`
- The version number is the build number (`0.1.<build>`), so each build installs as an update.
- All builds are signed with the debug key in `app/debug.keystore`, so updates install over each other and keep your data.
  That key is for personal debug builds only. It is public in this repo, so don't use it for a store release.

## Features

| Screen | What it does |
|---|---|
| Control | Live temperature, start/stop/extend heat cycle, preset picker, battery, total dabs, "~N cycles left" |
| Live temp | During a session: ±5 buttons or type an exact value, anywhere from 250–650 °F / 121–343 °C. Never changes the saved preset (see below). |
| Lights | 8 solid colors + Stealth, themes, Christmas and Halloween modes, brightness |
| Presets | 5 rig slots (temperature, hold time, heating profile written to the rig; names kept on the phone) plus an unlimited saved-preset library you can load into any slot |
| History | Every heat cycle (preset, temperature, battery start→end) and average battery per cycle by temperature |
| Settings | Rename rig, °F/°C, haptics, auto shut-off, cleaning assist, auto-reconnect, mock device, optional firmware update |
| Debug | Tap the version in Settings → About 7 times. Raw BLE hex log (copy/share), raw command sender, write lock, confirm-each-write, offset-limit tuning |

### Live temperature beyond ±50°
The rig's in-session offset is one signed byte, and the official app limits it to ±50°. Within that range we use the offset.
Beyond it, the app temporarily writes the target into the active preset slot and **automatically writes the original back**
when the session ends, when you switch presets, or on the next connection if the app was closed mid-session
(the pending restore is saved to disk).

### Battery estimate
Each cycle is logged with battery % at start and end. A cycle counts only if it finished while connected, lasted at least
15 s, had no charging, and had no live temperature change. Temperatures are grouped in 10 °F buckets.
3 cycles at a temperature are needed for "~N cycles left". Before that it shows "learning" plus a rough estimate from nearby temperatures.

### Firmware (optional, never forced)
A background check runs a few seconds after connecting, only when online, at most every 6 hours, with 5-second timeouts.
It never blocks or slows anything. If an update exists, a dismissible banner appears. Installing happens only when you tap
Install and confirm. The image is SHA-256 verified, sent in 16-byte blocks, and CRC-checked by the rig every 2 KB; any
mismatch aborts before the final "ota finish". Battery-board updates are not installed by this app (the official procedure
looks incomplete for large images).

## Online features

Google sign-in, cloud backup and the live leaderboard and globe run on a free Firebase project.
They switch on once `app/google-services.json` is in the repository; see [FIREBASE.md](FIREBASE.md).
Without it, the app is fully offline and the Social tab shows sample people.

## Safety for first contact with the real rig
- **Write lock is ON by default.** Every write to a real rig is blocked (and logged as BLOCKED) until you turn it off in Debug.
  The mock device ignores the lock.
- Factory reset and serial/model provisioning opcodes (B8, D3, D4) are always blocked unless explicitly allowed in Debug.
- No settings frame is sent before the rig has reported its status, so unknown fields are never sent as zero.
