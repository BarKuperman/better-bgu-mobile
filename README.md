# Better BGU (Android)

Native Android client for **Ben-Gurion University (BGU) Moodle 4.5**, built with Jetpack Compose and Material 3 for phones and tablets.

## Highlights

- **Course Workspace:** Pin/star courses, custom accent colors, Watchlist, and 9 native sections — Course Page, Videos, Files, Assignments, Quizzes (read-only), Grades, Announcements, Forums, and Zoom Links.
- **Video Player (Media3 / ExoPlayer):** `0.5×–3.0×` speed, Audio Boost, PiP, swipe gestures, Hebrew/English WebVTT captions, dual-stream camera switching/overlay, and watch progress.
- **Offline Support:** Resumable MP4 lecture downloads (with subtitles), offline course files, 1-tap export to public `Movies/BetterBGU/` and `Downloads/BetterBGU/`, and a per-course Storage Manager.
- **Deadlines & Alerts:** Unified agenda with `.ics` calendar export, muting with Undo, and configurable WorkManager alerts for Announcements, Watched Forums, Grade Updates, and local deadline reminders (with Quiet Hours).
- **Privacy & Design:** Direct BGU Moodle requests only (no third-party backend), Android Keystore (`AES-256-GCM`) credential encryption, Hebrew/English Bidi text, AMOLED dark mode, and adaptive tablet layouts.

## Build & Install

Requires **JDK 17** and **Android SDK** (`compileSdk 36`, `minSdk 26`).

```bash
# macOS / Linux
./gradlew testDebugUnitTest assembleDebug
./gradlew assembleDebug -PversionCode=999 -PversionName=1.0.0-local
```

```powershell
# Windows PowerShell
.\gradlew.bat testDebugUnitTest assembleDebug
.\gradlew.bat assembleDebug "-PversionCode=999" "-PversionName=1.0.0-local"
```

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug builds (`com.betterbgu.app.debug`) automatically sign with the tracked [`app/debug.keystore`](./app/debug.keystore) so local and CI debug APKs share the same signature and install side-by-side with release builds (`com.betterbgu.app`).

## Docs

- [`docs/design.md`](./docs/design.md) — UI tokens, Bidi rules, and phone/tablet layouts
- [`docs/moodle-api-and-html.md`](./docs/moodle-api-and-html.md) — Verified BGU Moodle 4.5 endpoints and HTML fallbacks
- [`docs/planned-features.md`](./docs/planned-features.md) — Feature roadmap
- [`docs/issues.md`](./docs/issues.md) — Tracked issues and fixes
- [`AGENTS.md`](./AGENTS.md) — Agent & contributor guide
