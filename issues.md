# Backlog & Issues

Tracked improvements and feature requests to tackle next.

---

## 1. Video Watchlist (Replace Unwatched Video Counts)
- [ ] **Remove unwatched video counts** from the Course Hub `Videos` tile badge/subtitle (`CourseHubViewModel` / `CourseHubScreen`), since most lectures remain unwatched.
- [ ] **Add Watchlist support** for lectures (Room column/table + toggle action on lecture cards in `CourseVideosScreen`).
- [ ] **Show watchlist count** on the Course Hub `Videos` tile instead of unwatched count.
- [ ] **Add a global Watchlist screen** showing watchlisted videos across all courses (accessible from the Courses screen / main navigation).

---

## 2. Mute / Dismiss Specific Assignments (Overdue & Upcoming)
- [ ] **Allow muting specific assignments** (e.g., assignments that will never be submitted or stay permanently marked overdue), both from the assignment list/card menu and from `AssignmentDetailScreen`.
- [ ] **Hide muted assignments from Upcoming & Overdue views:**
  - Exclude from `Overdue` / `Due Soon` / `Upcoming` lists in `AcademicOverviewScreen` and course `CourseAssignmentsContent`.
  - Exclude from urgent deadline badges on `CoursesScreen` top bar and `CourseHubScreen` (Next Due banner & `Assignments` tile badge).
  - Exclude from local due-date reminders (`AssignmentReminderRules`).
- [ ] Provide a way to view and unmute muted assignments (e.g., a `Muted` filter chip or collapsible section in course Assignments).

---

## 3. Simplify Global Overview Screen on Courses Page (Deadlines Only)
- [ ] **Remove the `Grades` tab** from `AcademicOverviewScreen` (launched from the `CoursesScreen` top bar), turning it into a focused cross-course **Deadlines** screen.
- [ ] Keep per-course Grades inside `CourseHubScreen` → `Grades` (`CourseGradesContent`).

---

## 4. Custom Background Check Intervals & Night Quiet Hours (Announcements & Forums)
- [ ] **Custom interval control** for background announcement & forum checks in `SettingsScreen` / `SettingsRepository` — allow entering any custom time instead of being restricted to fixed presets (`30 min` / `1 hr` / `3 hr`).
- [ ] **More granular control** over background announcement checks vs. watched forum checks.
- [ ] **Mute at Night (Quiet Hours: 00:00 – 06:00):**
  - Add a toggle in Settings to mute background checks/notifications at night (`00:00` to `06:00` local time).
  - Skip or defer notifications/sync during the `00:00–06:00` window in `AnnouncementSyncWorker` (and `AssignmentReminderWorker`).

---

## 5. Custom Course Accent Color
- [ ] **Allow assigning a custom accent color per course** (persisted locally in Room on `CourseEntity`, e.g., `accentColorHex: String?`).
- [ ] Provide three ways to pick a color:
  - Curated Material color palette presets
  - Free-choice color picker (e.g., hue/saturation or RGB sliders)
  - Direct hex input (e.g., `#3F51B5`) + option to reset/clear back to default theme color.
- [ ] Apply the course accent color tastefully across course cards (`CoursesScreen`), `CourseHubScreen` (header/tiles/accents), and course badges in cross-course lists (Deadlines, Announcements, Watchlist).

---

## 6. Hide Stale Overdue Assignments (> 7 Days) from At-a-Glance
- [ ] In `CourseHubViewModel` (`CourseAtAGlanceCard` Next Due banner), **exclude assignments that are overdue by more than 7 days** (`nowMs - effectiveDueDateMs > 7 days`) so old/ignored assignments don't permanently occupy the at-a-glance card.
- [ ] Keep them visible inside the course's `Assignments` section (e.g., under `Overdue` / `All`) unless muted.

---

## 7. Auto-Refresh Course Sections on Open When Stale (> 5 Minutes)
- [ ] When opening any course section (`Videos`, `Files`, `Assignments`, `Grades`, `Announcements`, `Forums`), automatically trigger a background refresh if that section's `lastSyncedAtMs` is `0` or older than **5 minutes** (`nowMs - lastSyncedAtMs > 5 * 60 * 1000L`).
- [ ] Avoid duplicate/redundant refreshes on recomposition or rapid section switching (e.g., track per-section refresh attempt or rely on Room's `lastSyncedAtMs` once initial emission arrives).
- [ ] Show cached Room data immediately while the stale refresh runs silently in the background.
