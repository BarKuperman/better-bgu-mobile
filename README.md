<div align="center">
  <img src="docs/assets/app-logo.svg" width="112" height="112" alt="Better BGU logo" />

  <h1>Better BGU</h1>

  <p>
    An unofficial native Android client for <strong>Ben-Gurion University (BGU) Moodle, Gezer &amp; BGU4U</strong>,<br />
    built with Jetpack Compose and Material 3 with full support for phones and tablets.
  </p>

  <p>
    <sub><em>Not affiliated with, endorsed by, or connected to Ben-Gurion University of the Negev (BGU).</em></sub>
  </p>

  <p>
    <a href="https://github.com/BarKuperman/better-bgu-mobile/releases/latest">
      <img src="https://img.shields.io/github/v/release/BarKuperman/better-bgu-mobile?style=for-the-badge&logo=github&color=F6921E&label=Version" alt="Latest Version" />
    </a>
    <a href="./LICENSE">
      <img src="https://img.shields.io/github/license/BarKuperman/better-bgu-mobile?style=for-the-badge&color=0D9488&label=License" alt="GPL-3.0 License" />
    </a>
  </p>
</div>

---

## Download

Grab the latest APK from [GitHub Releases](https://github.com/BarKuperman/better-bgu-mobile/releases/latest) (requires Android 8.0+).

In release builds, open **Settings → Storage & Diagnostics → App updates** to check for stable updates or enable optional checks when you open the app. You can review release notes before downloading. Android asks you to confirm installation.

## Features

- **Courses:** Course pages, files, assignments, read-only quizzes, unified grades & exams (linked with Gezer/MyBGU exam schedules, rooms, scans, and distributions), syllabus, announcements, forums, and Zoom links.
- **Lecture Recordings:** Stream and download recorded lectures with `0.5x-3x` playback speed, captions, searchable transcripts, audio boost, picture-in-picture, dual-stream viewing, and watch progress.
- **Offline Downloads:** Save lecture recordings and course files for offline study, export to device folders, and manage storage per course.
- **Calendar & Notifications:** Unified Calendar tab combining deadlines and exams, `.ics` calendar export, and background alerts for announcements, watched forums, grades, and due dates.
- **BGU Gezer (Exams):** Upcoming exam dates with calendar export, semester exam grades (with BGU4U fallback when Gezer has no grade yet), grade distribution access, and scanned exam notebook PDFs.
- **BGU4U (Grades & Distributions):** Official grades, GPA, credits, transcript PDFs, grade distribution charts with multi-year comparison, and historical course distribution search (Beer-Sheva & Eilat).
- **What-If Grade Calculator:** Simulate GPA changes by overriding existing grades, adding courses from the BGU catalog or manually, and breaking down course grades by weighted percentage components.
- **Design:** Material 3 theming with AMOLED dark mode and full tablet support.

## Privacy & Verification

- **No backend, analytics, or tracking:** Better BGU has **no external backend**, no analytics, and no tracking. Your credentials, session cookies, and academic data are sent **only** directly to official BGU servers (`moodle.bgu.ac.il`, `gezer1.bgu.ac.il`, `bgu4u22.bgu.ac.il`, `reports4u22.bgu.ac.il`). Unauthenticated, cookie-free requests to GitHub are used only for optional app update checks and periodic course-catalog refreshes.
- **On-device encryption:** Credentials and session cookies are stored locally using Android Keystore (`AES-256-GCM`). Anyone can audit the auth and storage code directly in [`CredentialStore.kt`](./app/src/main/java/com/betterbgu/app/core/security/CredentialStore.kt), [`MoodleAuthManager.kt`](./app/src/main/java/com/betterbgu/app/core/network/MoodleAuthManager.kt), [`GezerClient.kt`](./app/src/main/java/com/betterbgu/app/core/network/gezer/GezerClient.kt), and [`Bgu4uClient.kt`](./app/src/main/java/com/betterbgu/app/core/network/bgu4u/Bgu4uClient.kt).
- **Public CI builds & verification:** Release APKs are built publicly via [GitHub Actions](./.github/workflows/android-release.yml) with `.sha256` checksums and [GitHub Build Provenance Attestations](https://github.com/BarKuperman/better-bgu-mobile/attestations). You can verify a downloaded APK with:
  ```bash
  gh attestation verify better-bgu-<version>.apk --repo BarKuperman/better-bgu-mobile
  ```

## Development

Requires **JDK 17** and the Android SDK (`minSdk 26`, `compileSdk 36`).

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For architecture, UI conventions, and BGU Moodle, Gezer, and BGU4U protocol details, see [`docs/`](./docs) and [`AGENTS.md`](./AGENTS.md).

## Disclaimer

Better BGU is an independent, student-built open-source project and is **not affiliated with, endorsed by, or officially connected to Ben-Gurion University of the Negev (BGU)** in any way. All BGU names, portals, and services belong to Ben-Gurion University of the Negev.

## License

Copyright (C) 2026 Bar Kuperman.

This project is licensed under the **GNU General Public License v3.0**. See [`LICENSE`](./LICENSE) for details.
