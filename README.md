# BlinkCare

A native Android (Kotlin + Jetpack Compose) eye-care companion that tracks active mobile screen-on usage, automatically opens a guided 60-second blink break every 15 minutes, and continuously monitors viewing distance to keep your phone at least 20 inches (~50 cm) from your eyes.

## Download

Grab the latest pre-built Android APK from the [**Releases**](https://github.com/UdayonPantho/BlinkCare/releases) page:
- **`BlinkCare-vX.Y.Z-arm64.apk`** *(Recommended — smaller build for modern 64-bit Android phones)*
- **`BlinkCare-vX.Y.Z-universal.apk`** *(Works on all Android 8.0+ / API 26+ devices)*

## Features

- **Active Screen-On Tracking**: Counts only active phone screen time via a lightweight foreground service (`BlinkMonitorService`), pauses automatically when the screen turns off (0% ticker wakeups), and resets after a screen-off eye break (configurable `2m / 3m / 5m / 10m`).
- **Automatic Prompt & 60-Second 4-Stage Break**:
  - Automatically opens BlinkCare into a `"Time to blink 👀"` screen with **Start 60s Break**, **Snooze 5 min**, and **Skip**.
  - **1. Slow blinks (15s)**: Close gently, pause 2s, open (5 reps).
  - **2. Squeeze blinks (15s)**: Close, lightly squeeze lids 2s, relax & open (4 reps).
  - **3. Far focus (20s)**: Look ~20 feet (6 m) away and blink naturally.
  - **4. Eye circles (10s)**: Keep head still and circle eyes once clockwise, once counter-clockwise.
- **Always-On 20-Inch Viewing Distance Guard**:
  - Samples momentary low-res front-camera frames 100% on-device using **ML Kit Face Detection** and hardware Camera2 intrinsics (**no photos or videos are ever saved** — see [PRIVACY.md](PRIVACY.md)).
  - Warns immediately when held closer than 20 inches (customizable `14"–28"` + calibration offset) and re-nudges every 12 seconds until you move back.
- **Quick Pause Modes & Streak Stats**:
  - Pause reminders for **Driving**, **Gaming**, or **Meeting** (`30m / 1h / 2h / Until resumed`).
  - Tracks daily break goals, current & best streaks, and a 7-day history chart.

## Automated GitHub Releases

This repo includes [`.github/workflows/release.yml`](.github/workflows/release.yml), which automatically runs unit tests, builds R8-shrunk `arm64` and `universal` Release APKs, and publishes them on **GitHub Releases** whenever you push a version tag (e.g. `git tag v1.4.0 && git push origin v1.4.0`) or click **Actions → Build & Publish Android Release → Run workflow**.

### Setting Up a Permanent Release Signing Key (Recommended)
1. Generate a keystore locally (keep this file backed up safely and never commit it):
   ```bash
   keytool -genkey -v -keystore blinkcare-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias blinkcare
   ```
2. Base64-encode it:
   ```bash
   base64 -w 0 blinkcare-release.jks
   ```
3. In your GitHub repo, go to **Settings → Secrets and variables → Actions** and add:
   - `KEYSTORE_BASE64` — base64 string from step 2
   - `KEYSTORE_PASSWORD` — your keystore password
   - `KEY_ALIAS` — `blinkcare`
   - `KEY_PASSWORD` — your key password

## Building Locally

Requires JDK 17+ and Android SDK (API 35).

```bash
./gradlew testDebugUnitTest assembleRelease
```
