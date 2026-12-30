# BlinkCare Privacy Policy

BlinkCare is designed to protect your eyes while keeping your data completely private on your own phone.

## Data Collection & Storage
- **No personal data collected**: BlinkCare does not collect, share, sell, or upload any personal data, analytics, or crash reports.
- **No internet required**: All features run 100% offline on your device.
- **Local storage only**: Your reminder settings, daily blink counts, and streak history are stored locally in Android `SharedPreferences` on your device and can be cleared anytime via Android App Info.

## Camera Permission (20-Inch Viewing Distance Monitor)
- BlinkCare optionally requests the `CAMERA` permission solely to estimate the distance between your eyes and your phone screen (target: 20+ inches / ~50 cm).
- Front-camera frames are analyzed momentarily in memory using on-device Google ML Kit Face Detection and immediately discarded.
- **No photos, videos, or facial biometric templates are ever saved to disk or transmitted over the network.**
- You can disable viewing-distance monitoring or revoke camera permission at any time.

## Other Permissions
- **Notifications (`POST_NOTIFICATIONS`)**: Used to show the silent screen-time tracker and blink break reminders.
- **Display over other apps (`SYSTEM_ALERT_WINDOW`)**: Used to automatically open the "Time to blink" prompt and show the "Too close" distance warning pill while using other apps.
- **Foreground service (`FOREGROUND_SERVICE_SPECIAL_USE`, `FOREGROUND_SERVICE_CAMERA`)**: Keeps active screen-time tracking and distance checks running reliably while your screen is on (automatically pauses when your screen turns off).
