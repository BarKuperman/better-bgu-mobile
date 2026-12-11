# Better BGU Mobile — Design System & Adaptive Layout Specification

Single source of truth for visual design tokens, Hebrew/English Bidi rules, interaction patterns, and responsive phone + tablet layouts across Better BGU Mobile.

---

## 1. Visual Tokens & Theme (`ui/theme/`)

### Color System ([`Color.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/Color.kt) & [`Theme.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/Theme.kt))
- **Brand palette** when Dynamic Color is off or unavailable
  - Primary actions and selection use green `#36680C` in light mode and lime `#BAFA72` in dark mode.
  - Tertiary emphasis uses `#AA3A0E` in light mode and `#FF986E` in dark mode.
  - Light mode pairs a `#F6F7F9` canvas with white cards. Regular dark pairs `#101113` with `#191A1D`.
- **Theme modes** include System, Light and Dark. Optional Pure Black AMOLED sets dark canvas and surface to `#000000`, cards to `#131415` and dividers to `#28292C`. Dynamic Color on Android 12+ keeps the user's system accents even with OLED enabled.
- **Surface Hierarchy (Material 3 Tonal Ladder):**
  - Page canvas: `background` / `surface`
  - Standard cards & panels: `surfaceContainerLow`
  - Nested cards / active sections / rail: `surfaceContainer`
  - Highlighted controls / placeholders / progress tracks: `surfaceContainerHighest`
  - Subtle hairline separators: `outlineVariant.copy(alpha = 0.5f)`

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

### Courses screen

The [interactive design](design-preview.html) shows the target navigation. Phase 1 retains the existing bottom bar and rail. Watchlist and refresh are in the top menu. Deadlines moves into that menu when the heading needs extra space. Search filters the selected course tab. Each row exposes pinning, color and course sync from its menu. Long press still opens the color picker.

The latest unfinished recording gets a locally drawn wave banner and a resume action. With multiple recordings, **All** opens the rest in a sheet. Unknown durations omit the progress track and countdown. With no unfinished recordings, the filters move up. Android Studio previews in `app/src/debug/java/com/betterbgu/app/feature/courses/CoursesPreview.kt` use sample data without Moodle access.

The course list uses local subject icons derived from common Hebrew and English title terms, with a layers icon for other titles. Icons are decorative. The Starred filter omits the repetitive star on each row. Other filters show stars on favorites, and pinned courses keep a separate pin marker.

## 2. Hebrew / English Bidi Rules ([`BidiText.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/BidiText.kt))

- The app chrome (`LocalLayoutDirection`) is intentionally locked to **`LayoutDirection.Ltr`** (English UI navigation, icons, and back gestures).
- **Mandatory Rule:** Every Moodle-sourced text field (course names, teachers, lecture titles, filenames, section headers, assignment titles, announcement/forum subjects & bodies) MUST render via `BidiText` (`TextDirection.Content` + `unicode-bidi` plaintext semantics) so Hebrew strings align naturally right-to-left without scrambling punctuation or mixed numbers (e.g., `"מבני נתונים (202.1.1031)"`).

---

## 3. Micro-Interactions & State Contracts

1. **Zero Initial Empty-State Flash (`isInitialLoading`):**
   - Every Room-backed `*UiState` MUST include `val isInitialLoading: Boolean = true` (set to `false` on the first real Room `combine` emission).
   - Screens MUST suppress empty-state placeholders and `"Not synced yet"` labels while `isInitialLoading == true`.
   - During a partial Deadlines refresh, keep cached items visible for unverified courses and report the incomplete refresh through the existing error message. Show the success count only after both lists cover every requested course.
2. **Upgraded Snackbars ([`AppSnackbarHost.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/AppSnackbarHost.kt)):**
   - Every `Scaffold` uses `AppSnackbarHost(snackbarHostState)` and `AppSnackbarEffect(...)` (composition-scoped coroutine so immediate state consumption never cancels the active snackbar).
   - New snackbars immediately replace active ones (never queue), support horizontal swipe-to-dismiss, auto-dismiss info messages in ~2.2s, and provide **1-tap Undo** (~4s) for reversible destructive/hiding actions (Mute Assignment, Watchlist Remove / Mark Watched).
3. **Explicit Sign-Out Confirmation & Cleanup Policy:**
   - The Settings sign-out dialog must disclose all removed local state (credentials/tokens/cookies, cached courses/grades/announcements/forums/deadlines/Zoom, watch progress/watchlist/colors/mutes, active downloads, and app-private offline videos, subtitles & course files — with live offline size / active download counts when present) and reassure users that files already exported to public `Movies/` or `Downloads/` are untouched.
   - Sign-out executes on an application-scoped coroutine (`SignOutCoordinator`) so leaving or rotating Settings never aborts cleanup, stopping all background workers before deleting files and clearing Room, and surfacing any failure via `AppSnackbarHost` while resetting the busy state.
   - Auth routing is driven solely by `AuthSessionController.sessionState` (`Loading` / `Unauthenticated` / `Authenticated`). Login form state has no sticky success flag, clears transient input on success, and is disposed per session via `AuthUiSessionViewModel` so sign-out or session invalidation always returns to an empty `LoginScreen` (with an expired-session banner when invalidated) and never flashes previous-account screens.
4. **Pull-to-Refresh & Stale Auto-Sync:**
   - Course sections silently refresh when opened if `lastSyncedAt` is older than 5 minutes (`CourseSectionSyncRules`), showing cached Room content immediately.

---

## 4. Adaptive Breakpoints (`WindowSizeClass`)

All layout adaptation is driven by **live window width** (`LocalWindowLayoutInfo` in [`AdaptiveLayout.kt`](../app/src/main/java/com/betterbgu/app/ui/theme/AdaptiveLayout.kt)), automatically responding to rotation, split-screen, foldables, and Samsung DeX:

| Class | Window Width | Top-Level Chrome | Layout Behavior |
| :--- | :--- | :--- | :--- |
| **`Compact`** | `< 600dp` | Bottom `NavigationBar` | Single-column lists, full-screen detail pushes, floating dual-stream video overlay |
| **`Medium`** | `600dp – 839dp` | Left `NavigationRail` (`80dp`) | 2-col grids (`Courses`, `Watchlist`, `Videos`, `Downloads`), **3×2** `CourseHub` tile grid, centered `760dp` reading/settings |
| **`Expanded`** | `≥ 840dp` | Left `NavigationRail` (`80dp`) | 2–3 col grids, **Persistent `CourseSidebar`**, **2-pane Master–Detail**, **Split-Screen Dual Video Player** |

### Per-Screen Adaptive Matrix

| Screen | `Compact (< 600dp)` | `Medium (600–839dp)` | `Expanded (≥ 840dp)` |
| :--- | :--- | :--- | :--- |
| **Courses** | 1-col list + Bottom bar | 2-col grid + `NavigationRail` | 2-col (`<1000dp`) / 3-col (`≥1000dp`) grid + `NavigationRail` |
| **Course Entry** | `CourseHub` (full-width `Course Page` card + 2×3 tiles) → `CourseSection` | `CourseHub` (full-width `Course Page` card + 3×2 tiles, centered) → `CourseSection` | **Direct to Course Workspace**: Persistent `CourseSidebar` + **`Course Page`** (skip hub hop) |
| **Course Page** | Full-width collapsible sections + `All` / `Notes & Pages` + Collapse All | Centered `860dp` collapsible sections | `CourseSidebar` (`260dp`) + centered `860dp` native Moodle homepage (`mod_page` reader at `760dp`) |
| **Course Videos** | 1-col list | 2-col grid | `CourseSidebar` (`260dp`) + 2-col (`<1100dp`) / 3-col (`≥1100dp`) grid |
| **Course Files / Grades** | Full-width 1-col | Centered `760dp` | `CourseSidebar` (`260dp`) + centered `760dp` content |
| **Course Assignments / Quizzes / Announcements / Single-Forum** | Full-screen list → push detail (Quiz Question Viewer full-screen) | Centered `760dp` list → push detail (`760dp` Question Viewer) | `CourseSidebar` (**auto-collapsed to `72dp` rail on `840–1099dp`**, full `260dp` on `≥1100dp`, toggleable) + **2-Pane `ListDetailPane`** (Question Viewer pushes full-width `760dp`) |
| **Global Deadlines / Notifications / Multi-Forum** | Full-screen list → push detail | Centered `760dp` list → push detail | **2-Pane `ListDetailPane`** (`360–400dp` list + live Assignment/Quiz/Thread detail pane right) |
| **Watchlist / Downloads** | 1-col list | 2-col grid | 2-col (`<1100dp`) / 3-col (`≥1100dp`) grid |
| **Settings / Storage Manager / API Logs** | Full-width 1-col | Centered `760dp` + `NavigationRail` | Centered `760dp` + `NavigationRail` |
| **Login** | Full-width form | Centered `460dp` elevated card | Centered `460dp` elevated card |
| **Video Player (Dual-Stream)** | Fullscreen + draggable floating PiP overlay | Split View available in landscape (`≥700dp`) | **Default Side-by-Side Split** (`68%` main / `32%` secondary, draggable `35–80%`, 1-tap toggle to Overlay) + hardware keyboard shortcuts |

### Minimum Pane Width Guardrails
- No content list or detail pane may ever be narrower than **`320dp`**.
- When inside a course on `840–1099dp` with a 2-pane section active, the `CourseSidebar` defaults to its slim **`72dp` icon rail** (user can expand/collapse via `«` / `»`), guaranteeing `340dp+` for the list and `420dp+` for the detail pane.

## 8. Motion & Navigation Transitions (`AppMotion`)
- **Opaque Canvas Rule (Zero White Flash):**
  - `res/values/themes.xml` (`#F6F7F9`) and `res/values-night/themes.xml` (`#101113`) match the default light and dark backgrounds for cold launches.
  - `Theme.kt` synchronizes `window.setBackgroundDrawable(ColorDrawable(colorScheme.background.toArgb()))` whenever Light, Dark, Dynamic Color, or AMOLED Dark (`#000000`) changes.
  - `MainActivity.kt` wraps `AppNavHost` inside an opaque `Surface(color = MaterialTheme.colorScheme.background)`.
- **Material 3 Shared Axis X Navigation (`AppMotion.kt`):**
  - Uses **fixed dp travel** (`32.dp` on `Medium`/`Expanded` tablets, `48.dp` on `Compact` phones) instead of large proportional screen-width slides, with `EmphasizedDecelerate` (`0.05, 0.7, 0.1, 1.0`) and `EmphasizedAccelerate` (`0.3, 0.0, 0.8, 0.15`).
  - Tablets avoid bezel-shrinking `scaleOut`/`scaleIn` on full-screen `NavHost` roots so sidebars and rails glide cleanly without edge gaps.
- **Persistent Shells & Crossfades:**
  - `Courses`, `Downloads`, and `Settings` share a single `Routes.MAIN_TABS` destination with a stationary `NavigationRail`/`NavigationBar` and `90ms` `Crossfade`.
  - Course sections switch in-place inside `CourseVideosScreen` (`90ms` `Crossfade`, with lazily scoped per-section ViewModels) so `CourseSidebar` stays completely stationary; `CourseSidebar` clips (`clipToBounds`) with a `requiredWidth(260.dp)` expanded container during its `180ms` collapse/expand width animation.
  - 2-pane `ListDetailPane` detail swaps use `AnimatedDetailPane` (`90ms` `Crossfade`) over an opaque `MaterialTheme.colorScheme.background` surface.
