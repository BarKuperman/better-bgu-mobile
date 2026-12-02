# Better BGU (Android) — Implementation Plan

> **Target App Name**: `Better BGU`
> **Application ID / Root Package**: `com.betterbgu.app`
> **Target Platform**: Native Android (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 36`)
> **Stack**: Kotlin, Jetpack Compose, Material 3, AndroidX Media3 (ExoPlayer + HLS + OkHttp DataSource), OkHttp, Jsoup, kotlinx.serialization, Room + KSP, WorkManager, Preferences DataStore, Coil 3

---

## 1. Goal & Scope

Build **Better BGU**, a fast, native Android app for Ben-Gurion University (BGU) Moodle (`https://moodle.bgu.ac.il/moodle/`).

- **v1 Focus**: Instant course & lecture video browsing, a mobile-first native video player (including dual-stream camera switching/overlay and WebVTT captions), and resumable offline MP4 downloads.
- **v2 Extensibility**: Keep course navigation and data boundaries modular (`CourseDetail` container) so adding full Moodle **Course Files / Sections / Assignments** in v2 plugs in cleanly as tabs without refactoring v1.

### Locked Design Decisions

| Area | Specification |
| :--- | :--- |
| **Navigation (v1)** | Bottom bar with **3 tabs**: `Courses` (with a top **Continue Watching** horizontal strip) → `Course Videos` (with an *"Open in Moodle"* browser/Custom Tab escape hatch) → `PlayerActivity`; `Downloads`; `Settings`. |
| **Authentication** | Native username/password login form only (**no SSO WebView in v1**). Credentials are encrypted on-device using **Android Keystore (`AES/GCM/NoPadding`, 256-bit)** for silent auto-relogin whenever `MoodleSession` expires. Zero cloud sync; `android:allowBackup="false"`. |
| **Video Player** | Media3/ExoPlayer with smooth Material 3 scrub bar, `0.5×–3.0×` speed (`0.25×` steps), fullscreen/rotation, **mobile gestures** (double-tap left/right ±10s, press-and-hold temporary `2.0×`, vertical swipe left/right for brightness & volume), **Picture-in-Picture (PiP)**, **local watch progress / auto-resume / watched tracking**, **Audio Boost** (`LoudnessEnhancer` 100%–300%), **WebVTT Subtitles (CC)**, and **Dual-Stream (`dual=1`)** 1-tap camera switch + draggable mini-overlay. *(Explicitly excluded in v1: background audio service, local timestamp bookmarks, auto-play next lecture.)* |
| **Offline Storage** | App-private external storage (`getExternalFilesDir(Environment.DIRECTORY_MOVIES)/BetterBGU/<courseId>/` with `.nomedia` so phone Gallery/Photos stays clean and uninstall auto-cleans) + **1-tap "Export MP4 to Downloads/Movies"** via `MediaStore`. |
| **Download Manager** | Background `WorkManager` foreground service with live Android progress notification, **HTTP `Range` pause/resume/cancel** (resumable `.part` files), **multi-select bulk download** on course video lists (including *"Select all unwatched"*), and **Wi-Fi-only toggle** with an explicit mobile-data override prompt (*"Download now anyway / Wait for Wi-Fi"*). |
| **Course & Video Browsing** | Default to **In Progress** courses with filter chips (`In Progress`, `Starred`, `All`) + local pinning (pinned courses float to top) + search. Room offline cache renders courses & lecture lists immediately on cold start (even offline) with pull-to-refresh. Inside each course: search + `Unwatched` / `Downloaded` / `Group` / `Lecturer` filters & Newest/Oldest sort. |
| **Language & Bidi** | **English UI (LTR)** with automatic per-string bidi (`TextDirection.Content`) so Hebrew course & lecture titles render cleanly without flipped punctuation. |
| **Visual Theme** | Adaptive Material 3 (`System` / `Light` / `Dark`) with Better BGU Indigo-Slate palette + optional **Pure Black AMOLED** dark mode toggle and **Dynamic Color (Material You)** toggle in Settings. |

---

## 2. Live-Verified BGU Moodle Protocol & DOM Reference

All endpoints and selectors below were live-verified against BGU Moodle 4.5 (`theme_bguacademi`) at `https://moodle.bgu.ac.il/moodle/`.

### 2.1 Authentication & Session Management
- **Login Page**: `GET https://moodle.bgu.ac.il/moodle/login/index.php`
  - Form: `form#login[method="post"]`
  - Hidden inputs: `input[name="logintoken"]`, `input#anchor[name="anchor"]`
  - Visible inputs: `input#username[name="username"]`, `input#password[name="password"]`
  - Submit: `POST https://moodle.bgu.ac.il/moodle/login/index.php` (form-urlencoded: `username`, `password`, `logintoken`, `anchor=""`) → sets `MoodleSession` cookie and redirects to `/moodle/my/`.
- **Session Expiry / Guest Mode Detection**:
  - Unauthenticated requests to `/moodle/my/` redirect to `/moodle/local/mydashboard/` in guest mode (contains login link `.logininfo a[href*="login/index.php"]` or `#usermenu a[href*="login/index.php"]` and no `a[href*="logout.php"]`), or redirect to `/moodle/login/index.php`.
  - Any authenticated call that detects guest mode or login redirect must trigger a **single-flight mutex-locked silent re-login** (`maxRetries = 1`) using stored encrypted credentials, refresh `sesskey`, and replay the request once.
- **CSRF `sesskey` Extraction**:
  - From `/moodle/my/` HTML inline script: `M.cfg = {...,"sesskey":"<10-char-alphanumeric>",...}`
  - Fallback selector: `a[href*="sesskey="]` (extract `sesskey` query param).

### 2.2 Enrolled Courses (JSON AJAX — Zero HTML Scraping)
- **Primary Endpoint (BGU Custom `block_mycourses` — includes teacher names)**:
  - `POST https://moodle.bgu.ac.il/moodle/lib/ajax/service.php?sesskey=<sesskey>&info=block_mycourses_get_enrolled_courses_by_timeline_classification`
  - Request JSON body:
    ```json
    [{
      "index": 0,
      "methodname": "block_mycourses_get_enrolled_courses_by_timeline_classification",
      "args": {
        "offset": 0,
        "limit": 0,
        "classification": "inprogress",
        "sort": "fullname",
        "customfieldname": "",
        "customfieldvalue": "category-0"
      }
    }]
    ```
  - Valid `classification` values: `"inprogress"`, `"favourites"`, `"all"`.
  - Response JSON:
    ```json
    [{
      "error": false,
      "data": {
        "courses": [{
          "id": 68800,
          "fullname": "Introduction to Data Communications S 1",
          "shortname": "...",
          "coursecategory": "...",
          "viewurl": "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
          "courseimage": "https://moodle.bgu.ac.il/moodle/theme/bguacademi/pix/noimg.jpg",
          "isfavourite": false,
          "startdate": 1730000000,
          "enddate": 0,
          "visible": true
        }],
        "nextoffset": 21,
        "coursesteachers": "[{\"courseid\":\"68800\",\"teachers\":{\"1\":{\"firstname\":\"...\",\"lastname\":\"...\",\"id\":\"...\",\"roleid\":\"3\"}}}]"
      }
    }]
    ```
    *(Note: `coursesteachers` is a JSON-encoded string inside `data` — parse defensively, as it may be absent or empty.)*
- **Fallback Endpoint (Standard Moodle Core)**:
  - `POST https://moodle.bgu.ac.il/moodle/lib/ajax/service.php?sesskey=<sesskey>&info=core_course_get_enrolled_courses_by_timeline_classification`
  - Request JSON body:
    ```json
    [{
      "index": 0,
      "methodname": "core_course_get_enrolled_courses_by_timeline_classification",
      "args": {
        "offset": 0,
        "limit": 0,
        "classification": "all",
        "sort": "fullname",
        "customfieldname": "",
        "customfieldvalue": ""
      }
    }]
    ```
- *(v2 note: `/moodle/login/token.php?service=moodle_mobile_app` returned `200 OK` JSON and is reachable if v2 later adopts Moodle Mobile REST endpoints.)*

### 2.3 Course Media / Lecture List (`videoslist.php`)
- **URL**: `GET https://moodle.bgu.ac.il/moodle/blocks/video/videoslist.php?courseid=<courseId>&page=<0..N>`
- **Pagination**:
  - Server-side paginated at **10 rows per page**, **0-indexed** `page` parameter (`?courseid=68800&page=0`, `page=1`, `page=2`, ...).
  - Pagination links live in `nav.pagination a[href*="page="]` (and `.paging a[href*="page="]`).
  - **Crawler behavior**: Fetch `page=0`, parse max page index from `nav.pagination` links, then fetch pages `1..maxPage` concurrently (bounded concurrency = 3), deduplicating by lecture `id` while preserving order.
- **Table Structure (`table.generaltable tbody tr`)**:
  - `td.cell.c0`: Link `a[href*="viewvideo.php"]` (query params: `id`, `courseid`, `type=2`, and optional **`dual=1`**) + thumbnail `img[src*="local/video_directory/thumb.php?id=<vid>"]` (redirects `302` to CloudFront PNG; requires `MoodleSession` cookie, so Coil MUST share the app's `OkHttpClient`).
    - Note: Dual-stream rows contain `&dual=1` in the `viewvideo.php` link (and may show two thumbnails separated by `/local/video_directory/pix/icondual.png`).
  - `td.cell.c1`: Lecture title (plain text — link is in `c0`).
  - `td.cell.c2`: Group name.
  - `td.cell.c3`: Duration (`H:MM:SS` or `MM:SS`).
  - `td.cell.c4`: Owner / lecturer name.
  - `td.cell.c5`: Created date (`DD-MM-YYYY HH:MM:SS`).
- **Default server sort**: Newest first (`timecreated` descending).

### 2.4 Lecture Playback Page (`viewvideo.php` & `mod/videostream/view.php`)
- **URL**: `GET https://moodle.bgu.ac.il/moodle/blocks/video/viewvideo.php?id=<vid>&courseid=<cid>&type=2[&dual=1]`
- **Title & Course Name**:
  - Title: `#region-main div[role="main"] > h3` (fallback `#region-main h3`).
  - Course name: `nav[aria-label="Breadcrumb"] a[href*="course/view.php"]`.
- **Single-Stream Player**:
  - Container: `#my-player` (`<video>` element with `poster="https://moodle.bgu.ac.il/moodle/local/video_directory/thumb.php?id=<vid>"`).
  - Source: `<source src="https://dn70lgttucvdk.cloudfront.net/<2-hex>/<40-hex>.mp4" type="video/mp4">` (direct progressive MP4 on CloudFront, supports `206 Partial Content` Range requests, no signed query params required).
  - Fallback: Also check for HLS `.m3u8` (`type="application/x-mpegURL"`) or regex CloudFront `.mp4` URL inside inline `<script>` tags; attach `media3-exoplayer-hls` so HLS lectures play seamlessly too.
- **Dual-Stream Player (`dual=1`)**:
  - Renders two players inside `.dual-resize-container`:
    - Primary (with audio): `#player-base` (or first `<video>` / `<source>`)
    - Secondary (muted): `#player-dual` (or second `<video>` / `<source>`)
  - Extract both `primaryUrl` (from `#player-base`) and `dualUrl` (from `#player-dual`), both direct CloudFront `.mp4` URLs.
- **WebVTT Subtitles (`subs.php`)**:
  - Raw HTML inside `<video>` includes `<track>` tags:
    ```html
    <track
      label="Hebrew"
      kind="subtitles"
      srclang="he"
      src="https://moodle.bgu.ac.il/moodle/local/video_directory/subs.php?video_id=461348&amp;language=he"
      default />
    ```
  - **Crucial**: `subs.php` is hosted on **`moodle.bgu.ac.il`** (NOT CloudFront) and returns `200 OK`, `Content-Type: text/vtt;charset=UTF-8`, standard `WEBVTT` cues — **requires `MoodleSession` cookie**!
  - Because Media3 ExoPlayer uses `OkHttpDataSource.Factory(sharedOkHttpClient)`, authenticated `subs.php` tracks load seamlessly when streaming, and `LectureDownloadWorker` downloads available `.vtt` tracks as local sidecar files alongside offline `.mp4` files.

---

## 3. Architecture & Package Layout

Use clean MVVM + Repository + manual DI (`AppContainer`) so builds stay fast and every non-UI component is trivially unit-testable.

```text
app/src/main/java/com/betterbgu/app/
├── BetterBguApplication.kt          # Initializes AppContainer, Coil ImageLoader (shared OkHttp), NotificationChannel
├── MainActivity.kt                  # Single-activity Compose host (Auth gate -> Bottom Nav Shell)
├── di/
│   └── AppContainer.kt              # Singleton wiring for OkHttp, Keystore, Room, Repositories, DownloadCoordinator
├── core/
│   ├── security/
│   │   └── CredentialStore.kt       # Android Keystore AES-256-GCM + DataStore encrypted credential persistence
│   ├── settings/
│   │   └── SettingsRepository.kt    # ThemeMode, AMOLED, DynamicColor, defaultSpeed, wifiOnly, captionsDefault
│   ├── network/
│   │   ├── MoodleCookieJar.kt       # Persistent CookieJar for moodle.bgu.ac.il session cookies
│   │   ├── MoodleHttpClient.kt      # Shared OkHttpClient (cookies, timeouts, User-Agent, redirects)
│   │   ├── MoodleAuthManager.kt     # login(), logout(), ensureSession(), mutex-locked silent re-login (max 1 retry)
│   │   ├── MoodleParsers.kt         # Pure Kotlin Jsoup + kotlinx.serialization parsers (zero Android imports)
│   │   └── MoodleApiClient.kt       # High-level fetchCourses(), fetchAllCourseVideos(), resolveVideoSources()
│   ├── database/
│   │   ├── AppDatabase.kt           # Room database v1
│   │   ├── Entities.kt              # CourseEntity, LectureEntity, WatchProgressEntity, DownloadEntity
│   │   └── Daos.kt                  # Reactive Flow DAOs + upsert/query helpers
│   ├── repository/
│   │   └── MoodleRepository.kt      # Offline-first orchestration between Room & MoodleApiClient
│   └── download/
│       ├── DownloadPaths.kt         # App-private Movies/BetterBGU/<courseId>/ + .nomedia management
│       ├── ResumableDownloader.kt   # Pure HTTP Range (.part -> atomic rename) engine (testable with MockWebServer)
│       ├── LectureDownloadWorker.kt # WorkManager ForegroundService worker with progress notification + VTT sidecar
│       ├── DownloadCoordinator.kt   # Enqueue single/bulk, Pause/Resume/Cancel/Retry, Wi-Fi check + override
│       └── MediaStoreExporter.kt    # 1-tap export to public Movies/BetterBGU/<SafeCourseName>/ via MediaStore
├── ui/
│   ├── theme/
│   │   ├── Color.kt                 # Better BGU Indigo-Slate light/dark + Pure Black AMOLED palette
│   │   ├── Theme.kt                 # Adaptive Material 3 + Dynamic Color (API 31+) + AMOLED override
│   │   └── BidiText.kt              # TextDirection.Content helper for mixed English UI + Hebrew titles
│   └── navigation/
│       └── AppNavHost.kt            # Auth -> MainTabs (Courses, Downloads, Settings) + CourseDetail route (v2-ready)
└── feature/
    ├── auth/
    │   ├── LoginScreen.kt           # Branded login screen (username/password, local-encryption note, clear errors)
    │   └── LoginViewModel.kt
    ├── courses/
    │   ├── CoursesScreen.kt         # Continue Watching horizontal strip + In Progress/Starred/All chips + Pin + Search
    │   └── CoursesViewModel.kt
    ├── videos/
    │   ├── CourseVideosScreen.kt    # v2-ready CourseDetail container: Videos list, search/filters, multi-select bulk DL, "Open in Moodle"
    │   ├── StreamPickerSheet.kt     # Bottom sheet for dual=1 download choice (Main / Secondary / Both) & Wi-Fi override prompt
    │   └── CourseVideosViewModel.kt
    ├── player/
    │   ├── PlayerActivity.kt        # Dedicated PiP-enabled fullscreen player Activity (no background audio service)
    │   ├── PlayerViewModel.kt       # Source resolution (offline-first), watch-progress save/resume, watched threshold
    │   ├── DualStreamController.kt  # Manages primary + lazy muted secondary ExoPlayer with ±150ms drift sync
    │   ├── PlayerGestures.kt        # Double-tap ±10s ripple, press-and-hold 2.0x pill, left brightness / right volume swipes
    │   ├── PlayerControlsOverlay.kt # Scrub bar, 0.5x-3.0x speed, Audio Boost (LoudnessEnhancer), CC picker, PiP, Dual switch/overlay
    │   └── DraggableDualOverlay.kt  # Draggable corner mini-window for #player-dual (tap to swap, drag to snap corners)
    ├── downloads/
    │   ├── DownloadsScreen.kt       # Active Queue (Pause/Resume/Cancel/Retry) + Offline Library grouped by course (Play/Export/Delete)
    │   └── DownloadsViewModel.kt
    └── settings/
        ├── SettingsScreen.kt        # Theme/AMOLED/Dynamic Color, Default Speed, Captions, Wi-Fi Only, Account/Sign Out
        └── SettingsViewModel.kt
```

---

## 4. Detailed Feature Specifications

### 4.1 Watch Progress & Continue Watching
- Save `positionMs` and `durationMs` to `WatchProgressEntity` every 5 seconds while playing and on pause/stop.
- Auto-mark `isWatched = true` once `positionMs >= durationMs * 0.90` OR `(durationMs - positionMs) <= 5 * 60_000L` (when `durationMs > 10 * 60_000L`).
- Manual toggle (`Mark watched` / `Mark unwatched`) available on every lecture card.
- **Continue Watching** strip on `CoursesScreen`: shows up to 8 most recently updated lectures where `positionMs > 15_000L` and `!isWatched`, with thumbnail, progress bar, course badge, and 1-tap launch into `PlayerActivity`.
- On opening a partially watched lecture, auto-seek to saved `positionMs` and show a transient `"Resumed from MM:SS · Restart"` action snackbar.

### 4.2 Dual-Stream (`dual=1`) Player Behavior
- When a lecture has both `primaryUrl` and `dualUrl`:
  - Primary `ExoPlayer` (`#player-base`) owns audio, playback clock, speed, and watch progress.
  - Secondary `ExoPlayer` (`#player-dual`) is instantiated lazily (only when user switches to secondary or enables the mini-overlay) with `volume = 0f`.
  - Switching streams swaps which `PlayerView` fills the screen while **keeping `#player-base` audio continuous**.
  - Enabling **Mini-Overlay** shows `#player-dual` in a sleek rounded 16:9 corner box (~32% width) that drags smoothly and snaps to the nearest screen corner, with a 1-tap swap button and close button.
  - Drift correction runs every 1s (and on seek/play/pause/speed change) to keep secondary within ±150ms of primary.
  - When offline, each stream checks its own `DownloadEntity` (`<lectureId>:primary` / `<lectureId>:dual`) and prefers the local `.mp4` if downloaded.

### 4.3 Mobile Gestures & Audio Boost
- **Double-tap left/right third**: Seek `-10s` / `+10s` with animated translucent ripple & cumulative delta (`-20s`, `+30s`).
- **Press-and-hold**: Temporarily sets playback speed to `2.0×` (or `max(currentSpeed, 2.0f)` if already >2×) with a top pill indicator `"2.0× >>"`; restores previous speed on pointer up/cancel.
- **Vertical drag on left half**: Adjusts `window.attributes.screenBrightness` smoothly (`0.01f..1.0f`) with vertical HUD bar.
- **Vertical drag on right half**: Adjusts `AudioManager.STREAM_MUSIC` volume smoothly with vertical HUD bar.
- **Audio Boost (`100%`–`300%`)**: Uses `android.media.audiofx.LoudnessEnhancer(exoPlayer.audioSessionId)`, mapping `100%` → `enabled = false` (`0 mB`) and `101%–300%` → `targetGainmB` up to `1500 mB` (cleanly guarded in `try/catch` and released in `onDestroy`).

### 4.4 Picture-in-Picture (PiP)
- `PlayerActivity` declares `android:supportsPictureInPicture="true"` and handles `onPictureInPictureModeChanged` (hiding controls & dual mini-overlay while in PiP).
- Uses `PictureInPictureParams.Builder`:
  - `setAspectRatio(Rational(16, 9))` (or actual video aspect ratio clamped to Android's `[0.418, 2.39]` bounds).
  - `setAutoEnterEnabled(true)` on API 31+ when playing (and `onUserLeaveHint()` fallback on API 26–30).
  - Includes `RemoteAction` buttons for `-10s`, `Play/Pause`, and `+10s` handled via a local `BroadcastReceiver`.

### 4.5 Downloads & Export
- `LectureDownloadWorker` streams via `ResumableDownloader` into `<appPrivateMovies>/BetterBGU/<courseId>/<lectureId>_<role>.mp4.part`.
- Supports HTTP `Range: bytes=<existingLength>-` (`206 Partial Content` appends; `200 OK` resets `.part` and streams from 0).
- On completion, atomically renames `.part` → `.mp4`, also downloads any available `.vtt` subtitle tracks (`<lectureId>_<lang>.vtt` using the authenticated `OkHttpClient`), and updates Room `DownloadEntity.status = COMPLETED`.
- **Wi-Fi Only**: When enabled in Settings and device is on a metered/cellular network, UI prompts *"You're on mobile data"* with **Download anyway** (enqueues with `allowMetered = true`) or **Wait for Wi-Fi** (enqueues with `NetworkType.UNMETERED`).
- **Export MP4**: Copies the completed `.mp4` into public `Movies/BetterBGU/<SanitizedCourseName>/<SanitizedTitle>.mp4` via `MediaStore.Video.Media` (API 29+) with a toast/snackbar confirmation.

---

## 5. Build Environment & Remote Agent Notes

- **OS-Neutral Gradle Setup**:
  - Do **NOT** commit `local.properties` or hardcode any Windows paths (`org.gradle.java.home`, `sdk.dir`) into tracked files.
  - Include a working Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`) targeting Gradle `8.11.1+` and AGP `8.9.x` / Kotlin `2.1.x`.
- **Cloud / Linux VM Setup (for Remote Agents)**:
  - Check `java -version` (use **JDK 17** or **JDK 21**) and `$ANDROID_HOME` / `$ANDROID_SDK_ROOT`.
  - If Android SDK is not preinstalled in the Linux VM, install Android `cmdline-tools` locally in `$HOME/android-sdk`, accept licenses (`yes | sdkmanager --licenses`), and install `"platforms;android-36"` `"build-tools;36.0.0"` `"platform-tools"`.
  - Write `sdk.dir=...` to untracked `local.properties` (gitignored) before running Gradle.

---

## 6. Verification & Acceptance Criteria

Before marking the build complete, all of the following MUST pass cleanly:

1. **JVM Unit Tests (`./gradlew testDebugUnitTest`)**:
   - `MoodleParsersTest`:
     - `login/index.php` `logintoken` parsing & `/local/mydashboard/` guest-mode detection.
     - `M.cfg.sesskey` extraction and `logout.php?sesskey=` fallback.
     - `block_mycourses_get_enrolled_courses_by_timeline_classification` JSON (with `coursesteachers` JSON string) and `core_course_...` fallback JSON.
     - `videoslist.php` table rows (`c0–c5`), multi-page `nav.pagination` (`page=0..2`), and `dual=1` flag detection.
     - `viewvideo.php` single-stream CloudFront MP4 + `subs.php` WebVTT `<track>` extraction, HLS `.m3u8` detection, and dual-stream `#player-base` + `#player-dual` extraction.
   - `MoodleAuthManagerTest` (with OkHttp `MockWebServer`):
     - Full login flow (`GET login/index.php` → `POST` with `logintoken` → `MoodleSession` cookie → `/moodle/my/` `sesskey`).
     - Single-flight silent auto-relogin when a request hits guest redirect, plus retry cap on invalid credentials.
   - `ResumableDownloaderTest` (with OkHttp `MockWebServer`):
     - Initial download, partial `.part` resume via `Range: bytes=...` (`206 Partial Content`), fallback when server responds `200 OK`, cancellation cleanup, and atomic rename to `.mp4`.
   - `FilenameSanitizerTest`:
     - Preserves Hebrew + English titles cleanly while stripping illegal Android/FAT/Windows filename characters.

2. **Debug APK Build (`./gradlew assembleDebug`)**:
   - Compiles cleanly with zero Kotlin, KSP, Room, Compose, or Lint-fatal errors and outputs `app/build/outputs/apk/debug/app-debug.apk`.

3. **Manual On-Device Smoke Test (performed locally by user after pulling branch)**:
   - Install APK via `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
   - Login → courses list (`In Progress` / `Starred` / `All`) + Hebrew/English bidi rendering + instant offline cache reload.
   - Multi-page course videos list (e.g. course `68800`) → thumbnails, filters, multi-select bulk download.
   - Single-stream captioned lecture → gestures, `0.5×–3.0×` speed, Audio Boost, Hebrew WebVTT captions, PiP, auto-resume.
   - Dual-stream (`dual=1`) lecture → 1-tap camera switch (keeping main audio) + draggable mini-overlay sync.
   - Background download notification, Pause/Resume, Wi-Fi-only prompt, airplane-mode offline playback, and Export MP4 to `Movies/BetterBGU/`.
