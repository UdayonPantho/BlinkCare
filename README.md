# BlinkCare

A native Android (Kotlin + Jetpack Compose) eye-care companion that tracks active mobile screen-on usage, automatically opens a guided 60-second blink break every 15 minutes, and continuously monitors viewing distance to keep your phone at least 20 inches (~50 cm) from your eyes.

## Features

- **Active Screen-On Tracking**: Counts only active phone screen time via a lightweight foreground service (`BlinkMonitorService`), automatically pauses when the screen turns off (0% ticker wakeups), and resets automatically after a few minutes off (configurable `2m / 3m / 5m / 10m`).
- **Automatic Prompt & 60-Second 4-Stage Break**:
  - Automatically opens BlinkCare into a `"Time to blink 👀"` screen with **Start 60s Break**, **Snooze 5 min**, and **Skip** once your interval finishes.
  - **1. Slow blinks (15s)**: Close gently, pause 2s, open (5 reps).
  - **2. Squeeze blinks (15s)**: Close, lightly squeeze lids 2s, relax & open (4 reps).
  - **3. Far focus (20s)**: Look ~20 feet (6 m) away and blink naturally.
  - **4. Eye circles (10s)**: Keep head still and circle eyes once clockwise, once counter-clockwise.
- **Always-On 20-Inch Viewing Distance Guard**:
  - Samples momentary low-res front-camera frames on-device using **ML Kit Face Detection** and hardware Camera2 focal-length intrinsics (no photos or videos are ever stored).
  - Warns immediately when held closer than 20 inches (customizable `14"–28"` with calibration offset) and re-nudges every 12 seconds until you move back.
- **Quick Pause Modes & Streak Stats**:
  - Pause reminders for **Driving**, **Gaming**, or **Meeting** (`30m / 1h / 2h / Until resumed`).
  - Tracks daily break goals, current & best streaks, and a 7-day history chart.

## Building Locally

Requires JDK 17+ and Android SDK (API 35).

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
