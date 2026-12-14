# Better BGU Mobile redesign implementation plan

[Interactive reference](design-preview.html) · [Current design rules](design.md) · [Product backlog](../planned-features.md)

Build the design in native Jetpack Compose. The HTML is a visual and interaction reference with example data. Use the existing repositories, Room flows, navigation host and Android actions. No schema change, Moodle endpoint, new image service or player rewrite is needed.

## Proposed release decisions

- Preserve System, Light, Dark, the OLED option and Material You. Preserve saved preferences and current defaults. OLED uses true black whenever dark mode and the OLED option are both active. Lime is the proposed brand accent when dynamic color is off.
- Use Courses, Deadlines, Saved and Settings in that order on both the bottom bar and rail. The bell opens the existing announcements and watched forums inbox. Search stays scoped to courses. Global offline search remains a separate feature.
- Saved opens on Watchlist initially and restores the last selected section during navigation. Downloads keeps Videos and Files, which the prototype simplifies. A bookmark alone never implies offline availability.
- Keep the current assignment selection rules for the hub and label the shortcut **Next assignment**. Quizzes keep their own tile and appear alongside assignments in Deadlines. Including quizzes in the shortcut would require a new priority rule and typed navigation in both the hub and sidebar.
- Keep the day filter local to the deadline list. The app-wide urgency count and calendar export must not silently change when someone selects a date.

## 1. Theme and shared components

**First review build** — Render the new style on Courses with a real lecture, a mixed Hebrew and English course list and the existing navigation. Review OLED and light screenshots before applying the components more broadly.

- [x] Define paired roles in `ui/theme/Color.kt` and resolve them in `Theme.kt`. Retain a separate regular dark palette and opaque launch and transition backgrounds. Keep the player’s forced dark appearance.

| Role | OLED | Light |
| --- | --- | --- |
| Canvas | `#000000` | `#F6F7F9` |
| Card | `#131415` | `#FFFFFF` |
| Divider | `#28292C` | `#E0E2E7` |
| Main text | `#F5F6F7` | `#151719` |
| Secondary text | `#A3A5AC` | `#5F626B` |
| Selected or primary action | `#BAFA72` | `#36680C` |
| Text on primary | `#132401` | `#FFFFFF` |
| Urgent time | `#FF986E` | `#AA3A0E` |

- [x] Fix `rememberCourseAccent` in `CourseAccentColors.kt` to use the app’s resolved theme. Preserve stored hex values and derive readable foregrounds against the actual surfaces. Assign uncolored courses a stable palette fallback by course ID without writing it to Room. Reset returns to the fallback.
- [x] Define a 32sp screen title, 20sp section heading, 16sp row title and 13–14sp supporting text. Start with 16–20dp page gutters, 18dp cards, 22dp banners and touch targets of at least 48dp. Allow content to grow under font scaling.
- [x] Build shared row, icon container, tab indicator and badge components. Draw the wave locally with a cached Compose path. Use a layered vector for the generic course icon. Keep text clear of the drawing. Use existing thumbnails where useful and a neutral course icon when subject data is unavailable.
- [x] In `CoursesScreen.kt`, feature the first item from `observeContinueWatching()` and expose the rest through a compact list or sheet. The existing query returns up to eight. Hide the module when empty, handle unknown duration, and retain dual-stream playback. Move pin, course color and per-course refresh into a visible overflow menu. Keep the user's default course filter, search, pull to refresh and sync feedback.

**Check** — Force light mode on a dark device and vice versa. Exercise black, white and saturated course accents. Check loading, empty, offline, partially watched and long-title cases. Verify that all existing destinations remain reachable during this phase.

## 2. Navigation and Saved

- [x] In `ui/navigation/AppNavHost.kt`, keep the stationary `MAIN_TABS` scaffold and crossfade. Move the overview and watchlist content into the shell, replacing the old Courses shortcuts in the same change. Remove redundant pushed destinations once callers are migrated. Keep notification deep links and detail routes intact.
- [x] Save tab selection, list positions, filters and selected detail keys across tab switches and rotation. Use stable tab keys and a saveable state holder around tab content. Back closes search or sheets first, then returns from details to their source. From another root tab, Back returns to Courses before exiting.
- [x] Move urgency counting out of the Courses-only UI into shared, unfiltered logic over cached assignments and quizzes (`DeadlineUrgencyRules`). Preserve existing mute and urgency semantics. Do not create a sync-capable screen ViewModel just to draw a badge.
- [x] Add a Saved host (`SavedScreen.kt`) with one title, tab row and snackbar host. Extract content from `WatchlistScreen` and `DownloadsScreen` and retain their separate ViewModels. Keep course filters, mark watched, removal with Undo, queue progress, retry, metered prompts, export, deletion and offline file actions. Show Videos and Files as a secondary filter only within Downloads.

**Check** — A bookmarked lecture can be removed without deleting a download. An offline file remains accessible in airplane mode. Switch tabs during a download and return to its progress. Open notification links from cold and warm launches and verify Back.

## 3. Course hub and tablet workspace

- [x] Update `CourseHubScreen.kt`, `CourseSidebar.kt` and the section switcher together. Share course identity, accent and next-assignment presentation. Draw the layered course cover locally with cached Compose paths. Keep the Moodle link, refresh and color picker accessible (overall course grade intentionally omitted per BGU Moodle feedback; individual graded items remain under Grades). Preserve the seven-day overdue cutoff and muted-item exclusions in `CourseHubRules`.
- [x] Give Course page a full-width row, then show Videos, Files, Assignments, Quizzes, Grades, Announcements, Forums and Zoom. Use existing tile metadata. Keep the Videos watchlist count, unread count, urgent labels and Zoom live state meaningful. Avoid hard-coded counts and fixed-height clipping.
- [x] Keep compact two-column and medium three-column layouts. At 840dp and above, open Course page directly with the persistent sidebar. Preserve lazy section ViewModels, in-place jumps, scroll restoration and orientation-aware Back in `CourseVideosScreen`. Retain the slim sidebar on constrained two-pane layouts and enforce the 320dp minimum pane width guardrail (`AdaptiveLayoutRules.canFitTwoPanes`).

**Check** — Open every section. Rotate after entering a course from both widths. Check Course page → activity → Back, and ensure opening a course does not trigger a refresh of every section.

## 4. Deadlines and detail views

- [x] Add pure Kotlin calendar grouping rules under `feature/overview` (`DeadlineCalendarRules`). Use assignment effective due dates and quiz closing times from `DeadlineItemUi`, calculated in `Asia/Jerusalem`. Inject time for tests and refresh the visible date on resume and across midnight.
- [x] Default to the full agenda. Preserve Overdue, No due date and collapsible Completed groups. Group dated open work by day and sort by time. Keep the current type and active-course filters. Week arrows move the strip, a date filters the list, and **All dates** restores it. Derive dots from the filtered, unmuted data locally.
- [x] Keep the date selection separate from `exportUpcomingToCalendar`. Label the action **Export all upcoming** and retain existing course and type filtering. Preserve mute with Undo, refresh status, extensions and calendar actions.
- [x] Use the existing push routes on phones and `ListDetailPane` on expanded layouts. Size panes from actual space after the rail. Clear an invalid selection after filtering or muting. Keep instructions, files, submissions, feedback, quiz history and review access. Quiz attempts and submissions stay in Moodle.

**Check** — Test extensions crossing midnight, daylight saving changes, month and year boundaries, equal timestamps, missing dates, hidden items, completed work and identical numeric assignment and quiz IDs. Verify navigation, badges and export after changing filters.

## 5. Finish the app and verify the release

- [x] Apply the same typography, spacing, icons and surface roles to videos, files, course pages, grades, updates, forums, Zoom, settings, storage and login. Replace hard-coded light file badges. Preserve player controls, PiP, captions, keyboard shortcuts and dual-stream behavior.
- [x] Use `BidiText` for all Moodle strings, including Watchlist course filters, and `HtmlBlocksRenderer` for rich content. Keep chrome LTR. Test mixed scripts, punctuation, long filenames, TalkBack labels and large fonts. Never communicate urgency by color alone.
- [x] Preserve initial loading guards, cached content during refresh, `AppSnackbarEffect`, system bar insets and consumed pane padding. Check Undo above the Samsung taskbar and keyboard. Keep refresh pacing, cooldown behavior and lazy loading unchanged.
- [x] Add JUnit coverage for palette resolution, fallback course colors, tab and Back behavior, urgency counts, calendar grouping, Continue Watching dismissal, and selection invalidation. Extend the existing adaptive and hub tests. Run `./gradlew testDebugUnitTest assembleDebug --console=plain` before each commit or push. Require zero Kotlin compiler warnings.
- [ ] Compare on-device screenshots at 360–412dp, 600dp, 840dp and 1100dp or wider, including split-screen and rotation, across OLED, regular dark, light, dynamic color, and upgrade with existing saved data.

Each phase should leave a usable debug build. Keep theme and layout changes separate from data-layer work so a visual regression can be reverted without touching user data.
