# Better BGU (Android)

Native Android companion to the Better BGU Chrome extension — bringing fast course & lecture video browsing, a mobile-first Media3/ExoPlayer video player (gestures, PiP, `0.5×–3.0×` speed, Audio Boost, Hebrew WebVTT captions, and dual-stream camera switching/overlay), and resumable offline MP4 downloads to Ben-Gurion University (BGU) Moodle.

## Architecture & Implementation Plan

See [PLAN.md](./PLAN.md) for the complete specification, live-verified BGU Moodle protocol details, package layout, and test/build acceptance criteria.

## Local Build & Install

Requirements: **JDK 17** and **Android SDK** (`compileSdk 36`, `minSdk 26`).

```bash
# Run JVM unit tests (parsers, auth session manager, resumable downloader)
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Install onto a USB-connected Android phone
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
