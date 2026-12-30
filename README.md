# BlinkCare (Android + Windows Desktop)

An open-source eye-care companion for **Android** (Kotlin + Jetpack Compose) and **Windows Desktop** (Electron + offline MediaPipe) that tracks active screen usage, automatically opens a guided 60-second blink break every 15 minutes, and continuously monitors viewing distance to keep your screen at least **20 inches (~50 cm)** from your eyes.

## Download

Grab the latest pre-built installers from the [**GitHub Releases**](https://github.com/UdayonPantho/BlinkCare/releases) page:

### Windows Desktop
- **`BlinkCare-Setup-vX.Y.Z.exe`** *(Recommended — 1-click installer with Start Menu & system tray auto-start)*
- **`BlinkCare-Portable-vX.Y.Z.exe`** *(Run directly without installing)*

### Android
- **`BlinkCare-vX.Y.Z-arm64.apk`** *(Recommended — ~14 MB shrunk build for modern 64-bit phones)*
- **`BlinkCare-vX.Y.Z-universal.apk`** *(Works on all Android 8.0+ / API 26+ devices)*

## Features (Android & Desktop)

- **Active Screen-Time Tracking**: Counts only active phone or PC screen time, auto-pauses when idle or screen-off/locked, and resets automatically after a few minutes away (`2m / 3m / 5m / 10m`).
- **Automatic `"Time to blink 👀"` Prompt & 60-Second 4-Stage Break**:
  - Automatically pops open over other apps with **Start 60s Break**, **Snooze 5 min**, and **Skip**.
  - **1. Slow blinks (15s)**: Close gently, pause 2s, open (5 reps).
  - **2. Squeeze blinks (15s)**: Close, lightly squeeze lids 2s, relax & open (4 reps).
  - **3. Far focus (20s)**: Look ~20 feet (6 m) away and blink naturally.
  - **4. Eye circles (10s)**: Keep head still and circle eyes once clockwise, once counter-clockwise.
- **Always-On 20-Inch Viewing Distance Guard**:
  - Runs **100% on-device** using ML Kit (Android) or bundled MediaPipe Face Landmarker WASM (Windows) — **no photos or video are ever saved** (see [PRIVACY.md](PRIVACY.md)).
  - Displays a live floating warning pill (`⚠️ Too close · Move back to 20"+ away`), gentle recurring reminders every 12s, and 1-click **Calibrate 20"** support on Desktop.
- **Quick Pause Modes & Streak Stats**:
  - Pause reminders for **Driving / Meeting / Gaming / Presentation** (`30m / 1h / 2h / Until resumed`).
  - Tracks daily break goals, current & best streaks, and a 7-day history chart.

## Building Locally

### Android
```bash
./gradlew testDebugUnitTest assembleRelease
```

### Windows / Desktop
```bash
cd desktop
npm install
npm test
npm run start        # Run locally in dev mode
npm run build:win    # Build Windows Setup + Portable .exe in desktop/dist/
```
