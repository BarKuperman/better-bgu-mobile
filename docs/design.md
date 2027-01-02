# Better BGU Mobile — Design System & Adaptive Layout Specification

Single source of truth for visual design tokens, Hebrew/English Bidi rules, interaction patterns, and responsive phone + tablet layouts across Better BGU Mobile.

---

## 1. Visual Tokens & Theme (`ui/theme/`)

### Color System ([`Color.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/Color.kt) & [`Theme.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/Theme.kt))
- **Brand palette** when Dynamic Color is off or unavailable
  - Primary actions and selection default to **BGU Orange** (`#BC4700` light / `#FF9A47` dark) and are configurable in **Settings → Appearance → Accent Color** (`BGU Orange`, `Lime`, `Indigo`, `Blue`, `Teal`, `Violet`, `Rose`, plus Android 12+ Material You Dynamic Color). Every preset meets WCAG AA `>= 4.5:1` contrast across Light, Dark, and Pure Black AMOLED surfaces.
  - Tertiary emphasis adapts to the selected accent palette (complementary desert teal `#0E6774` light / `#83D4E0` dark for BGU Orange).
  - Light mode pairs a `#F6F7F9` canvas with white cards. Regular dark pairs `#101113` with `#191A1D`.
- **Theme modes** include System, Light and Dark. Optional Pure Black AMOLED sets dark canvas and surface to `#000000`, cards to `#131415` and dividers to `#28292C`. Dynamic Color on Android 12+ keeps the user's system accents even with OLED enabled.
- **Surface Hierarchy (Material 3 Tonal Ladder):**
  - Page canvas: `background` / `surface`
  - Standard cards & panels: `surfaceContainerLow`
  - Nested cards / active sections / rail: `surfaceContainer`
  - Highlighted controls / placeholders / progress tracks: `surfaceContainerHighest`
  - Subtle hairline separators: `outlineVariant.copy(alpha = 0.5f)`

### Brand Icon & App Mark (`res/drawable/`, `res/mipmap-anydpi-v26/`)
- **Adaptive Launcher Icon (`ic_launcher.xml`, `ic_launcher_round.xml`):** Pure vector "Slashed B" mark on a flat official BGU Orange (`#F6921E`) canvas (`ic_launcher_background.xml`), pairing a crisp `#FFFFFF` geometric `B` with a `45°` diagonal cut revealing a deep obsidian (`#16181E`) lower-right corner (`ic_launcher_foreground.xml`), plus a matching single-color Android 13+ Material You themed icon layer (`ic_launcher_monochrome.xml`).
- **In-App Mark (`ic_brand_logo.xml`):** Self-contained `72dp` vector cropped to the visible adaptive icon area (`18..90`), rendered inside a `20dp` rounded container on `LoginScreen`.
- **Notification Small Icon (`ic_notification_brand.xml`):** Dedicated `24dp` monochrome `#FFFFFF` silhouette of the Slashed `B` used by `AnnouncementSyncWorker` (announcements, watched forums, grades) and `AssignmentReminderWorker` (assignment/quiz reminders), keeping `ic_notification_download.xml` exclusively for `LectureDownloadWorker`.

### Course Accent Colors ([`CourseAccentColors.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/CourseAccentColors.kt))
- Persisted per course on `CourseEntity.accentColorHex` (`#RRGGBB` or `null`).
- Resolve through `rememberCourseAccent(hex, courseId)`. Missing or reset colors use a stable palette entry derived from the Moodle course ID without writing a default to Room. Foreground contrast is computed against the active app surface and tinted container, independent of the device theme override.
- Applied consistently to:
  - Tinted course icon in `CoursesScreen` and top accent strip on the At-a-Glance card and `CourseSidebar`
  - Left accent bar (`4dp`) on `StorageManagerScreen` rows
  - Course name pills on cross-course cards (`AcademicOverviewScreen`, `WatchlistScreen`)
  - Icon containers / total grade chips inside a course

### Shape & Spacing Scale
- The redesigned Courses screen uses a 32sp heading, 20sp lecture title, 16sp course titles and 13sp supporting text. Use 20dp gutters, 18dp cards, a 22dp resume banner and at least 48dp tap targets.
- **Spacing grid:** `4dp` / `8dp` / `10dp` / `12dp` / `16dp` / `24dp`
- **Corner radii:**
  - Compact badges / tags: `6dp – 8dp`
  - Buttons / search fields / snackbars / nested rows: `12dp – 14dp`
  - Standard cards (`CourseCard`, `AssignmentCard`, `ForumDiscussionCard`, `AnnouncementCard`): `16dp`
  - Hero / summary cards (`CourseAtAGlanceCard`, `CourseTotalHeroCard`, `StorageSummaryHeroCard`): `18dp`
  - Status pills & progress tracks: `999dp` (full capsule)
- **Readable Measure:** Prose, settings, forms, and gradebooks cap at **`760dp`** centered on `Medium` and `Expanded` screens so line lengths stay comfortable.

---

### Courses, Calendar, Saved & Course Hub

- **4-tab root navigation (`AppNavHost.kt`):** **Courses · Calendar · Saved · More** in fixed order on both the bottom `NavigationBar` (`< 600dp`) and left `NavigationRail` (`≥ 600dp`), wrapped in `rememberSaveableStateHolder` to preserve scroll positions, sub-tabs, filters, and tablet selections across switches and rotation. Pressing Back from `Calendar`, `Saved`, or `More` returns to `Courses` before exiting (`MainTabNavigationRules`). **Settings** lives on its own `Routes.SETTINGS` screen opened from the `Courses` top-bar gear icon on phones and pinned at the bottom of the tablet `NavigationRail`. The **Calendar** tab carries a shared unfiltered urgency badge (`DeadlineUrgencyRules`).
- **More hub (`MoreScreen.kt`):** Extensible M3 Expressive grouped tools hub hosting **Academic Tools** (**Exams**, **Grades**, **Historical Distributions**, **What-If Calculator**) and **App** (**Settings** → `Routes.SETTINGS`), with room for future BGU academic tools.
- **Courses screen:** Header provides **Search**, **Notifications bell** (unified unread badge across Moodle announcements, watched forums, and private **BGU Inbox** messages), **Refresh**, and **Settings gear**. Course rows display only the resolved course icon (`StudyIcon` via `CourseIconRules.resolve(iconKey, fullname)`), course fullname (`BidiText`), lecturer name(s) (`BidiText`, omitted if blank), star indicator outside the Starred tab, and `⋮` menu (`Course details & appearance`, `Refresh entire course`). Course pinning is removed in favor of Moodle Stars; legacy `PINNED` notification scopes migrate automatically to `STARRED`.
- **Notifications hub (`AllAnnouncementsScreen.kt`, `BguInboxUi.kt`, `Routes.ALL_ANNOUNCEMENTS`):** Unified 3-tab hub (**Announcements**, **Forums**, **BGU Inbox** with compact pill unread badges so all 3 tabs fit on narrow phones without overflow), search, filters, mark-all-read, and adaptive 2-pane `ListDetailPane` on Expanded tablets. **BGU Inbox** fetches strictly private MyBGU student messages (`onlyInFeed=false`, never campus feed/ads), renders ordered text/image/video fields natively (`BidiText`, `HtmlBlocksRenderer`, cookie-less Coil `externalImageHttpClient`, `ExternalLinkOpener`), and tracks read state strictly locally in Room.
- **Exams screen (`ExamsScreen.kt`, `Routes.EXAMS`):** Dedicated exam schedule & Gezer grades screen opened from `More` (with Back navigation and optional `highlightSemester`/`highlightExamId` jump args from `Grades`), keeping the top bar (`Exams` + `Updated ...`, calendar export, refresh) and 2-tab `StudyTabs` (`Upcoming (N)` · `Gezer`) in English LTR and rendering exam content in natural Hebrew RTL with isolated per-tab `LazyListState`s (keeping `Upcoming` anchored at the earliest month on load/filter changes):
  - **Upcoming:** Works immediately via MyBGU/Mobitti even before a Gezer Israeli ID is entered (gating only the **Gezer** tab on the ID form). Reconciles Mobitti exam start/end times, building, room, and campus (or a muted `"טרם נקבע מקום"` chip) onto Gezer upcoming rows (`MobittiExamMatchRules`), with month-grouped date tiles, multi-select `הכל` + Moed filter chips, and selective multi-moed `.ics` / native calendar export upgraded to timed events (3-hour default when `endTime == null`) with `LOCATION` populated when assigned.
  - **Gezer:** Course-grouped exam & grade cards using `Modifier.drawBehind` for the 4dp start accent strip (headline grade pill, inline sitting rows with exam date, `פורסם` timestamp, raw exam + final grades, offline-cached scan PDF buttons), semester average + `90+ / 80–89 / <80` hero card, a **`התפלגות`** distribution button whenever a distribution-eligible grade exists (opening the full-screen `GradeDistributionSheet` in-place), and **BGU4U fallback grades** explicitly badged **`מ-BGU4U`** whenever Gezer has not reported a grade for a course or sitting yet while BGU4U has one (without overriding existing Gezer grades). Supports animated highlight + scroll-to-exam when jumped to from `Grades`.
- **Grades screen (`Bgu4uGradesScreen.kt`, `Bgu4uGradesContent.kt`, `Routes.BGU4U_GRADES`):** Standalone BGU4U screen opened from `More` (with English LTR top bar `Grades` + `Updated ...`, What-If Calculator shortcut, official transcript PDF sheet `SCRR031W`/`SCRRE31W`, and refresh; Hebrew RTL body). Shows the official weighted GPA & cumulative credits hero card, semester filter chips + weighted semester strip, and course cards using `Modifier.drawBehind` for the 4dp start accent strip (avoiding `IntrinsicSize.Min` clipping on multi-line `FlowRow` chips). Chips show raw Gezer exam grades (`מועד א'`, `מועד ב'`) and tinted `בוחן 1`/`בוחן 2` midterms (clickable to navigate to `Routes.exams(semesterTitle, examId)`), falling back to explicitly labeled `סופי א'` transcript grades; refreshes sync BGU4U and Gezer in parallel.
- **What-If Grade Calculator (`WhatIfCalculatorScreen.kt`, `WhatIfCalculatorSheets.kt`, `WhatIfCalculatorViewModel.kt`, `WhatIfCalculatorRules.kt`, `Routes.GPA_CALCULATOR`):** Dedicated full-screen GPA simulator opened from `More` or `Grades`, keeping a single Refresh action in the English LTR top bar and an explicit `אפס שינויים (N)` button inside the live Hebrew RTL GPA hero strip (with 1-tap Undo snackbar). Pulls live BGU4U grades and credits (while remaining usable without an ID via manual/catalog courses), deduplicates retakes automatically, lets students modify grades and `נק"ז` on existing courses, add courses from the campus-isolated BGU catalog or freely with structured Gregorian `(year, semester)` selection, and configure per-course weighted percentage breakdowns (exam, homework, quiz, lab, project) with optional `מגן` shield rules and single-missing-component target solving. Persists simulations locally in Room (`what_if_course_overrides` / `what_if_custom_courses`) and adapts from `ModalBottomSheet` on phones to a live 2-pane `ListDetailPane` on Expanded tablets (`≥ 840dp`).
- **Historical Grade Distribution Search (`HistoricalDistributionSearchScreen`):** Dedicated `Routes.HISTORICAL_DISTRIBUTIONS` screen opened from `More`. Strictly campus-isolated between **Beer-Sheva** and **Eilat** — automatically detected from BGU4U and configurable via **Settings → Account & Security → BGU Campus** (`Auto` / `Beer-Sheva` / `Eilat`) — searching single-campus catalogs (`2015–2027` baseline + lazy CDN ETag refresh, with automatic `202 → 232` / department-migration lineage unification) by Hebrew title, preserved historical alias (`לשעבר: ...`), 3-part/8-digit code, or department filter, with per-campus recent searches and direct-code lookup fallback for unlisted courses.
- **Full-screen Grade Distribution (`GradeDistributionSheet.kt`, `GradeDistributionLayoutRules.kt`):** Unified full-screen `Dialog` (no accidental swipe-to-dismiss) shared by `Exams` (Gezer), `Grades` (BGU4U), and `Historical Distributions`. On `Compact` and `Medium` (`< 840dp`), it uses a centered `680dp` two-tier collapsing header (Back, fading collapsed title, clickable `"שלך"` grade pill on own sittings, privacy-safe PNG share + Registrar PDF open/share) above a scrollable `LazyColumn` with unwrapped full-width `BidiText` course title + `FlowRow` metadata chips, **Year & Semester Switcher** (`‹`/`›` + `ModalBottomSheet` picker), cohort track (`כללי · מועד א' · מועד ב'` + dynamic `מועד ג'`/`בוחן`), enrolled-only `ציון סופי` vs. `ציון בחינה` toggle, animated 10-bucket LTR histogram, 4-column stat strip, Student Position card, and a strictly lazy **Multi-Year Comparison (`השוואה רב-שנתית`)** card. On `Expanded` tablets (`≥ 840dp`), it expands to a `1320dp`-capped **2-pane analytics workspace**: full-width identity top bar (with action labels `שתף` / `PDF רשמי` at `≥ 960dp`), unified horizontal filter toolbar (single row `≥ 960dp`, 2-row `840–959dp`), centered `460dp` Term Picker `Dialog`, an independent primary pane (taller histogram with horizontal dashed gridlines, dedicated top mean-callout lane + dashed mean line, cumulative top-% inspection, 4-column stat strip, Student Position card with visual `0–100` track, and interactive 4-group **Grade-Band Breakdown** card cross-highlighting the histogram), and an independent `340–430dp` side pane hosting **Multi-Year Comparison** (strictly lazy with local catalog quick-jump chips until **השווה שנים** is tapped, then updating the primary histogram live side-by-side when clicking trend points or semester rows).
- **Continue Watching banner:** Features the latest unfinished lecture (`positionMs > 15s`, `isWatched = 0`, excluding finished/auto-watched lectures) with a cached wave drawing, `All (N)` sheet when multiple exist, and an `×` dismiss button (`ContinueWatchingVisibilityRules`). Once dismissed, it stays hidden until the user watches any unfinished lecture again (`updatedAt > dismissedAtMs`, including re-watching the same lecture). Can be disabled entirely in **Settings → Show Continue Watching**.
- **Saved screen (`SavedScreen.kt`):** Combined host with `StudyTabs` (**Watchlist** default / **Downloads**) and a single `AppSnackbarHost` supporting 1-tap Undo. Watchlist course filters use `BidiText` and clearly mark verified offline copies with an `Offline` badge without coupling bookmark removal to offline deletion. Downloads keeps a secondary segmented filter (**Videos** / **Files**).
- **Calendar screen (`AcademicOverviewScreen.kt`, `CalendarExamComponents.kt`):** Unified academic calendar combining **Exams** (Gezer + scheduled hours/rooms reconciled via `MobittiExamMatchRules`, never naming "Mobitti" in UI copy), **Tasks (Assignments)**, and **Quizzes**. Defaults to an expandable **Month Grid** (`Sun–Sat`, `Asia/Jerusalem`, `DeadlineCalendarRules`) collapsible to a **Week Strip** with `HorizontalPager` swipe navigation between months/weeks, course-colored exam bars (solid `4dp` bar for `מועד א'`/midterms, 3 separated `dp`-scaled dashes for `מועד ב'`/special), deadline dots, `<` / `>` navigation, contextual `All dates` / `Today` / `Next exam` quick-jump pill, 4 equal-width filter pills (`All` / `Exams` / `Tasks` / `Quizzes`), `מועד ב'` (enabled by default) & `Active` course toggles, day-grouped unified agenda (**Overdue & Closed**, per-day items with exam cards showing time/room/study-gap and dashed start accent strip on `מועד ב'`, **No due date**, collapsible **Completed & Graded**), top-bar **Export (.ics)** sheet (supporting combined Tasks & Quizzes + Exams by Moed), single-flight stale exam sync (`ExamSyncCoordinator`), lifecycle-aware clock refresh on resume and midnight, phone exam detail `ModalBottomSheet`, and Expanded tablet 2-pane `ListDetailPane` that auto-selects the first item of a newly chosen day (`resolveSelectionForDayChange`).
- **Course Hub & Tablet Workspace (`CourseHubScreen.kt`, `CourseSidebar.kt`):** Clean blank top bar on `CourseHub` (the full course title, staff, and icon live inside the layered Compose cover banner; top-bar Info icon opens **Course Details & Appearance**). Features the **Next assignment** shortcut (`CourseHubRules`), the **Next exam** shortcut (matched via `CourseExamMatchRules` from Gezer + Mobitti time/room), full-width **Course Page** row + 9 flexible section tiles (2-col compact / 3-col medium, including **Syllabus** backed by BGU's `local_syllabus_creator` with native M3 Details/Staff/Evaluation/Outline/Bibliography cards, HE/EN toggle, `Updated ...` timestamp, manual-refresh-only caching, and explicit parse-error handling). The **`Grades & Exams`** section (`CourseGradesContent.kt`) always renders an **Exams** block above **Moodle Grades** (showing upcoming exams with Mobitti exact time & room + 1-tap calendar export, past & graded sittings with scan PDF download/open, BGU4U fallback grades, inline full-screen `GradeDistributionSheet`, or an explicit syncing / unavailable / connect-ID state when no exams match), sharing `ExamSyncCoordinator`'s single-flight 5-min Gezer/Mobitti and 15-min BGU4U staleness TTL with `ExamsScreen`. Neither Course Hub's cover banner nor `CourseSidebar`'s header displays an overall course grade.
- **Course Details & Appearance (`CourseDetailsScreen.kt`):** Live preview banner, full course metadata (course name, course number + Moodle ID with clipboard copy, parsed staff list, department/category, course term dates), **16 custom course logos** (`CourseIconRules`, `CourseEntity.iconKey` with `Auto` subject default), and a **2 × 6** color grid (`11` `DETAIL_GRID_PRESETS` + `1` rainbow custom-color swatch in slot 12 opening a lazy `CustomCourseColorDialog` with preview pill, HSV canvas, Hue slider, and `#RRGGBB` Hex input). Section headers are height-locked (`36dp`, fixed `32dp` status/Reset slot) for zero vertical shift, and selecting/resetting logos or colors updates silently without toasts.
- **Theme-aware file badges (`CourseFilesTabContent.kt`):** File extension badges resolve through `rememberCourseAccent` so every file category maintains WCAG AA contrast across OLED, Regular Dark, and Light themes.

## 2. Hebrew / English Bidi Rules ([`BidiText.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/BidiText.kt))

- The app chrome (`LocalLayoutDirection`) is intentionally locked to **`LayoutDirection.Ltr`** (English UI navigation, icons, and back gestures).
- **Mandatory Rule:** Every Moodle-sourced text field (course names, teachers, lecture titles, filenames, section headers, assignment titles, announcement/forum subjects & bodies, Watchlist course filter chips) MUST render via `BidiText` (`TextDirection.Content` + `unicode-bidi` plaintext semantics) so Hebrew strings align naturally right-to-left without scrambling punctuation or mixed numbers (e.g., `"מבני נתונים (202.1.1031)"`).
- **Native HTML Tables ([`HtmlTableBlock.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/HtmlTableBlock.kt), [`HtmlTableLayoutRules.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/HtmlTableLayoutRules.kt), [`MoodleHtmlTableParser.kt`](../app/src/main/java/com/betterbgu/app/core/network/MoodleHtmlTableParser.kt)):** Rendered natively in Compose (no WebView) across Course Pages, Announcements, Forums, Assignments, and Quizzes. Ignores WYSIWYG inline `%`/`px` widths in favor of shared per-column widths computed from cell content, aligns rows vertically with `colspan`/`rowspan` support and per-cell `text-align`, switches `LocalLayoutDirection` to `Rtl` for Hebrew tables and BGU's RTL-editor TinyMCE English tables (cells carrying `dir="ltr"` inside a `dir`-less `<table>`), scales narrow tables proportionally to fill available width, and provides smooth in-place horizontal scrolling with edge fades and a thin `2.5dp` bottom scroll thumb for wide tables.

---

## 3. Micro-Interactions & State Contracts

1. **Zero Initial Empty-State Flash (`isInitialLoading`):**
   - Every Room-backed `*UiState` MUST include `val isInitialLoading: Boolean = true` (set to `false` on the first real Room `combine` emission).
   - Screens MUST suppress empty-state placeholders and `"Not synced yet"` labels while `isInitialLoading == true`.
   - During a partial Deadlines refresh, keep cached items visible for unverified courses and report the incomplete refresh through the existing error message. Show the success count only after both lists cover every requested course.
2. **Upgraded Snackbars ([`AppSnackbarHost.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/AppSnackbarHost.kt)):**
   - Every `Scaffold` uses `AppSnackbarHost(snackbarHostState)` and `AppSnackbarEffect(...)` (composition-scoped coroutine so immediate state consumption never cancels the active snackbar).
   - New snackbars immediately replace active ones (never queue), support horizontal swipe-to-dismiss, auto-dismiss info messages in ~2.2s, and provide **1-tap Undo** (~4s) for reversible destructive/hiding actions (Mute Assignment/Quiz, Watchlist Remove / Mark Watched).
3. **Explicit Sign-Out Confirmation & Cleanup Policy:**
   - The Settings sign-out dialog must disclose all removed local state (credentials/tokens/cookies, cached courses/grades/announcements/forums/deadlines/Zoom, watch progress/watchlist/colors/mutes, active downloads, and app-private offline videos, subtitles & course files — with live offline size / active download counts when present) and reassure users that files already exported to public `Movies/` or `Downloads/` are untouched.
   - Sign-out executes on an application-scoped coroutine (`SignOutCoordinator`) so leaving or rotating Settings never aborts cleanup, stopping all background workers before deleting files and clearing Room, and surfacing any failure via `AppSnackbarHost` while resetting the busy state.
   - Auth routing is driven solely by `AuthSessionController.sessionState` (`Loading` / `Unauthenticated` / `Authenticated`). Login form state has no sticky success flag, clears transient input on success, and is disposed per session via `AuthUiSessionViewModel` so sign-out or session invalidation always returns to an empty `LoginScreen` (with an expired-session banner when invalidated) and never flashes previous-account screens.
4. **Refresh Indicators (`AppRefreshBox.kt`) & Progressive Stale Auto-Sync:**
   - Course sections silently refresh when opened if `lastSyncedAt` is older than 5 minutes (`CourseSectionSyncRules`), showing cached Room content immediately.
   - All refreshable screens use `AppRefreshBox`: physical swipe-down triggers the elastic circular pull-to-refresh spinner, while automatic stale refreshes and button-triggered refreshes display a zero-layout-shift **`2dp` top `LinearProgressIndicator`** (upgrading to determinate progress during multi-page Course Videos streaming).
   - Course Videos stream pages into Room as each page arrives on cold cache, use warm-cache incremental crawling (`fetchCourseVideosIncremental`, stopping early once cached lectures are reached) on automatic stale checks, and enforce single-flight refresh coordination (`VideoRefreshCoordinator`, where manual pull-to-refresh supersedes an active background incremental check).

5. **Unified Error Handling & Presentation ([`AppError.kt`](../app/src/main/java/com/betterbgu/app/core/error/AppError.kt), [`AppErrorMapper.kt`](../app/src/main/java/com/betterbgu/app/core/error/AppErrorMapper.kt), [`AppErrorComponents.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/AppErrorComponents.kt)):**
   - All network, protocol, auth, playback, download, file, and calendar exceptions map through `AppErrorMapper` (pure JVM, redacted via `LogRedactor`, never leaking raw OkHttp/JVM host strings, URLs, `"null"`, REST function names, or `"BGU ID"`). Coroutine cancellation is rethrown via `runCatchingCancellable`.
   - **`AppErrorBanner`** (`StudyCardShape`, leading icon, `BidiText`, high-contrast Retry + 48dp Dismiss) renders above cached content when a refresh fails—using calm `surfaceContainerHigh` (`WARNING`) for transient offline/timeout/rate-limit notices and `errorContainer` (`ERROR`) for hard failures.
   - **`AppErrorState`** renders when a list or detail screen has no cached content and failed to load (eliminating double "banner + empty state" layouts and infinite spinners).
   - **`InlineFormError`** renders animated `BidiText` errors inside authentication forms, Gezer onboarding, Settings credential dialogs, and the Updates sheet.
   - **Settings → Storage & Diagnostics → Error Logs** records sanitized failures across Moodle REST/AJAX, Gezer, and ExoPlayer playback.

---

## 4. Adaptive Breakpoints (`WindowSizeClass`)

All layout adaptation is driven by **live window width** (`LocalWindowLayoutInfo` in [`AdaptiveLayout.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/AdaptiveLayout.kt)), automatically responding to rotation, split-screen, foldables, and Samsung DeX:

| Class | Window Width | Top-Level Chrome | Layout Behavior |
| :--- | :--- | :--- | :--- |
| **`Compact`** | `< 600dp` | Bottom `NavigationBar` (4 tabs) | Single-column lists, full-screen detail pushes, floating dual-stream video overlay |
| **`Medium`** | `600dp – 839dp` | Left `NavigationRail` (`80dp`, 4 tabs) | 2-col grids (`Courses`, `Saved`, `Videos`), **3-col** `CourseHub` tile grid, centered `760dp` reading/settings |
| **`Expanded`** | `≥ 840dp` | Left `NavigationRail` (`80dp`, 4 tabs) | 2–3 col grids, **Persistent `CourseSidebar`**, **2-pane Master–Detail** (gated on `≥ 641dp` remaining width), **Split-Screen Dual Video Player** |

### Per-Screen Adaptive Matrix

| Screen | `Compact (< 600dp)` | `Medium (600–839dp)` | `Expanded (≥ 840dp)` |
| :--- | :--- | :--- | :--- |
| **Courses** | 1-col list + Bottom bar | 2-col grid + `NavigationRail` | 2-col (`<1000dp`) / 3-col (`≥1000dp`) grid + `NavigationRail` |
| **Calendar (root tab)** | Collapsible Month/Week grid + unified agenda (Exams, Tasks, Quizzes) → push detail / exam sheet | Centered `760dp` Month/Week grid + agenda → push detail / exam sheet | `NavigationRail` + **2-Pane `ListDetailPane`** with auto-selected first item on day change (`EmbeddedExamDetail`, `EmbeddedAssignmentDetail`, `EmbeddedQuizDetail`) |
| **More (root tab)** | Grouped M3 Expressive hub (`Exams`, `Grades`, `Historical Distributions`, `Settings`) | Centered `760dp` hub + `NavigationRail` | Centered `760dp` hub + `NavigationRail` |
| **Exams (`Routes.EXAMS`) & Grades (`Routes.BGU4U_GRADES`)** | 1-col Hebrew RTL Upcoming/Gezer & BGU4U cards + full-screen Grade Distribution | 1-col + Back nav | **2-col Upcoming / Gezer / BGU4U grids** (`≥ 720dp` content width) & **2-Pane `1320dp` Grade Distribution workspace** (histogram + band breakdown primary pane beside lazy Multi-Year side pane + centered Term Picker `Dialog`) |
| **Saved (root tab)** | `StudyTabs` (Watchlist / Downloads) 1-col | 2-col grid + `NavigationRail` | 2-col (`<1100dp`) / 3-col (`≥1100dp`) grid + `NavigationRail` |
| **Course Entry** | `CourseHub` (layered cover + full-width `Course Page` + 2-col tiles) → `CourseSection` | `CourseHub` (layered cover + full-width `Course Page` + 3-col tiles, centered) → `CourseSection` | **Direct to Course Workspace**: Persistent `CourseSidebar` + **`Course Page`** (skip hub hop) |
| **Course Page** | Full-width collapsible sections + `All` / `Notes & Pages` + Collapse All | Centered `860dp` collapsible sections | `CourseSidebar` (`260dp`) + centered `860dp` native Moodle homepage (`mod_page` reader at `760dp`) |
| **Course Videos** | 1-col list | 2-col grid | `CourseSidebar` (`260dp`) + 2-col (`<1100dp`) / 3-col (`≥1100dp`) grid |
| **Course Files / Grades & Exams / Zoom / Syllabus** | Full-width 1-col | Centered `760dp` / `860dp` | `CourseSidebar` (`260dp`) + centered `760dp` / `860dp` content |
| **Course Assignments / Quizzes / Announcements / Single-Forum** | Full-screen list → push detail (Quiz Question Viewer full-screen) | Centered `760dp` list → push detail (`760dp` Question Viewer) | `CourseSidebar` (**auto-collapsed to `72dp` rail on `840–1099dp`**, full `260dp` on `≥1100dp`, toggleable) + **2-Pane `ListDetailPane`** when remaining width `≥ 641dp` (gracefully falls back to single-pane if manually expanded sidebar leaves `< 641dp`) |
| **Notifications (`Announcements` / `Forums` / `BGU Inbox`) & Multi-Forum** | Full-screen list → push detail | Centered `760dp` list → push detail | **2-Pane `ListDetailPane`** (`≥ 641dp` guardrail) |
| **Settings** | M3 Expressive Category Hub (Account hero + 4 summary rows) → category sub-pages | Centered `680dp` Category Hub → category sub-pages | **2-Pane `ListDetailPane`** (`320–360dp` Account + category rail left, live `AnimatedDetailPane` detail right) |
| **Storage Manager / API Logs** | Full-width 1-col | Centered `760dp` | Centered `760dp` |
| **Login** | Full-width form | Centered `460dp` elevated card | Centered `460dp` elevated card |
| **Video Player (Dual-Stream)** | Fullscreen + draggable floating PiP overlay | Split View available in landscape (`≥700dp`) | **Default Side-by-Side Split** (`68%` main / `32%` secondary, draggable `35–80%`, 1-tap toggle to Overlay) + hardware keyboard shortcuts |

### Minimum Pane Width Guardrails
- No content list or detail pane may ever be narrower than **`320dp`** (`AdaptiveLayoutRules.canFitTwoPanes(availableWidthDp)` requires `≥ 641dp` after subtracting any active sidebar/rail + `1dp` divider, and `listPaneWidthDp` caps the list width so detail always retains `≥ 320dp`).
- When inside a course on `840–1099dp` with a 2-pane section active, the `CourseSidebar` defaults to its slim **`72dp` icon rail** (user can expand/collapse via `«` / `»`). If manually expanded to `260dp` on an `840dp` window (`579dp < 641dp`), the section automatically falls back to single-pane rather than squeezing detail below `320dp`.

## 8. Motion & Navigation Transitions (`AppMotion`)
- **Opaque Canvas Rule (Zero White Flash):**
  - `res/values/themes.xml` (`#F6F7F9`) and `res/values-night/themes.xml` (`#101113`) match the default light and dark backgrounds for cold launches.
  - `Theme.kt` synchronizes `window.setBackgroundDrawable(ColorDrawable(colorScheme.background.toArgb()))` whenever Light, Dark, Dynamic Color, or AMOLED Dark (`#000000`) changes.
  - `MainActivity.kt` wraps `AppNavHost` inside an opaque `Surface(color = MaterialTheme.colorScheme.background)`.
- **Material 3 Shared Axis X Navigation (`AppMotion.kt`):**
  - Uses **fixed dp travel** (`32.dp` on `Medium`/`Expanded` tablets, `48.dp` on `Compact` phones) with `StandardEasing` (`FastOutSlowInEasing`, `260ms` enter / `220ms` exit, `240ms` pop-enter / `220ms` pop-exit) so frame-1 composition does not swallow most of the slide and top bars glide cleanly without jumping.
  - `CourseHubViewModel` and `CourseDetailsViewModel` seed their initial state synchronously from `MoodleRepository.getCachedCourseSnapshot(courseId)` so course banners render on **frame 0** with zero blank-box flash mid-slide.
  - Tablets avoid bezel-shrinking `scaleOut`/`scaleIn` on full-screen `NavHost` roots so sidebars and rails glide cleanly without edge gaps.
- **Persistent Shells & Crossfades:**
  - `Courses`, `Calendar`, `Saved`, and `More` share a single `Routes.MAIN_TABS` destination with a stationary `NavigationRail`/`NavigationBar`, `rememberSaveableStateHolder`, and `90ms` `Crossfade`. `Exams` (`Routes.EXAMS`), `Grades` (`Routes.BGU4U_GRADES`), `Historical Distributions` (`Routes.HISTORICAL_DISTRIBUTIONS`), and `Settings` (`Routes.SETTINGS`) open as dedicated full-screen destinations.
  - Course sections switch in-place inside `CourseVideosScreen` (`90ms` `Crossfade`, with lazily scoped per-section ViewModels) so `CourseSidebar` stays completely stationary; `CourseSidebar` clips (`clipToBounds`) with a `requiredWidth(260.dp)` expanded container during its `180ms` collapse/expand width animation.
  - 2-pane `ListDetailPane` detail swaps use `AnimatedDetailPane` (`90ms` `Crossfade`) over an opaque `MaterialTheme.colorScheme.background` surface.

---

## 9. Settings Design Contract ([`SettingsScreen.kt`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsScreen.kt), [`SettingsSections.kt`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsSections.kt), [`SettingsRules.kt`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsRules.kt))

Future changes or additions to Settings MUST preserve these design decisions:

1. **Adaptive Category Hub → 2-Pane Master–Detail:**
   - **`Compact` & `Medium` (`< 840dp`):** Top-level `Settings` renders a clean Category Hub (Account Hero card + 4 primary category rows with dynamic live summaries + `BuildConfig.VERSION_NAME` footer — **no** instructional helper copy like *"Tap any category above to configure"*). Selecting a category transitions in-place to that category's detail view with `BackHandler` returning to the hub.
   - **`Expanded` (`≥ 840dp`, via `SettingsRules.supportsTwoPane`):** Renders a true 2-pane [`ListDetailPane`](../app/src/main/java/com/betterbgu/app/ui/theme/AdaptiveTwoPane.kt) (`320–360dp` master rail on the left with `primaryContainer` active highlight; `AnimatedDetailPane` detail view on the right filling the pane cleanly with `24dp` horizontal padding, centered up to `960dp` on ultra-wide displays). Never revert to a giant single-column wall of settings.
2. **5 Fixed Categories (Place New Settings Inside Existing Categories):**
   - **Account & Security** (Account hero card), **Appearance**, **Notifications & Alerts**, **Courses & Playback**, and **Storage & Diagnostics**.
   - **Hide speaker names** sits beside **Captions On by Default** in Courses & Playback. It defaults to on and applies when a lecture opens, independently of whether captions start enabled. Switch it off to see the original labels, including repeated technical headings that look like names.
   - Whenever adding a new preference, place it inside the matching existing category and update [`SettingsRules.categorySummary`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsRules.kt) if it affects the high-level summary, rather than creating new 1–2 item top-level cards.
3. **Material 3 Expressive Grouped Surfaces (No Raw `ListItem` Stripes):**
   - Group related rows with [`ExpressiveRowCard`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsSections.kt) using **`20dp` outer corners, `6dp` inner corners, and `3dp` micro-gaps** (`ExpressiveRowPosition.SINGLE / FIRST / MIDDLE / LAST`) on `surfaceContainerLow` with a subtle `outlineVariant.copy(alpha = 0.45f)` border.
   - Do **not** place default Material 3 `ListItem` components inside cards (their opaque `surface` container clashes with `surfaceContainerLow`).
   - Use [`SettingsTonalIconBadge`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsSections.kt) for top-level categories / notification channels and [`SettingsNeutralIconBadge`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsSections.kt) for inner rows.
4. **Controls & Visual Restraint:**
   - **Color-only pills (no checkmarks):** Use [`SettingsSegmentedPillRow`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsSections.kt) and [`SettingsChoicePill`](../app/src/main/java/com/betterbgu/app/feature/settings/SettingsSections.kt) where `primaryContainer` fill signals selection without check icons.
   - **Inset sub-panels for expandable options:** When a toggle reveals sub-controls (e.g., notification interval + scope, reminder lead time), render them inside a rounded `14dp` `surfaceContainer` inset container within the same card so hierarchy is unmistakable.
   - **Live feedback where helpful:** Keep the live mini course-card preview and wrapped 7-swatch grid (all swatches visible without horizontal scrolling) in **Appearance**, and the real-data 3-segment storage bar (`Videos`, `Course Files`, `Cache`) backed by `StorageOverview` in **Storage & Diagnostics**.
5. **Copy & Terminology Rules:**
   - **Government ID = `"ID"`:** Refer to the user's Israeli ID / passport simply as **`ID`** (`ID Connected`, `ID Not Set`, `Set ID`, `Update ID`, `Clear ID`) — never `"BGU ID"`.
   - **Dynamic version footer:** Always derive the footer from `BuildConfig.VERSION_NAME` (`Better BGU v${BuildConfig.VERSION_NAME}`) rather than hardcoding version strings.


## 10. Links in Moodle content

Tapping a supported link in rich text opens the synced item in the current navigation stack. Back returns to the source. Course links respect the workspace layout. Explicit **Open in Moodle** actions, unsupported URLs, and targets missing from local storage retain the external opener. Android link associations are unchanged.

For a Moodle file resource missing from the index, posts and replies first sync their course files once. For a matched resource, reuse the existing offline file or download it into private course storage. The system file viewer opens it if the user is still on the source screen. Files remain available under **Course → Files → Offline**. Export to public Downloads is a separate action.

## 11. Downloaded filenames

Opening and sharing a course file uses its existing sanitized filename, including the original case, spaces, underscores, and extension. Private folders separate files with the same name. The Files tab can still show the Moodle activity title. Cached attachments use a private folder for each discussion and attachment.

On first open, share, or export, move an older prefixed course file locally. Keep the old name accessible until the new file is ready and Room records its path. Existing public copies stay in place. Public exports save into `Downloads/BetterBGU/` (and `Movies/BetterBGU/` for videos) by default or directly into `Downloads/` (and `Movies/`) via **Settings → Storage & Diagnostics → Export Location**—never into per-course subfolders. When exporting another copy, add a number before the extension, such as `Lecture (1).pdf`.

## 12. App updates

Release builds ask once on the first normal Courses visit, after notification permission and any pending deep link. **No thanks** leaves checks off. **Settings → Storage & Diagnostics → App updates** provides the switch, installed version, last check, and **Check for updates**. Manual checks work with the switch off. Debug builds use a different package and cannot install production updates.

When enabled, check GitHub on foreground entry at most once every 24 hours. A manual check also resets the interval. Automatic failures stay quiet. Use a dismissible, full-width Courses card for a newer stable version. Dismissal applies only to that version. Settings retains access.

Courses and Settings share one bottom sheet with installed and available versions, date, size, GitHub link, and scrollable release notes. The sheet grows to about 90% of screen height and keeps progress or installation controls visible. Render headings, bold, bullets, inline code, and web links as native text. Show a placeholder until maintainers edit the GitHub description.

**Install update** starts a private download. Closing the sheet keeps the transfer active and defers installation to **Install now**. Leaving the foreground pauses the transfer. Resume in the same process only. A new process discards unfinished files and waits for a new tap. A verified APK survives cancellation and permission denial until the app updates or a newer release supersedes it.

Use a separate GitHub client with no university credentials. Match the stable tag, release APK and SHA-256 asset. Recheck the digest, package name, signing certificates, version name and Android version code before every install. Permit an equal day-based code only for a newer version name. Share only the verified APK through a temporary FileProvider read grant. Android handles installation confirmation. The app schedules no background update checks.

## Announcement settings

Course Announcements offers Starred, In Progress and Selected courses. The searchable picker starts with the active scope and remembers saved choices until sign-out. Refresh loads all courses. Saving no courses pauses announcement checks without changing grade or forum settings.

## Announcement activity

Sort announcement lists by latest activity. Label reply dates and keep the original date in detail. Opening clears the unread count immediately. Capture the previous read position first, then reveal the New replies divider once fresh content loads. A missing target falls back to the replies section.

## Recent announcement checks

Expand Recent checks under Course Announcements to see the last five background attempts. Only start times and fixed outcome labels are saved, and sign-out clears them. A gap alone cannot identify why Android delayed a check.

## Courses bell

Keep the bell touch target at least 48dp. Measure the unread badge outside the circular icon clip, hide it at zero and cap the visual count at 99+. Accessibility announces the full count.

## Announcement sync analysis

Under Course Announcements, compare metadata predictions with scheduled discussion checks. The first complete sample establishes a baseline. Keep per-course totals locally until reset or sign-out. A miss is a change the metadata strategy would have skipped on that check. Zero observed replies cannot establish reliability.

## 13. Searchable Lecture Transcripts ([`PlayerTranscriptPanel.kt`](../app/src/main/java/com/betterbgu/app/feature/player/PlayerTranscriptPanel.kt), [`TranscriptParser.kt`](../app/src/main/java/com/betterbgu/app/feature/player/TranscriptParser.kt), [`TranscriptLayoutRules.kt`](../app/src/main/java/com/betterbgu/app/feature/player/TranscriptLayoutRules.kt))

- **Adaptive non-occluding layouts:** Opening the transcript keeps the entire lecture video visible in every form factor via a single stable custom `Layout` (`TranscriptLayoutRules.computePaneBounds`) hosting a `TextureView` (`RESIZE_MODE_FIT`) video pane that never reparents across fullscreen, portrait, and landscape modes:
  - **Phone portrait (`BOTTOM_SHEET`):** Pinned `16:9` video at top, transcript sheet filling the remaining height below (`imePadding` + `navigationBarsPadding`).
  - **Phone / medium landscape (`COMPACT_SIDE_DRAWER`):** `60%` video beside a `40%` docked side drawer.
  - **Tablet `Expanded` (`≥ 840dp`, `EXPANDED_SIDE_PANEL`):** Dual-stream/split video beside a docked `360dp` side panel.
  - Entering PiP hides the transcript automatically; system Back or `Escape` closes the transcript before exiting the player.
- **Lazy, origin-scoped WebVTT loading:** Loads `.vtt` tracks only when the transcript is opened, caching raw VTT per track in `PlayerViewModel`. Offline `file://` tracks read directly from disk; remote tracks use the authenticated Moodle client strictly for same-origin Moodle URLs (`MoodleMobileClient.isSameMoodleOrigin`) and the cookie-less external client otherwise.
- **Hebrew/English search & study ergonomics:** Reuses `SpeakerLabels.filter` when *Hide speaker names* is enabled, merges choppy micro-cues while preserving exact seek timestamps, normalizes Hebrew niqqud and quote variants (`״`/`"`, `׳`/`'`), highlights matches inline via `BidiText(AnnotatedString)` + orange tick markers along the player scrubber bar, pauses live auto-follow on manual drag (`Sync` pill restores it), supports one-tap `[MM:SS] quote` copy, and binds `T` (toggle) and `Ctrl+F` (focus search) on hardware keyboards (ignoring single-key playback shortcuts while the search input is focused).

