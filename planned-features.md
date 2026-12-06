# Planned Features

Larger upcoming features planned for Better BGU Mobile.

---

## 1. Quizzes Overview & Details (Read-Only + Open in Moodle)
- [ ] **Moodle 4.5 API + HTML Fallback:**
  - Fetch course quizzes via `mod_quiz_get_quizzes_by_courses` (supports single-course and cross-course batch fetch) with Moodle 4.5 Boost HTML fallback (`/course/view.php` `modtype_quiz` + `/mod/quiz/view.php?id=<cmid>`).
  - Fetch student attempt status & grades via `mod_quiz_get_user_attempts` / `mod_quiz_get_user_best_grade`.
- [ ] **Quiz Details Screen (Read-Only):**
  - Display quiz title, course pill, intro/instructions (rendered natively via `HtmlBlocksRenderer`), open date (`timeopen`), close/due date (`timeclose`), time limit (`timelimit`), grading method & max grade, allowed attempts (`attempts`), and student attempt history/best grade.
  - Primary **"Open Quiz in Moodle"** button launching the quiz directly in a Custom Tab (taking/submitting the quiz stays in Moodle).
  - Support muting individual quizzes (same pattern as Assignments) so skipped/practice quizzes don't clutter deadlines.
- [ ] **Course & Cross-Course Integration:**
  - Surface quizzes inside each course (either alongside Assignments as **Tasks / Assignments & Quizzes** or as a dedicated section/filter) and include upcoming quiz close times in the global **Deadlines** screen and local due-date reminders.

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
