# Serein Product Plan

## Product goal

Serein is an Android daily companion for people who want a calm, quick-to-scan view of the day alongside prayer times and an optional moment of relaxation. It brings local time, weather context, a daily prayer schedule, and ambient audio together so routine check-ins do not require switching between several apps. The experience should feel quiet and useful rather than demanding attention, and it should make clear when information is live or only a fallback.

This plan describes the current prototype and a direction for its next stages, not a claim that every proposed capability is already available. The current app is a single-module Kotlin and Jetpack Compose Android project; its curated city list is an initial validation surface, not a product limit for all users.

## Who Serein is for

- **People who plan around daily prayers.** They want a glanceable schedule and, if they choose, reminders that fit into a normal day. A typical check-in is to see the next prayer before leaving home or starting a task.
- **People who want local context in one place.** They want the time and a brief weather summary without opening a general-purpose forecast app. A typical check-in is a quick morning glance at conditions and the day's high and low.
- **People seeking a small, low-friction pause.** They want optional ambient sound without opening another app. A typical session is starting a sound profile during a break and stopping it when they return to another task.
- **People with inconsistent connectivity or privacy concerns.** They need to understand whether values are current or sample data and should not have to share precise location to use the current curated-city selector.

These are initial user hypotheses. The first release direction should be validated with people who actually use prayer schedules, weather check-ins, and short relaxation sessions before adding broader feature sets.

## Current prototype

The following describes behavior present in the repository today:

- **Today dashboard:** displays the selected city's date and local clock, weather, the next prayer, alert status, and a Zen shortcut.
- **Weather and prayer data:** loads Open-Meteo weather and AlAdhan prayer times independently for a selected supported city. Location choices are Dhaka, Chattogram, Sylhet, Kolkata, and London; prayer methods include Karachi, ISNA, Muslim World League, Umm Al-Qura, and the Egyptian method. Each source has its own refresh/retry state and timestamped per-choice cache; the UI distinguishes live, saved/offline, stale, and sample-only values.
- **Prayer schedule and optional alerts:** displays Fajr, Sunrise, Dhuhr, Asr, Maghrib, and Isha. Users can opt in to scheduled reminders, which persist and restore after reboot and are scheduled using the selected city's time zone. The app reports when notification settings are unavailable; battery-sensitive alarms may still be late.
- **Zen mode:** generates Forest, Rain, and Ocean audio locally. A media-playback foreground service keeps explicitly started audio running after the Activity backgrounds and provides notification/media-session pause, resume, and stop controls. Audio focus interruptions duck or pause playback, and permanent focus loss stops the session.
- **Settings and accessibility baseline:** users can choose a supported city and prayer method without granting device-location access. Location and method preferences persist; theme, tab, and sound selections use Android saved state. Screen content scrolls at larger text sizes, and navigation/retry controls expose accessibility semantics.
- **Themes:** offers four selectable color palettes.

The current location selector is a curated list, not arbitrary city search or GPS detection. Broader accessibility testing, custom locations, extra prayer adjustments, and additional persisted preferences remain future work rather than existing features.

## Feature priorities

Priorities below connect each user need to an outcome and identify what is already implemented versus what remains recommended.

| Priority | User need | User-visible outcome | Product area / remaining work |
| --- | --- | --- | --- |
| Current baseline | Check time, weather, and prayer schedule together. | Today, Zen, Prayer, and Settings screens use the selected city's local date/time and provider data. | Compose screens and `DashboardRepository`. |
| Current baseline | Understand data freshness and recover from provider failure. | Weather and prayer load independently; each shows loading, retry, live, saved/offline, stale, or explicitly non-current sample status. | Per-city/per-method cache and source-specific state in `DashboardRepository`. |
| Current baseline | Choose a place and calculation convention. | Users can select from five supported cities and five AlAdhan methods; choices persist without device-location permission. | Settings screen and persisted selections; expanding beyond curated choices remains future work. |
| Current baseline | Control reminders and calming audio. | Prayer alerts are opt-in and expose notification availability; Zen audio has foreground media controls and audio-focus behavior. | `PrayerAlerts` and `AmbientAudioService`; device-specific delivery still needs broader testing. |
| Remaining near term | Use a custom place or local prayer adjustment. | Users can enter a city or apply a community-specific adjustment beyond the current preset/method choices. | Validate demand, then add safe location/time-zone input and explicit adjustment controls. |
| Remaining near term | Read and operate the app comfortably. | Scroll and basic semantics support larger text and navigation/retry labels; a full screen-reader, contrast, and touch-target audit is still needed. | Compose semantics, contrast review, scalable spacing, and accessibility testing. |
| Later, validate first | Check key information without opening the app or use it in another language/form factor. | Potential widgets, localization, and adaptive layouts would serve confirmed user demand rather than assumed needs. | Explore only after user research and testing indicate which opportunity has meaningful value. |

## Product principles

1. **Calm by default:** prioritize the daily essentials, avoid unnecessary urgency, and keep reminders and audio opt-in.
2. **Be clear about confidence:** distinguish live, stale, and fallback information instead of presenting all values as equally current.
3. **Respect choice:** make location, prayer calculation preferences, alerts, and audio behavior understandable and controllable as the product grows.
4. **Build from evidence:** deliver the smallest useful improvements first, then validate broader features before committing to them.

## Implementation direction

The app has begun separating concerns: `DashboardRepository.kt` owns provider requests, cache/fallback states, and location/method preferences; `AmbientAudioService.kt` owns ongoing playback; and `PrayerAlerts.kt` owns alarm scheduling. `MainActivity.kt` still coordinates screen state and presentation, so continue extracting testable state/presentation boundaries as the product grows. Remaining implementation priorities are:

1. **Validate data and location behavior.** Test partial provider failures, stale cache labeling, retry, city time-zone changes, and API responses. Add custom locations only if the curated list proves too restrictive; keep device location optional and explain its use if later introduced.
2. **Complete settings and prayer preferences.** The current settings persist the supported city and calculation method. Validate methods with intended users, then consider local adjustments or custom city input with clear defaults, migration behavior, and visible schedule context.
3. **Harden reminder reliability.** Keep reminders opt-in and explain permission/channel settings and battery-related delays. Test alarm replacement, cancellation, reboot restoration, denied/revoked permission, time-zone changes, and representative Android manufacturers.
4. **Exercise audio lifecycle on devices.** The foreground service provides media controls, focus handling, and explicit stop. Verify background playback, calls/interruptions, route changes, process recreation, notification denial, and battery impact across supported API levels.
5. **Finish usability and testability.** Complete screen-reader, contrast, focus-order, touch-target, and large-font audits. Expand tests for settings/data transitions, alert decisions, and audio controls as platform boundaries are separated.

## Distribution path and rationale

An Android-first path is the practical choice because the existing product is a native Android application built with Kotlin and Jetpack Compose, with `minSdk 26` (Android 8.0) and `targetSdk 36`. A GitHub Actions workflow uses JDK 17 and Android SDK 36 to run unit tests, assemble `:app:assembleDebug`, and retain a downloadable debug APK artifact for 14 days. The local equivalent requires JDK 17 plus Android SDK platform 36/build tools 35.0.0. This supports team/device checks without asserting a Play release. Android's notification and audio APIs let the team focus on current users while postponing cross-platform costs until demand is demonstrated.

1. **Local and CI debug builds:** use the Gradle wrapper or the CI-produced APK for developer checks and a small set of team-owned devices or emulators. Validate installation, core navigation, API failure states, lifecycle behavior, and permission flows; this is not a public release.
2. **Internal, then closed Play testing:** distribute first to a small internal group and then a broader invited group. Gather feedback on location setup, prayer-method expectations, reminder reliability, accessibility, battery impact, and everyday usefulness. Resolve high-impact issues before widening access.
3. **Conditional public Google Play release:** consider production publication only after compatibility and quality checks across supported Android versions/devices, privacy disclosures and data-safety details match actual behavior, permission and notification explanations are clear, and release readiness/support processes are in place. No Play listing or release is assumed to exist today.

## Real-world constraints and safeguards

- **Connectivity and freshness:** weather and prayer data depend on remote services. The app loads them independently and uses a matching saved result or visibly non-current sample fallback on failure. The update timestamp and stale label reduce ambiguity, but cached prayer times still need qualification and user confirmation before relying on them.
- **Location, date, and time zones:** supported cities have fixed coordinates and IANA time zones; the app does not infer GPS location or offer arbitrary city search. The displayed clock, provider requests, and prayer alarms use the selected city's time zone. Validate date rollover, travel between selected cities, and daylight-saving transitions where applicable, and minimize location collection and retention.
- **Prayer calculation differences:** the app exposes five AlAdhan methods, but conventions and local adjustments vary. It does not claim that one schedule is universally authoritative; users should review the selected place and method with their local community before relying on alerts.
- **Notifications and alarm delivery:** Android 13 and later require notification permission at runtime; users can also disable app notifications or the prayer channel in system settings. The app surfaces unavailable notification state. `setAndAllowWhileIdle` alarms may be delivered later than the exact scheduled time, and audible behavior depends on the Android notification channel; never promise exact-time delivery.
- **Audio lifecycle and interruptions:** local synthesized audio runs in a media-playback foreground service with notification/media-session controls. Audio focus can duck or pause a session, and permanent focus loss stops it. If notifications are disabled, controls may be less visible; test calls, route changes, app/process lifecycle, and battery impact on real devices.
- **Privacy and trust:** use only the data needed for chosen features, explain external weather/prayer requests, and disclose any future location processing before requesting permission. Keep optional location use optional where feasible, and ensure privacy and store disclosures match observed data flows and retention.
- **Accessibility and localization:** verify screen-reader labels and reading order, contrast, scalable text, and touch targets rather than relying on color or icon glyphs alone. Localize prayer terminology, dates, number/time formats, and explanatory text based on user research; translation and locale-aware formatting are proposed work, not current support guarantees.
- **Android compatibility and maintenance:** `minSdk 26` includes a range of OS versions with different permission, notification, background, and device behaviors. Test representative API levels and manufacturers, especially alarm delivery and lifecycle behavior, and revisit the supported range as dependencies and Play requirements evolve.

## Future opportunities to validate

Home-screen widgets, custom locations beyond the current curated list, additional languages, and layouts for tablets or other adaptive form factors are hypotheses rather than commitments. Validate each with interviews, lightweight prototypes, or usage feedback; prioritize an opportunity only when it solves a demonstrated user problem without undermining the calm, clear daily experience.