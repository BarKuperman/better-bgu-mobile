# AGENTS.md — Better BGU Mobile

Guidance for AI coding agents working on **Better BGU Mobile** (`com.betterbgu.app`), a native Android Jetpack Compose client for Ben-Gurion University (BGU) Moodle 4.5.

---

## 1. Tech Stack & Environment

- **Language & Toolchain:** Kotlin `2.1.10`, AGP `8.9.1`, KSP `2.1.10-1.0.31`, **JDK 17**
- **Android SDK:** `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26`
- **UI:** Jetpack Compose (BOM `2025.02.00`), Material 3 + `material3-window-size-class`, Navigation Compose `2.8.8`, Coil 3 (`coil-compose`, `coil-network-okhttp`)
- **Data & Background:** Room `2.7.0` (**schema version 16**, exported to `app/schemas/`), DataStore Preferences, WorkManager `2.10.0`
- **Networking & Parsing:** OkHttp `4.12.0`, Kotlinx Serialization JSON `1.8.0`, Jsoup `1.18.3`, `pdfbox-android` `2.0.27.0` (BGU4U transcript & distribution PDF extraction)
- **Media:** AndroidX Media3 / ExoPlayer `1.5.1` (MP4/HLS, dual-stream sync, PiP, WebVTT Hebrew captions)
- **DI:** Manual lazy singleton graph in [`AppContainer.kt`](app/src/main/java/com/betterbgu/app/di/AppContainer.kt) (no Hilt/Koin)

---

## 2. Build, Test & Release Commands

Always run the full unit + emulator-free E2E test suite and debug build before committing or pushing:

```bash
./gradlew testDebugUnitTest assembleDebug --console=plain
```

- **Running only E2E tests while iterating:**
  ```bash
  ./gradlew testDebugUnitTest --tests "com.betterbgu.app.e2e.*" --console=plain
  ```

- **Zero-warning policy:** Kotlin compilation (`compileDebugKotlin`, `compileDebugUnitTestKotlin`) must complete with **0 compiler warnings** (use `Icons.AutoMirrored.*` instead of deprecated `Icons.Outlined.*` directional icons).
- **Release builds:** Local `assembleRelease` runs R8 minification (`isMinifyEnabled = true`, `isShrinkResources = true`) and can be slow on constrained VMs. Prefer triggering the GitHub Actions workflow in [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml):
  ```bash
  # Debug pre-release APK
  gh workflow run android-release.yml -f tag=v1.0.0-beta.XX -f build_type=debug -f prerelease=true

  # Signed Release APK (uses repo RELEASE_* secrets)
  gh workflow run android-release.yml -f tag=v1.0.0-beta.XX -f build_type=release -f prerelease=true
  ```
- When editing GitHub Release notes from bash, always use a **single-quoted heredoc** (`gh release edit <tag> --notes-file - <<'EOF'`) to prevent accidental shell expansion of backticks or `$`.

---

## 3. Repository & Architecture Map

Read these reference docs before making non-trivial UI or Moodle protocol changes:
- [`docs/design.md`](docs/design.md) — Material 3 tokens, Bidi rules, adaptive phone/tablet `WindowSizeClass` matrix, motion specs.
- [`docs/moodle-api-and-html.md`](docs/moodle-api-and-html.md) — Verified Moodle 4.5 (`MOODLE_405_STABLE`) Mobile REST schemas, Boost HTML fallbacks, and BGU-custom endpoints.
- [`docs/gezer-api-and-html.md`](docs/gezer-api-and-html.md) — Verified BGU Gezer/Meser exam schedule, grades, `windows-1255` encoding, and 2-step PDF scan protocol.
- [`docs/bgu4u-api-and-html.md`](docs/bgu4u-api-and-html.md) — Verified BGU4U Oracle APEX 20.2 portal, `HARICA TLS RSA Root CA 2021`, Page `22`/`35` exam distributions, and `reports4u22.bgu.ac.il` `SCRR016w`/`SCRRE31W`/`SCRR031W` PDFBox schemas.
- [`docs/mobitti-api.md`](docs/mobitti-api.md) — Verified MyBGU / Mobitti (`www.mobitti.com`) `RashimAppSrv` XML auth, `MobittiController` exam hours/rooms (`getExamsList`), private student inbox (`getClientMessages`, `onlyInFeed=false`), and security/reconciliation rules.

### Key Source Packages (`app/src/main/java/com/betterbgu/app/`)
- `di/AppContainer.kt` — App-wide dependency wiring (OkHttp, Coil `imageCallFactory` / `imageHttpClient` / cookie-less `externalImageHttpClient`, Room DB, repositories, schedulers, managers).
- `core/database/` — `Entities.kt`, `Daos.kt`, `AppDatabase.kt` (Room v16, migrations `MIGRATION_1_2` .. `MIGRATION_15_16`).
- `core/network/` — Dual-track Moodle client, isolated Gezer client & isolated BGU4U client:
  - `MoodleMobileClient.kt`: Mobile REST (`wstoken` via `/login/token.php` & `/webservice/rest/server.php`), global pacing, Akamai WAF circuit breaker, strict same-origin `/pluginfile.php/` token auth.
  - `MoodleAuthManager.kt` & `MoodleCookieJar.kt`: Web session (`MoodleSession` + in-memory CSRF `sesskey`) with Android Keystore AES-256-GCM encrypted cookie persistence (`EncryptedCookiePersistence`).
  - `MoodleHttpClient.kt`: OkHttp factory (`followSslRedirects(false)`) and `ScopedImageCallFactory` isolating external Coil image loads from `MoodleCookieJar`.
  - `MoodleApiClient.kt`: Orchestrates REST primary + Boost HTML fallback and logs REST failures to `ApiErrorLogDao`.
  - `gezer/GezerClient.kt`: Isolated `windows-1255` client (`PHPSESSID`, `followSslRedirects(false)`, same-origin form-action validation).
  - `bgu4u/`: Isolated Oracle APEX 20.2 + Oracle Reports client (`Bgu4uClient.kt`, `Bgu4uParsers.kt`, `Bgu4uPdfParsers.kt`, `PdfTextExtractor.kt`), scoped `res/raw/harica_tls_rsa_root_2021.pem` trust anchor, strictly read-only.
  - `mobitti/`: Isolated MyBGU / Mobitti client (`MobittiClient.kt`, `MobittiParsers.kt`), XML-escaped `RashimAppSrv` auth with `ret_code=13` lockout pause guard, `CookieJar.NO_COOKIES`, strictly read-only (`getExamsList` & `getClientMessages` with `onlyInFeed=false`).
  - Pure JVM parsers & validators: `MoodleParsers.kt`, `MoodleAnnouncementParsers.kt`, `MoodleCourseFilesParsers.kt`, `MoodleCoursePageParsers.kt`, `MoodleAssignmentsGradesParsers.kt`, `MoodleQuizParsers.kt`, `MoodleZoomParsers.kt`, `MoodleSyllabusParsers.kt`, `DeadlineResponse.kt`, `LogRedactor.kt`.
- `core/repository/` — `MoodleRepository.kt` (single source of truth backed by Room `Flow`s + in-memory course snapshot cache) + pure JVM `*Rules.kt` helpers.
- `core/bgu4u/`, `core/mobitti/`, `core/download/`, `core/files/`, `core/exams/`, `core/storage/`, `core/calendar/`, `core/notifications/`, `core/security/`, `core/settings/` — BGU4U repository/rules/PDF & PNG distribution share (`Bgu4uRepository`, `Bgu4uRules`, `Bgu4uPdfManager`, `Bgu4uDistributionShareRenderer`), What-If grade calculator (`WhatIfCalculatorRules`, `WhatIfRepository`), strictly campus-isolated Historical Course Catalog (`BguCourseCatalog`, `BguCourseCatalogRepository`, credential-free CDN `BguCourseCatalogRemoteClient`, bundled `assets/bgu_catalog_bs.json.gz` & `bgu_catalog_eilat.json.gz` + `tools/update_bgu_catalog.py`), Mobitti repository (`MobittiRepository`) & exam reconciliation (`MobittiExamMatchRules`), course-to-exam matching (`CourseExamMatchRules`) & shared single-flight exam staleness coordinator (`ExamSyncCoordinator`), resumable video downloads, offline course files, Gezer scanned exam PDFs, storage cleanup (`filesDir/thumbnail_cache`), RFC 5545 `.ics` export (including timed Mobitti exam events with room `LOCATION`), WorkManager sync/reminders, Android Keystore AES-256-GCM credentials & cookie crypto (`CredentialStore`, `AndroidKeystoreCrypto`), external URI scheme allowlist (`ExternalUrlPolicy` / `ExternalLinkOpener`), DataStore settings (`AppAccentColor` defaulting to BGU Orange).
- `core/update/` — `AppUpdateManager` coordinates foreground checks, downloads and retries. `GitHubReleaseClient` fetches releases and assets, `AppUpdateRules` evaluates versions, `ApkInstaller` verifies and opens APKs, and `ReleaseNotes` parses basic Markdown.
- `feature/updates/UpdateUi.kt` — The Courses consent prompt and update card, Storage & Diagnostics controls, and release details sheet share one manager from `AppContainer`.
- `feature/` — Self-contained Compose screens & ViewModels (`auth`, `courses`, `coursehub` incl. `CourseDetailsScreen`, `coursepage`, `videos`, `files`, `assignments`, `quizzes`, `grades`, `announcements`, `forums`, `zoom`, `syllabus`, `exams`, `bgu4u`, `more`, `overview`, `saved`, `watchlist`, `downloads`, `player`, `settings`).
- `ui/navigation/AppNavHost.kt` — Single `NavHost` (root shell: Courses, Calendar, Saved, More + dedicated routes for Exams, Grades, Historical Distributions, What-If Calculator, and Settings), routes, deep links (`DeepLinkRequest`), and embedded 2-pane detail wrappers.
- `ui/theme/` — `Theme.kt`, `Color.kt`, `CourseAccentColors.kt`, `CourseIcons.kt`, `GezerIcons.kt`, `StudyComponents.kt`, `BidiText.kt`, `AdaptiveLayout.kt`, `AdaptiveTwoPane.kt`, `AppMotion.kt`, `AppRefreshBox.kt`, `AppSnackbarHost.kt`, `TimeFormatting.kt`.

---

## 4. Mandatory Engineering Invariants

### Database & Migrations (Room)
- **Never** enable `fallbackToDestructiveMigration()`. Users have offline downloads, watch progress, watchlists, accent colors, and muted items in `better_bgu.db`.
- Every schema change must:
  1. Increment `@Database(version = N)` in `AppDatabase.kt`.
  2. Add an explicit `MIGRATION_(N-1)_N` and register it in `AppDatabase.build(...)`.
  3. Commit the KSP-generated `app/schemas/com.betterbgu.app.core.database.AppDatabase/N.json`.
  4. Verify `MIGRATION_(N-1)_N` SQL matches `N.json` **column-for-column, type-for-type, nullability, and index names**.
  5. Clear any new table in `MoodleRepository.clearAllUserData()`.

### Security & Privacy
- **Strict Moodle origin & token scoping:** Never append `wstoken` or run Moodle session recovery on URLs that fail `MoodleMobileClient.isSameMoodleOrigin(...)` (exact scheme, host, port, no userinfo) or lack `/pluginfile.php`/`/webservice/pluginfile.php` in the URL path.
- **Encrypted secrets & session cookies at rest:** Keep BGU password, `wstoken`, Gezer ID (`CredentialStore`), and persisted Moodle/Gezer cookies (`EncryptedCookiePersistence` + `AndroidKeystoreCrypto`) encrypted with Android Keystore AES-256-GCM; keep `sesskey` in memory only. Never fall back to plaintext cookie writes.
- **TLS, redirects & cookie isolation:** Keep `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`), `android:usesCleartextTraffic="false"`, `followSslRedirects(false)`, and `ScopedImageCallFactory` (routing external Coil images through `CookieJar.NO_COOKIES`). Keep `allowBackup="false"` and `data_extraction_rules.xml` excluding all domains.
- **External link URI allowlist:** Route all external `CustomTabsIntent` / `Intent.ACTION_VIEW` URL launches through `ExternalLinkOpener` / `ExternalUrlPolicy` (`https`/`http`, safe `mailto`/`tel` without USSD `*`/`#`, and `zoommtg`/`zoomus` for Zoom).
- **Zero Logcat leaks & sanitized diagnostics:** Do not add `android.util.Log` calls in production code; sanitize all diagnostic logs and clipboard exports through `LogRedactor` (covering tokens, passwords, suffixed `MoodleSession*`/`MOODLEID1_*` cookies, auth headers, and student PII) and mark copied diagnostic clips `ClipDescription.EXTRA_IS_SENSITIVE = true`.

### In-app updates
- **Release compatibility.** Keep the updater disabled in debug builds. Offer only newer stable GitHub releases with matching `better-bgu-<tag>.apk` and `better-bgu-<tag>.apk.sha256` assets. Compare version components numerically. Same-day releases may share a version code, but never accept a lower code.
- **Consent and timing.** Ask once on Courses after startup prompts and deep links. Automatic checks require opt-in and run on foreground entry at most once per 24 hours. Keep manual checks available regardless of opt-in. Dismiss the card per version. Never schedule background checks.
- **Isolation and verification.** Keep GitHub traffic separate from Moodle and Gezer credentials and cookies. Before every installation attempt, verify SHA-256, package name, signing identity, release version and version code. Discard invalid APKs. Request installation access only when needed and grant Android temporary read access only to the verified APK under `filesDir/updates/ready/`.
- **Download lifecycle.** Closing the sheet keeps the transfer running but defers installer launch until the user taps again. Pause in the background and resume only in the same process after validating the asset and byte range. Discard partial files on cold start. Keep verified APKs through cancellation or permission denial until installed or superseded.

### Moodle content links and offline filenames
- Route supported same-origin rich-text links through `MoodleContentLink` and `AppNavHost`. Resolve activity module IDs through Room. Keep explicit **Open in Moodle** actions and unsupported links on the external opener. Leave Android link associations unchanged.
- For a missing resource in a forum post, announcement or reply, refresh only the source course's file index and retry once. Use `CourseFileManager` to reuse or download the file. Fall back to the web link if still unresolved after a successful sync. Show a retry message on sync failure.
- Use `OfflineFilePaths` to keep identifiers in private folders. Preserve the sanitized uploaded filename, including case, spaces and underscores. Migrate legacy copies on first access without redownloading. Keep the original accessible until the new copy is complete and any Room path update succeeds.
- Preserve existing public exports. Number duplicate names before the extension, e.g. `Lecture (1).pdf`, on both MediaStore and legacy Android storage.

### Akamai Edge WAF & Rate-Limiting (`moodle.bgu.ac.il`)
BGU Moodle sits behind Akamai Edge WAF (`errors.edgesuite.net`), which returns HTTP `403 Access Denied` HTML or `429` on request bursts:
- All REST calls go through `MoodleMobileClient.callRestFunction`, which enforces global concurrency (`max 2`), `150ms` minimum spacing, and a `15s` WAF cooldown circuit breaker.
- **Never** add eager per-item prefetch storms on cold start. Bound any multi-item fan-out with `Semaphore(2)`, sensible cold-start caps, and immediate short-circuit when `(err as? MoodleRestException)?.isWafOrRateLimit == true`.
- **Never** fall back to HTML scraping when REST failed due to `isWafOrRateLimit` — rethrow so the cooldown protects the session.

### Moodle 4.5 Protocol & Read-Only Safety
- **Quizzes (`mod_quiz`) are strictly read-only:** NEVER call `mod_quiz_start_attempt`, `mod_quiz_save_attempt`, `mod_quiz_process_attempt`, or POST to `/mod/quiz/startattempt.php`. Only view questions for already `inprogress` (`mod_quiz_get_attempt_data`) or finished reviewable (`mod_quiz_get_attempt_review`) attempts.
- **Moodle 4.5 quirks (see `docs/moodle-api-and-html.md`):**
  - `uservisible` is a JSON boolean (`true`/`false`), whereas `visible` is an int (`1`/`0`).
  - `gradereport_user_get_grade_items` and `mod_quiz_get_user_attempts` must pass explicit `userid` resolved via `MoodleMobileClient.getOrResolveUserId()`.
  - Moodle 4.5 delegated subsections (`mod_subsection`) appear both as a placeholder module and as a top-level section with `component == "mod_subsection"`.
  - `mod_assign_get_assignments` sends `includenotenrolledcourses=1` and emits expected per-module access warnings (`item == "module"`, `warningcode == "1"`) for hidden/availability-restricted assignments while still returning all visible assignments; `DeadlineResponse` permits those warnings when `allowModuleAccessWarnings = true`.
  - Boost `<time>` elements leave `datetime=""` empty in server HTML — always read `data-timestamp` first.

### UI, Hebrew Bidi, Adaptive Tablets & One UI Insets
- **Hebrew/English Bidi:** App chrome is locked to `LayoutDirection.Ltr`. **Every** Moodle-sourced string (course names, titles, filenames, section names, authors, descriptions, questions) MUST render with `BidiText` (`TextDirection.Content`), and rich HTML bodies with `HtmlBlocksRenderer` (native Compose — no WebView).
- **Zero initial empty-state flash:** Every Room-backed `*UiState` must default `isInitialLoading: Boolean = true` (set `false` on first Room emission) and suppress empty-state views (and tablet selection clearing) while `isInitialLoading == true`. Seed `CourseHub` and `CourseDetails` frame 0 synchronously via `MoodleRepository.getCachedCourseSnapshot(courseId)`.
- **Refresh UX (`AppRefreshBox`):** Use `AppRefreshBox` across screens instead of raw `PullToRefreshBox` so automatic/button refreshes show a zero-layout-shift `2dp` top progress bar and only physical swipe-down gestures display the circular pull spinner.
- **Snackbar & One UI bottom-bar clearance (Samsung tablets):**
  - Use `appScaffoldContentWindowInsets()` and `AppSnackbarHost(snackbarHostState)` on top-level `Scaffold`s (`WindowInsets(0)` + `scaffoldHandlesSystemBars = false` only on embedded 2-pane detail screens).
  - Add `.consumeWindowInsets(innerPadding)` on `ListDetailPane` hosts.
  - Pair snackbar state with `AppSnackbarEffect(...)` (never launch snackbar coroutines directly in a `LaunchedEffect` that immediately clears the event).
- **Adaptive layouts & Course Workspace:**
  - `CourseVideosScreen` hosts all 10 `CourseSection` tabs (including Zoom and Syllabus) in-place (`Crossfade`) with **lazily scoped** per-section ViewModels so `CourseSidebar` stays stationary and unused sections don't allocate/sync eagerly.
  - Preserve orientation-aware back navigation via `CourseHubRules.resolveCourseSectionBackAction(useWorkspace, hasCourseHubBelow)` (no sidebar → Back goes to `CourseHub`; sidebar visible → Back exits to `Courses`).
- **UI copy & terminology:**
  - **Never display the name `"Mobitti"` anywhere visible in the app** (UI labels, subtitles, tooltips, sheets, notifications, snackbars, or error messages). Internal code identifiers, package/file names, and developer docs may still use `Mobitti`, but all user-facing copy must omit it (use plain terms like `"Time"`, `"Location"`, `"BGU Inbox"`, or `"Exams"`).
  - Always label the user's government ID simply as **`ID`** (never `"BGU ID"`).
- **Settings architecture (`docs/design.md` §9):**
  - `SettingsScreen` uses an adaptive **Category Hub → sub-pages** on Phone/Medium and a **2-pane `ListDetailPane`** (`SettingsRules.supportsTwoPane`) on Expanded tablets (`≥ 840dp`), with **M3 Expressive segmented row stacks** (`ExpressiveRowCard`, `20dp` outer / `6dp` inner corners, `3dp` gaps — never raw default `ListItem` inside cards) and **color-only pills** (no checkmarks).
  - Place new preferences inside one of the 5 existing `SettingsCategory` groups (`Account & Security`, `Appearance`, `Notifications & Alerts`, `Courses & Playback`, `Storage & Diagnostics`), keep `SettingsRules.categorySummary` updated, derive the version footer from `BuildConfig.VERSION_NAME`, and always label the user's government ID simply as **`ID`** (never `"BGU ID"`).

---

## 5. Testing & Git Conventions

- **Unit testing pattern:** Keep business logic, parsers, sync merge rules, deadline/reminder/calendar rules, inset calculations, navigation, update eligibility and filename rules in pure JVM Kotlin classes/objects (no Android framework dependencies) and cover them with JUnit 4 tests in `app/src/test/`. Use MockWebServer for release requests and interrupted downloads.
- **Emulator-free E2E suite (`app/src/test/.../e2e/`):** Full UI + Navigation + ViewModel + Room + OkHttp journeys run on the JVM via Robolectric (SDK 35 via `robolectric.properties`), Compose UI Test (`androidx.compose.ui:ui-test-junit4`), in-memory Room (`AppDatabase` v16), `InMemoryCredentialProvider`, `InMemoryPreferencesDataStore`, in-memory `MoodleCookieJar`, and local `MockWebServer` dispatchers (`FakeMoodleServer`, `FakeGezerServer`, `FakeBgu4uServer`, `FakeMobittiServer`). Always use `E2EAppRule` + `ComposeWaitHelpers` (never touch `AndroidKeyStore`, weaken `network_security_config.xml`, or open real disk DataStore/Room files in E2E tests). Update `AppDatabaseMigrationE2ETest` whenever adding a new Room schema migration.
- **Keep docs in sync:** When adding features, endpoints, or migrations, update `docs/moodle-api-and-html.md`, `docs/gezer-api-and-html.md`, `docs/bgu4u-api-and-html.md`, `docs/design.md`, and `AGENTS.md`.
- **Git hygiene:**
  - Keep `local.properties` untracked (never commit machine-local SDK paths).
  - Keep `app/debug.keystore` tracked so debug APKs share a stable signature across builds.
  - Never print, log, or commit Moodle credentials, `wstoken`, `MoodleSession`, or `sesskey` values (sanitize via `LogRedactor`).
