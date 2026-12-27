# Serein

Serein is a native Android daily companion for checking local time, weather, prayer times, and optional ambient relaxation in one calm, quick-to-scan app. This prototype supports a small set of selectable cities, user-chosen prayer calculation methods, and opt-in reminders; see the [Serein product plan](docs/serein-product-plan.md) for its user goals, implemented baseline, and remaining roadmap.

## Included in this first build

- Clock and date for the selected city's time zone
- Weather and daily high/low through Open-Meteo, with timestamped cached values and clearly labeled offline/sample states
- Prayer times through AlAdhan with selectable supported locations and calculation methods
- Optional Android prayer reminders, restored after reboot and scheduled against the selected city's time zone
- Locally synthesized Forest, Rain, and Ocean audio, managed by a foreground media service with notification controls
- Four selectable color themes
- Saved location and prayer-method preferences; theme, tab, and sound selections restore with Android saved state

## Current data and platform limits

The selectable city list is currently limited to Dhaka, Chattogram, Sylhet, Kolkata, and London; there is no GPS-based location detection or arbitrary city search. Weather and prayer data come from external providers, and a network failure uses the matching saved result when available or visibly labeled sample values otherwise. Prayer calculation conventions differ, so review the selected method with your local community before relying on times. Android notification permission, app notification settings, and battery-sensitive alarm delivery can affect reminders; `setAndAllowWhileIdle` may deliver them after the scheduled minute. Reminders use the Android notification channel sound, which can be configured in system settings. Zen playback continues after the app backgrounds and can be controlled from its foreground notification; audio focus interruptions may pause playback.

## Build a debug APK

Use JDK 17 and Android SDK platform 36 with build tools 35.0.0. From Windows PowerShell, run:

```powershell
.\gradlew.bat :app:assembleDebug
```

The APK is written to `app\build\outputs\apk\debug\app-debug.apk`. GitHub Actions also runs unit tests and assembles the debug APK on pushes, pull requests, or manual dispatch; download the `serein-debug-apk` artifact from the workflow run. This is a debug build process, not a Play Store release.

Open this directory in Android Studio and sync the Gradle project. The app targets Android 8.0 and newer (`minSdk 26`).
