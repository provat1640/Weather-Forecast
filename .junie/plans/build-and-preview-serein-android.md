---
sessionId: session-261227-201022-t8qh
---

# Requirements

### Goal
Implement the Serein product plan's near-term user-facing priorities in the Android app, support intentional Android lifecycle behavior, and provide a CI process that builds a downloadable debug APK.

### User Needs
- Get a calm, quick-to-scan daily view with local time, weather, and prayer schedule.
- Access prayer reminders and a short ambient relaxation experience without navigating multiple apps.
- Understand when values are live versus fallback, and retain useful behavior with limited connectivity.
- Control location, notification, and audio behavior transparently as the product grows.
- Keep chosen location, prayer method, theme, sound profile, and current tab across app recreation.
- Continue an explicitly started Zen audio session while the app is backgrounded, with visible system controls and a clear stop action.
- Obtain a repeatable debug APK build from CI without requiring a developer's local Android Studio setup.

### Feature Priorities
- **Retain:** Today/Zen/Prayer screens, optional prayer alerts, local ambient sound profiles, and themes.
- **Implement:** user-selectable locations and prayer calculation methods; independent weather/prayer loading, error, freshness, and retry states; persisted settings; accessible controls; explicit alert status; foreground audio playback with lifecycle and interruption handling; UI state restoration.
- **Build delivery:** add CI automation that assembles `:app:assembleDebug` and publishes the APK as a workflow artifact.
- **Defer:** widgets, localization, and adaptive layouts until validated with users.

### Scope
- Implement the near-term app capabilities listed above without adding unrequested product surfaces such as widgets or cross-platform clients.
- Keep location selection manual/optional; do not require device-location permission.
- Keep playback user-started, continue it in a properly declared foreground service while backgrounded, and provide stop controls.
- Add CI debug-APK packaging and artifact upload; do not claim a Play release or public distribution.
- Update the README with implemented behavior and the CI artifact/build process, preserving accurate data/platform limitations.

# Technical Design

### Current Implementation
The repository is a single-module native Android project (`settings.gradle.kts` includes `:app`) using Kotlin and Jetpack Compose. `MainActivity.kt` currently combines UI, state, fixed-Dhaka network requests, sample fallbacks, and an in-process `AudioTrack`; UI selections are not saved and audio is not managed by a background service. `PrayerAlerts.kt` persists alert state and schedules prayer alarms. The manifest declares internet, notification, and boot permissions/receivers. The app uses `minSdk 26` and `targetSdk 36`; the previous APK attempt failed because the configured Compose artifacts required a newer compile SDK/toolchain than the project configured.

### Proposed Changes
Separate data/settings and audio lifecycle responsibilities enough to make the chosen location/method, freshness states, foreground playback, and restoration testable. Retain the product plan as rationale, but update it and the README so implemented capabilities are clearly distinguished from remaining hypotheses.

### Distribution and Justification
Use the existing native Android/Gradle project and add a CI workflow for reproducible debug APK builds and artifact retention. Keep internal/closed testing and a conditional future Play release as distribution recommendations only; do not publish or assert that a listing exists. Pin compatible Gradle, Android Gradle Plugin, SDK, and Compose versions so CI can assemble the app.

### Real-World Considerations and Future Direction
Cover independent provider failures and stale-data labeling, location/time-zone correctness, prayer-method differences, notification permission and battery-sensitive alarm delivery, foreground-service requirements and audio focus, privacy minimization, accessibility, and Android-version compatibility. Treat widgets, localization, and adaptive layouts as future hypotheses rather than commitments.

### File Structure
- Update app implementation and manifest for settings/data states, lifecycle persistence, and foreground audio.
- Add a CI workflow that builds and uploads the debug APK.
- Update `README.md` and `docs/serein-product-plan.md` to reflect what is now implemented and what remains proposed.

# Validation

### Documentation Checks
- Verify selectable location/method, per-source loading/error/freshness/retry behavior, and persistence on recreation.
- Verify foreground audio continues in background and has user-accessible stop behavior; check notification and audio-focus handling.
- Verify notification permission/alert states and accessible labels/touch targets.
- Confirm CI uses the project's wrapper and compatible toolchain, runs `:app:assembleDebug`, and uploads the resulting APK.
- Verify README and product plan distinguish implemented behavior from deferred opportunities and describe actual constraints accurately.

# Delivery Steps

### ✓ Step 1: Implement configurable and resilient daily data
Users can choose a supported location and prayer method, understand each data source's status, retry failed loads, and retain useful last-known values.
- Add manual location selection and persisted prayer calculation preferences without requiring device location permission.
- Separate weather and prayer loading so one provider can fail without hiding the other's data; show loading, error/offline, last-updated/stale, and retry behavior.
- Persist settings and timestamped last-known-good data with correct location time-zone handling.

### ✓ Step 2: Implement lifecycle-safe settings and audio behavior
UI selections survive recreation, while explicitly started audio continues in background with clear system controls.
- Restore selected tab, theme, and sound profile across activity recreation/process restoration.
- Move audio playback into a foreground service with media-playback permission/type, notification controls, audio-focus handling, and reliable stop/cleanup behavior.
- Keep alerts opt-in and make permission/disabled/delivery limitations visible and accessible.

### ! Step 3: Add CI APK packaging and validate the app
The repository has a repeatable CI path that produces an installable debug APK and the updated documentation accurately describes implemented behavior.
- Resolve the incompatible Android/Compose toolchain with compatible pinned versions and add a CI workflow to assemble and upload the debug APK artifact.
- Add or update focused tests for settings/data-state decisions and lifecycle behavior where practical; run relevant tests and `:app:assembleDebug`.
- Update README/product-plan content, inspect the final diff, and report APK artifact availability or any external CI/emulator blocker.