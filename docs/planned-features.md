# Planned Features

Larger upcoming features planned for Better BGU Mobile.

---

## 1. Quizzes Overview & Details (Read-Only + Open in Moodle)
- [x] **Moodle 4.5 API + HTML Fallback:**
  - Fetch course quizzes via `mod_quiz_get_quizzes_by_courses` (supports single-course and cross-course batch fetch) with Moodle 4.5 Boost HTML fallback (`/course/view.php` `modtype_quiz` + `/mod/quiz/view.php?id=<cmid>`).
  - Fetch student attempt status, best grade & access rules via `mod_quiz_get_user_attempts`, `mod_quiz_get_user_best_grade`, and on-demand `mod_quiz_get_quiz_access_information`.
  - Strictly read-only native **Question Viewer** (`QuizAttemptQuestionsScreen`) for already **in-progress** (`mod_quiz_get_attempt_data`) and **finished reviewable** (`mod_quiz_get_attempt_review`, cached offline in Room v8) attempts — never starts quizzes, timers, or submissions.
- [x] **Deadline cache protection** for single-course and cross-course refreshes. Keep the previous snapshot when Moodle cannot confirm coverage.
- [x] **Quiz Details Screen (Read-Only):**
  - Display quiz title, course pill, intro/instructions (rendered natively via `HtmlBlocksRenderer` + attachments), open date (`timeopen`), close/due date (`timeclose`), time limit (`timelimit`), grading method & max grade, allowed attempts (`attempts`), access rules, and student attempt history/best grade.
  - Primary **"Open Quiz in Moodle"** / **"Continue in Moodle"** button launching the quiz directly in a Custom Tab, plus 1-tap **"Add to Calendar"** and per-quiz mute toggle with Undo.
- [x] **Course & Cross-Course Integration:**
  - Dedicated **`Quizzes`** section in `CourseSidebar`, `CourseHubScreen`, and `CourseSectionSwitcherSheet` (with 2-pane Master–Detail on Expanded tablets), native tap routing from **Course Page**, and full integration into global **Deadlines** (with type filter chips), batch `.ics` calendar export, and zero-network local due-date reminders.

---

## 2. Global Offline Search
- [ ] **Instant Local Room Search (0 Network Calls):**
  - Search across all locally cached entities in Room:
    - **Courses** (fullname, shortname, teachers)
    - **Lectures / Videos** (title, lecturer, group)
    - **Course Files & Links** (filename, module name, folder/section name)
    - **Assignments & Quizzes** (title, intro text, course name)
    - **Announcements** (subject, author, preview/body)
    - **Forum Discussions** (subject, author, forum name, preview/body)
- [ ] **Search UI & Navigation:**
  - Accessible directly from the `Courses` screen (dedicated search button or expanding the top search bar into Global Search).
  - Type filter chips (`All`, `Courses`, `Videos`, `Files`, `Assignments`, `Announcements`, `Forums`) + grouped results with course accent pills and highlighted match context.
  - 1-tap navigation straight to the matching Course Hub, Video Player, File open/sheet, Assignment Detail, Announcement Detail, or Forum Thread.

---

## 3. 1-Tap Add to Calendar
- [x] **Single Deadline Export:** Add an **"Add to Calendar"** action on `AssignmentDetailScreen` (and future Quiz Detail screen) that opens the device's calendar app (`Intent.ACTION_INSERT` on `CalendarContract.Events.CONTENT_URI`) pre-filled with the course name, assignment title, effective due date/time, and Moodle link.
- [x] **Batch Export Upcoming Deadlines:** Add a **"Export Upcoming to Calendar"** option on the global `Deadlines` screen generating a standard `.ics` file (shared via `FileProvider`) so all upcoming deadlines can be imported into Google Calendar / Outlook / Apple Calendar in one tap.

---

## 4. Picture-in-Picture (PiP) & Background Audio
- [x] **Picture-in-Picture (PiP) Mode:** Enable `android:supportsPictureInPicture="true"` on `PlayerActivity` with play/pause and seek `RemoteAction` controls so students can keep a lecture floating while browsing course PDFs/slides or switching apps.
- [ ] **Background Audio Playback:** Support continuing lecture audio with the screen locked via a Media3 `MediaSessionService` + lock-screen/notification playback controls (play/pause, ±10s, playback speed), with a toggle in Player / Settings.

---

## 5. Storage Manager (Per-Course Space Breakdown & Cleanup)
- [x] **Entry Point in Settings:** Add a **"Storage & Offline Data"** button in `SettingsScreen` opening a dedicated Storage Manager screen/menu.
- [x] **Per-Course Breakdown:** List every course currently occupying disk space with exact size (combining downloaded lecture videos, offline course files/PDFs, and cached attachments) plus total app offline usage.
- [x] **Cleanup Actions:**
  - Delete all offline files/videos for a **specific course** (with confirmation showing how much space will be freed).
  - **"Delete All"** button to clear offline downloads across all courses at once.
  - Optional quick action to delete downloaded videos already marked as watched.

---

## 6. Native Moodle Course Page (`Course Page` Section)
- [x] Dedicated **`Course Page`** section alongside all other course sections (default landing tab when opening a course on Expanded tablets, first item in `CourseSidebar`, and featured full-width card above the 2×3 / 3×2 tile grid in `CourseHubScreen` on phones & Medium tablets).
- [x] Renders the full original Moodle course homepage natively in Material 3 (Light/Dark/AMOLED + Hebrew Bidi) using the shared single `core_course_get_contents` call (+ Boost `/course/view.php` fallback) with zero extra API load: collapsible sections & nested Moodle 4.5 delegated subsections, 1-tap **Collapse all / Expand all**, search, **`All` / `Notes & Pages`** filter chips, inline section summaries & `mod_label` callouts (with native HTML table & divider rendering), offline-cached native `mod_page` reader, and native in-app tap actions for files, folders, assignments, forums, announcements, videos, and external links.

---

## 7. Tablet & Adaptive Layouts (`WindowSizeClass`)
- [x] **Design System (`docs/design.md`):** Create `docs/design.md` as part of planning this update (alongside interactive mockups) to lock in shared Material 3 tokens, Bidi/Hebrew rules, course accent rules, micro-states, and finalized phone + tablet `WindowSizeClass` layout specs.
- [x] **Phase 1 — Adaptive Shell, Grids & Readable Widths:**
  - Integrate Jetpack Compose `WindowSizeClass` (`Compact` < 600dp, `Medium` 600–839dp, `Expanded` ≥ 840dp) so layouts adapt cleanly across phones, tablets (portrait/landscape), foldables, and split-screen multitasking.
  - Swap bottom `NavigationBar` to a slim left `NavigationRail` on `Medium` and `Expanded` widths.
  - Use adaptive 2–3 column grids on `CoursesScreen`, `WatchlistScreen`, `CourseVideosScreen`, and a 3×2 tile grid on `CourseHubScreen` (`Medium`).
  - Cap reading/settings screens (`SettingsScreen`, `CourseGradesContent`, `AssignmentDetailScreen`, `AnnouncementDetailScreen`) at a centered `760dp` max width for comfortable line lengths.
- [x] **Phase 2 — Two-Pane Master–Detail & Persistent Course Sidebar:**
  - On `Expanded` screens inside a course, show a persistent left Course Sidebar (course accent header, grade pill, Next Due banner, and all 6 sections with live badges) beside the active section content on the right.
  - Add 2-pane List–Detail layouts for `Assignments`, `Deadlines`, `Announcements`, and `Forums` (list on the left, live detail/thread on the right).
- [x] **Phase 3 — Tablet Video Player Power Mode:**
  - Add a **Side-by-Side Split** layout option for dual-stream BGU recordings (e.g., 70% slides/board + 30% lecturer with a draggable divider instead of a floating overlay).
  - Add hardware keyboard shortcuts in `PlayerActivity` (`Space` play/pause, `←/→` seek, `[`/`]` speed, `C` captions, `F` fullscreen).

---

## 8. Native Course Zoom Links (`Zoom` Section)
- [x] Dedicated **`Zoom`** section in `CourseHubScreen` (balanced 4×2 phone grid), `CourseSidebar`, and `CourseSectionSwitcherSheet`, plus native tap routing from `mod_zoom` activities on **Course Page** (with in-place Back returning to Course Page and preserving scroll position).
- [x] Parses BGU Moodle's custom `/mod/zoom/view.php?id=<cmId>` Upcoming Meetings table (Hebrew/English `BidiText`, `Asia/Jerusalem` timestamps, live/starting-soon/today status pills, Meeting ID, 1-tap **Join** via native Zoom App Links, **Copy**, and **Add to Calendar**), cached offline in Room v9 (`zoom_meetings`).
- [x] Surfaces direct `zoom.us` `mod_url` course page links in a clearly separated and badged **"Direct Course Page Links"** section.

---

## 9. Background Grade Update Push Notifications
- [x] Pure-JVM `GradeDiffRules` engine with silent initial seeding (0 first-sync notification spam) that detects newly published grades, updated grade values, and newly added TA feedback on visible leaf grade items.
- [x] Independent **"Grade Update Alerts"** toggle, custom check interval (`IntervalSelectorBlock` + `CustomIntervalDialog`), and monitored course scope (`Starred` / `Pinned` / `In Progress`) in `SettingsScreen`, respecting **Mute at Night (00:00–06:00)** Quiet Hours and Akamai WAF rate-limit guards.
- [x] Dedicated `Grade Updates` notification channel (`better_bgu_grades`) with per-course single (`BigTextStyle`) and multi-item (`InboxStyle`) alerts that 1-tap deep-link directly to that course's **Grades** tab.

---

## 10. BGU Gezer / Meser Exam Grades, Scans & Selective Calendar Export
- [x] **Option A 4-Tab Shell (`MainTabNavigationRules`, `AppNavHost`):** Root navigation hosts **Courses · Deadlines · Exams · Saved**, with **Settings** moved to a standalone `Routes.SETTINGS` destination accessed from the `Courses` top-bar gear icon and the bottom of the tablet `NavigationRail`.
- [x] **Isolated Gezer Client & Pure-JVM Parser (`GezerClient`, `GezerExamsParsers`, `docs/gezer-api-and-html.md`):** Dedicated `PHPSESSID` cookie jar, `windows-1255` form encoding & HTML fallback decoding, AES-256-GCM encrypted BGU ID storage (with Settings **Set / Update / Clear** controls), and PII redaction in `LogRedactor`.
- [x] **Room v11 Offline Cache (`exam_records`, `MIGRATION_10_11`) & 2-Step Exam Scan PDFs (`GezerExamPdfManager`):** Caches current + all historical semesters offline, matches Moodle course accents/icons by 8-digit course number, downloads & validates `tiflink.php` → `exam.php` (`Application/PDF` + `%PDF-`) scans under privacy-safe filenames (no student ID), and integrates with Storage Manager and Sign-Out/Account-Switch cleanup.
- [x] **Selective Multi-Moed All-Day Calendar Export (`CalendarExportHelper`, `ExportExamsCalendarSheet`):** 1-tap single-exam calendar insert and batch `.ics` export (`VALUE=DATE` all-day events) with dynamic moed-type multi-select chips (`מועד א'`, `מועד ב'`, `מיוחד`, `בוחן 1`, `בוחן 2`, etc.).


