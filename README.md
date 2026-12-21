# Better BGU

A native Android client for **Ben-Gurion University (BGU) Moodle & Gezer**, built with Jetpack Compose and Material 3 with full support for phones and tablets.

## Download

Grab the latest APK from [GitHub Releases](https://github.com/BarKuperman/better-bgu-mobile/releases/latest) (requires Android 8.0+).

## Features

- **Courses:** Course pages, files, assignments, read-only quizzes, grades, announcements, forums, and Zoom links.
- **Lecture Recordings:** Stream and download recorded lectures with `0.5x-3x` playback speed, captions, audio boost, picture-in-picture, dual-stream viewing, and watch progress.
- **Offline Downloads:** Save lecture recordings and course files for offline study, export to device folders, and manage storage per course.
- **Deadlines & Notifications:** Unified deadline agenda with `.ics` calendar export and background alerts for announcements, watched forums, grades, and due dates.
- **BGU Gezer:** Upcoming exam dates with calendar export, semester exam grades, and scanned exam notebook PDFs.
- **Privacy & Design:** Uses **no external servers**. The app communicates directly with BGU servers only and never collects or sends your data anywhere else. Includes on-device encrypted credentials, AMOLED dark mode, and full tablet support.

## Development

Requires **JDK 17** and the Android SDK (`minSdk 26`, `compileSdk 36`).

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For architecture, UI conventions, and BGU Moodle/Gezer protocol details, see [`docs/`](./docs) and [`AGENTS.md`](./AGENTS.md).

## License

Copyright (C) 2026 Bar Kuperman.

This project is licensed under the **GNU General Public License v3.0**. See [`LICENSE`](./LICENSE) for details.
