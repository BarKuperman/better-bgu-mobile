# Backlog & Issues

Tracked improvements and feature requests to tackle next.

## Deadline sync reliability
- [x] Protect cached assignments, quizzes, mute settings and reminder history from incomplete Moodle responses. Skip unverified courses, preserve their last sync times and report a partial refresh. Confirmed empty results still clear stale deadlines.

## Sign-out & offline storage cleanup
- [x] State full sign-out consequences in Settings confirmation dialog (credentials, cookies, cached data, watch progress/watchlist/colors/mutes, active downloads, and app-private offline videos/files; exported Movies/Downloads copies kept untouched). Stop all background workers and active downloads before strict disk cleanup, clear all Room tables atomically, and run sign-out on an application-scoped coroutine so leaving Settings cannot abort cleanup mid-flight.

## Auth session routing & login lifecycle
- [x] Make `AuthSessionController.sessionState` the single source of truth for auth routing, remove the sticky `loginSucceeded` flag from `LoginViewModel`, clear transient input and dispose `LoginViewModel` on success via per-session `ViewModelStore`s (`AuthUiSessionViewModel`), dispose signed-in ViewModels on sign-out/invalidation, and keep expired sessions on `LoginScreen` across rotation and reopen until a fresh sign-in succeeds.

## Non-destructive password updates & account-switch isolation
- [x] Add an in-place **Update Password** dialog in Settings (`SettingsScreen` / `MoodleAuthManager.updatePassword`) that verifies new credentials in an isolated temporary `MoodleCookieJar` so failed attempts never disturb the active session and successful updates preserve all Room data, offline downloads, watch progress, and custom colors while clearing stale REST tokens.
- [x] Preserve `lastAuthenticatedUsername` across re-auth invalidations (`CredentialStore.clearCredentialsForReauth`), clear in-memory `MoodleMobileClient` token/userId caches on invalidation and fresh login, trigger race-safe session invalidation when `/login/token.php` returns `invalidlogin`, pre-fill the previous username on expired-session `LoginScreen` with a cross-account warning banner, and strictly wipe prior local data (`SignOutCoordinator.clearLocalAccountData`) before committing a verified login for a different account.

## Offline lecture download validation
- [x] Enforce streaming-only for HLS `.m3u8` sources in offline MP4 downloads, reject playlist and HTML/XML payloads before modifying or finalizing files, strictly validate HTTP `206` `Content-Range` start/end/total and received byte counts, keep valid short/interrupted ranges resumable in `.part`, and never mark incomplete files completed.

## Background alert schedule reconciliation
- [x] Reconcile unique periodic WorkManager jobs (announcements, watched forums, grades, and local deadline reminders) once per authenticated session via application-scoped `AlertScheduleReconciler` on startup and post-login, respecting persisted enabled flags, watched-forum scope, custom intervals, and quiet hours without rescheduling on recomposition.

## Transactional course page & grades refreshes
- [x] Validate course contents and grade item responses before DB writes, execute all Course Page/Files and Course Grades deletes, upserts, summary updates, and sync timestamps inside single Room transactions (`CoursePageRefreshWriter`, `CourseGradesRefreshWriter`), and delete stale `CourseGradeSummaryEntity` rows when a course total is no longer present.

## Security & privacy hardening
- [x] **Prevent `wstoken` exfiltration via pluginfile URLs:** Enforce strict same-origin (`scheme`, `host`, `port`, no embedded userinfo) and path-segment validation in `MoodleMobileClient.toWebservicePluginFileUrl`, `authenticatePluginFileUrl`, `fetchAuthenticatedTextFile`, and `AppContainer.imageHttpClient` so external or downgraded `/webservice/pluginfile.php` URLs never receive `wstoken` or trigger Moodle session recovery.
- [x] **Encrypt persisted session cookies & harden TLS/redirects:** Encrypt Moodle (`MoodleSession`) and Gezer (`PHPSESSID`) cookies at rest with Android Keystore AES-256-GCM (`AndroidKeystoreCrypto` / `EncryptedCookiePersistence`) with automatic legacy plaintext migration, fail-closed corruption handling, and synchronous `.commit()` cleanup; add `network_security_config.xml` (`cleartextTrafficPermitted="false"`) + `android:usesCleartextTraffic="false"`; disable cross-scheme redirects (`followSslRedirects(false)`) on both Moodle and Gezer HTTP clients; enforce same-origin validation in `GezerClient.resolveRelativeUrl`.
- [x] **URI scheme allowlist on external link launchers & HTML anchors:** Centralize external link opening through `ExternalUrlPolicy` / `ExternalLinkOpener` (`WEB_ONLY`, `WEB_OR_CONTACT` blocking USSD `*`/`#` in `tel:`, `ZOOM_MEETING`) across all 5 launchers (`AnnouncementDetailScreen`, `CoursePageContent`, `CourseZoomContent`, `CourseFilesTabContent`, `CourseVideosScreen`), and downgrade disallowed HTML `<a href>` schemes to plain text in `MoodleAnnouncementParsers`.
- [x] **Harden `LogRedactor` & diagnostic clipboard privacy:** Expand `LogRedactor` to redact suffixed `MoodleSession*` / `MOODLEID1_*` / `bm_sz` cookies, `Authorization` headers, escaped JSON strings, student PII fields (`username`, `userid`, `fullname`, `firstname`, `lastname`, `idnumber`, `email`, `userpictureurl`), and bare email addresses; re-redact diagnostic exports on copy and tag clipboard entries with `ClipDescription.EXTRA_IS_SENSITIVE = true`.
- [x] **Isolate external Coil images & fix `thumbnail_cache` cleanup:** Route non-Moodle images loaded by Coil through a cookie-less `OkHttpClient` (`ScopedImageCallFactory` / `AppContainer.imageCallFactory`) so external image hosts can never read or persist tracking cookies in `MoodleCookieJar`; update `AppStorageManager` to measure and clear Coil's actual `filesDir/thumbnail_cache` directory (plus legacy `cacheDir/image_cache`).

---

## 1. Video Watchlist (Replace Unwatched Video Counts)
- [x] **Remove unwatched video counts** from the Course Hub `Videos` tile badge/subtitle (`CourseHubViewModel` / `CourseHubScreen`), since most lectures remain unwatched.
- [x] **Add Watchlist support** for lectures (Room column/table + toggle action on lecture cards in `CourseVideosScreen`).
- [x] **Show watchlist count** on the Course Hub `Videos` tile instead of unwatched count.
- [x] **Add a global Watchlist screen** showing watchlisted videos across all courses (accessible from the Courses screen / main navigation).

---

## 2. Mute / Dismiss Specific Assignments (Overdue & Upcoming)
- [x] **Allow muting specific assignments** (e.g., assignments that will never be submitted or stay permanently marked overdue), both from the assignment list/card menu and from `AssignmentDetailScreen`.
- [x] **Hide muted assignments from Upcoming & Overdue views:**
  - Exclude from `Overdue` / `Due Soon` / `Upcoming` lists in `AcademicOverviewScreen` and course `CourseAssignmentsContent`.
  - Exclude from urgent deadline badges on `CoursesScreen` top bar and `CourseHubScreen` (Next Due banner & `Assignments` tile badge).
  - Exclude from local due-date reminders (`AssignmentReminderRules`).
- [x] Provide a way to view and unmute muted assignments (e.g., a `Muted` filter chip or collapsible section in course Assignments).

---

## 3. Simplify Global Overview Screen on Courses Page (Deadlines Only)
- [x] **Remove the `Grades` tab** from `AcademicOverviewScreen` (launched from the `CoursesScreen` top bar), turning it into a focused cross-course **Deadlines** screen.
- [x] Keep per-course Grades inside `CourseHubScreen` → `Grades` (`CourseGradesContent`).

---

## 4. Custom Background Check Intervals & Night Quiet Hours (Announcements & Forums)
- [x] **Custom interval control** for background announcement & forum checks in `SettingsScreen` / `SettingsRepository` — allow entering any custom time instead of being restricted to fixed presets (`30 min` / `1 hr` / `3 hr`).
- [x] **More granular control** over background announcement checks vs. watched forum checks.
- [x] **Mute at Night (Quiet Hours: 00:00 – 06:00):**
  - Add a toggle in Settings to mute background checks/notifications at night (`00:00` to `06:00` local time).
  - Skip or defer notifications/sync during the `00:00–06:00` window in `AnnouncementSyncWorker` (and `AssignmentReminderWorker`).

---

## 5. Custom Course Accent Color
- [x] **Allow assigning a custom accent color per course** (persisted locally in Room on `CourseEntity`, e.g., `accentColorHex: String?`).
- [x] Provide three ways to pick a color:
  - Curated Material color palette presets
  - Free-choice color picker (e.g., hue/saturation or RGB sliders)
  - Direct hex input (e.g., `#3F51B5`) + option to reset/clear back to default theme color.
- [x] Apply the course accent color tastefully across course cards (`CoursesScreen`), `CourseHubScreen` (header/tiles/accents), and course badges in cross-course lists (Deadlines, Announcements, Watchlist).

---

## 6. Hide Stale Overdue Assignments (> 7 Days) from At-a-Glance
- [x] In `CourseHubViewModel` (`CourseAtAGlanceCard` Next Due banner), **exclude assignments that are overdue by more than 7 days** (`nowMs - effectiveDueDateMs > 7 days`) so old/ignored assignments don't permanently occupy the at-a-glance card.
- [x] Keep them visible inside the course's `Assignments` section (e.g., under `Overdue` / `All`) unless muted.

---

## 7. Auto-Refresh Course Sections on Open When Stale (> 5 Minutes)
- [x] When opening any course section (`Videos`, `Files`, `Assignments`, `Grades`, `Announcements`, `Forums`), automatically trigger a background refresh if that section's `lastSyncedAtMs` is `0` or older than **5 minutes** (`nowMs - lastSyncedAtMs > 5 * 60 * 1000L`).
- [x] Avoid duplicate/redundant refreshes on recomposition or rapid section switching (e.g., track per-section refresh attempt or rely on Room's `lastSyncedAtMs` once initial emission arrives).
- [x] Show cached Room data immediately while the stale refresh runs silently in the background.

---

## 8. Fix "Custom" Interval Chip Wrapping to 2 Rows in Settings
- [x] In `SettingsScreen.kt` (`IntervalSelectorBlock`), the `"Custom"` chip label wraps/overflows onto 2 rows next to the 4 preset chips (`15m`, `30m`, `1h`, `3h`) on narrower phone widths.
- [x] Switch the interval chip row to a horizontal scrollable row (`horizontalScroll`) or `FlowRow` with `maxLines = 1, softWrap = false` so `"Custom"` stays cleanly on a single line.

---

## 9. Fix Split-Second "No Forums" Empty-State Flash Before Cache Loads
- [x] **Bug:** When opening a course's `Forums` section, the "No forums / Load forums from Moodle" empty-state screen flashes for a split second before Room emits the cached forums.
- [x] **Cause:** `CourseForumsViewModel.uiState` starts with `initialValue = CourseForumsUiState()` (`forums = emptyList()`, `hasSyncedBefore = false`, `isRefreshing = false`), rendering the empty state before the first Room `Flow` emission arrives.
- [x] **Fix:** Add an `isInitialLoading: Boolean = true` flag to `CourseForumsUiState` (set to `false` once the first Room emission arrives) so empty states are suppressed until initial cache read completes. Check other course sections (`Files`, `Assignments`, `Grades`, `Videos`, `Announcements`) for the same initial-frame flash and guard them consistently.

---

## 10. Snackbars / Toasts Obscured Under One UI Bottom Bar on Tablet (Galaxy Tab S9 FE+)
- [x] **Bug:** On Samsung Galaxy Tab S9 FE+ (One UI taskbar / bottom navigation bar), snackbars/toasts render underneath the One UI bottom bar, making them hard to see and impossible to tap or swipe away (e.g., `"Undo"` actions or swipe-to-dismiss).
- [x] **Likely Cause:** Edge-to-edge `AppSnackbarHost` (and nested `Scaffold`s inside `MAIN_TABS` / `CourseVideosScreen`) does not consistently apply bottom `navigationBarsPadding()` / `tappableElement` / `imePadding()` insets above the One UI taskbar when no bottom `NavigationBar` is present (tablet `NavigationRail` / `CourseSidebar` layouts).
- [x] **Fix:** Ensure `AppSnackbarHost` (and/or host `Scaffold`s across tablet and phone layouts) applies proper bottom system bar / taskbar / IME insets (without double-padding when a phone bottom `NavigationBar` is shown) so snackbars always float cleanly above the One UI bottom bar and remain fully visible and interactive.

