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
