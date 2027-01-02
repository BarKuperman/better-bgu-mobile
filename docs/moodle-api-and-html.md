# BGU Moodle 4.5 API & HTML Formatting Reference

This document describes the Moodle Mobile REST APIs, Moodle AJAX endpoints, Boost HTML fallback structures, and BGU-custom endpoints used by **Better BGU Mobile**.

All standard Moodle schemas and templates in this reference are verified against upstream `moodle/moodle` on branch **`MOODLE_405_STABLE`**, matching BGU Moodle's installed version.

---

## 1. Server Overview & Version Detection

| Property | Value |
| :--- | :--- |
| Base URL | `https://moodle.bgu.ac.il/moodle` |
| Installed Moodle Version | **Moodle 4.5.15+** (4.5 LTS) |
| Upstream Reference Branch | `moodle/moodle` → `MOODLE_405_STABLE` |
| Theme | `theme_bguacademi` (Boost-derived, RTL/Hebrew + English) |
| Mobile Web Services | Enabled (`enablemobilewebservice = 1`, `typeoflogin = 1`) |

### How to re-check BGU Moodle's version
1. **Unauthenticated (fastest):** Fetch `https://moodle.bgu.ac.il/moodle/UPGRADING.md` — the first `## <version>` heading shows the installed Moodle 4.5+ release.  
   *(Note: BGU strips version fields from `tool_mobile_get_public_config`, returning `release: null, version: null`.)*
2. **Authenticated (exact build string & numeric version):** Call `webservice/rest/server.php?wstoken=<TOKEN>&wsfunction=core_webservice_get_site_info&moodlewsrestformat=json`.

---

## 2. Authentication Architecture

Better BGU Mobile uses a **dual-track** authentication strategy:

1. **Moodle Mobile REST (`wstoken`)** — Primary path for forums, announcements, course files/folders/links, and authenticated file downloads. Implemented in `MoodleMobileClient.kt`.
2. **Web Session (`MoodleSession` cookie + CSRF `sesskey`)** — Used for enrolled courses AJAX (`block_mycourses`), BGU custom video pages (`blocks/video/*`), and transparent HTML fallbacks if Mobile REST fails. Implemented in `MoodleAuthManager.kt`.

### 2.1 Mobile REST Token (`POST /login/token.php`)
Upstream reference: `login/token.php`

- **Form body (`application/x-www-form-urlencoded`):**
  - `username`
  - `password`
  - `service=moodle_mobile_app`
- **Success response (`200 OK`, JSON):**
  ```json
  {
    "token": "<32-char hex token>",
    "privatetoken": "<nullable private token>"
  }
  ```
- **Error response (`200 OK`, JSON):**
  ```json
  {
    "error": "Invalid login, please try again",
    "errorcode": "invalidlogin"
  }
  ```

### 2.2 REST Error Envelope (`POST /webservice/rest/server.php`)
Upstream references: `webservice/rest/locallib.php`, `webservice/lib.php`

Moodle REST calls always send `wstoken`, `wsfunction`, `moodlewsrestformat=json`, plus function-specific parameters via `POST` form body. Errors return **`HTTP 200 OK`** with a JSON object:

```json
{
  "exception": "webservice_access_exception",
  "errorcode": "accessexception",
  "message": "Invalid token - token expired - check validuntil time for the token"
}
```

- **Token-expiry error codes:** `invalidtoken`, `accessexception`, `wsaccessuserdeleted`, `wsaccessusersuspended`.
- `MoodleMobileClient` clears the cached token and performs a single-flight re-acquisition once on token errors.

### 2.3 Web Session Login (`/login/index.php`)
Upstream reference: `lib/templates/loginform.mustache`

1. `GET /login/index.php` → extract CSRF token from `form#login input[name="logintoken"]`.
2. `POST /login/index.php` with `anchor=""`, `logintoken`, `username`, `password`.
3. Login errors appear in `#loginerrormessage` (or `.loginerrors .alert`, `.alert.alert-danger`).
4. Extract CSRF `sesskey` from inline `M.cfg = {..., "sesskey": "..."}` (fallback: `a[href*="sesskey="]`).
5. **Session expiration / guest mode detection** (`MoodleParsers.isGuestOrLoginPage`):
   - Redirect to `/login/index.php`, presence of `form#login input[name="logintoken"]`, login prompt link without `a[href*="logout.php"]`, or BGU's `/local/mydashboard` without a logout link.

### 2.4 File & Image Downloads (`pluginfile.php` vs `webservice/pluginfile.php`)
Upstream references: `files/classes/external/stored_file_exporter.php`, `lib/external/classes/util.php`

Moodle returns **two different URL patterns** across its own REST endpoints:

| Source Endpoint | Exporter Used | URL Pattern |
| :--- | :--- | :--- |
| `core_course_get_contents` | `*_export_contents` | `.../webservice/pluginfile.php/<ctx>/<comp>/<area>/...` |
| `mod_forum_get_forum_discussions` | `external_util::get_area_files` | `.../webservice/pluginfile.php/<ctx>/mod_forum/attachment/...` (key: `fileurl`) |
| `mod_forum_get_discussion_posts` | `stored_file_exporter` | `.../pluginfile.php/<ctx>/mod_forum/attachment/...?forcedownload=1` (key: `url`) |

**Client normalization & security rules (`MoodleMobileClient`, `AttachmentOpener`, `CourseFileManager`, `AppContainer.imageCallFactory`):**
1. **Strict same-origin validation (`MoodleMobileClient.isSameMoodleOrigin`):** Only URLs matching the configured Moodle server's exact `scheme` (`https`), `host` (`moodle.bgu.ac.il`), and `port` (with no embedded userinfo) AND having `/pluginfile.php` or `/webservice/pluginfile.php` as an actual URL path segment (never in query parameters) are rewritten or given `?token=<wstoken>`. External hosts, lookalike domains, and `http://` downgrades are never given `wstoken`.
2. Any verified `/pluginfile.php/` URL on `moodle.bgu.ac.il` is normalized to `/webservice/pluginfile.php/` and authenticated with `?token=<wstoken>` (preserving existing query parameters).
3. If token download fails, retry once with a refreshed `wstoken`, then fall back to cookie-authenticated `/pluginfile.php/` (stripping `token=`) after `authManager.ensureSession()`.
4. **Cookie-less external images (`ScopedImageCallFactory`):** Coil routes Moodle-origin image URLs through `imageHttpClient` (cookies + `wstoken` + silent re-login retry) and routes all external image URLs through `externalImageHttpClient` (`CookieJar.NO_COOKIES`) so third-party image hosts embedded in forum posts or course pages can never read or persist tracking cookies in `MoodleCookieJar`.
5. **TLS, redirects & encrypted cookies:** Cleartext HTTP is disabled across all API levels via `res/xml/network_security_config.xml` and `android:usesCleartextTraffic="false"`, `MoodleHttpClient` sets `followSslRedirects(false)`, and `SharedPrefsCookiePersistence` encrypts persisted session cookies at rest via Android Keystore AES-256-GCM (`AndroidKeystoreCrypto` / `EncryptedCookiePersistence`).
6. **Response guards:**
   - Reject `Content-Type: text/html` when redirected to a login page (`isGuestOrLoginPage`), or when downloading a non-HTML file from `pluginfile.php`. Legitimate `.html`/`.htm` course files are allowed if not a login redirect.
   - Reject `Content-Type: application/json` containing `"errorcode"` or `"exception"` (unless downloading a valid `.json`/`.ipynb` file).
   - Stream to a `.part` temp file and atomically rename on completion so failed transfers never poison caches.

---

## 3. Standard Moodle 4.5 Mobile REST APIs

All functions below are invoked via `POST /webservice/rest/server.php`.

### 3.1 `mod_forum_get_forums_by_courses`
Upstream reference: `mod/forum/externallib.php`

- **Parameters:** `courseids[0]=<id>`, `courseids[1]=<id>`, ... (batch-fetches all forums across multiple courses in 1 request).
- **Response:** JSON array of forum objects:
  ```json
  [
    {
      "id": 501,
      "course": 68800,
      "type": "news",
      "name": "הודעות",
      "intro": "<p>Course announcements</p>",
      "cmid": 9001,
      "numdiscussions": 12,
      "timemodified": 1763200000,
      "cancreatediscussions": false,
      "istracked": true,
      "unreadpostscount": 2
    }
  ]
  ```
- **Important behavioral notes from Moodle source:**
  - `type == "news"` identifies the course **Announcements** forum; all other types (`general`, `qanda`, `single`, `eachuser`, `blog`) are course **Forums**.
  - `numdiscussions` is computed **live** (`forum_count_discussions`), so a new topic immediately increments it.
  - `timemodified` comes from the `forum` table and **only updates when forum settings/intro are edited** — it does **not** change when replies or discussions are posted. Therefore:
    - `NEW_TOPICS` watchers can detect new topics from `numdiscussions` in this single batch call (0 extra requests while idle).
    - `TOPICS_AND_REPLIES` and watched threads must call `mod_forum_get_forum_discussions` to diff per-discussion `numreplies` / `timemodified`.

### 3.2 `mod_forum_get_forum_discussions`
Upstream references: `mod/forum/externallib.php`, `mod/forum/classes/local/vaults/discussion_list.php`

- **Parameters:**
  - `forumid` (forum instance ID, **not** `cmid`)
  - `sortorder=1` (`SORTORDER_LASTPOST_DESC = 1`; other values: `2` = lastpost ASC, `3` = created DESC, `4` = created ASC, `5` = replies DESC, `6` = replies ASC)
  - `page` (0-indexed)
  - `perpage` (e.g., `25`)
- **Response:**
  ```json
  {
    "discussions": [
      {
        "id": 12001,
        "discussion": 7001,
        "name": "Discussion title",
        "subject": "Post subject",
        "message": "<p>Formatted HTML body with webservice/pluginfile.php images</p>",
        "created": 1763200000,
        "modified": 1763200000,
        "timemodified": 1763286400,
        "numreplies": 3,
        "numunread": 1,
        "pinned": true,
        "locked": false,
        "userfullname": "Prof. Example",
        "userpictureurl": "https://moodle.bgu.ac.il/moodle/...",
        "attachments": [
          {
            "filename": "hw1.pdf",
            "filesize": 102400,
            "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/...",
            "mimetype": "application/pdf"
          }
        ]
      }
    ],
    "warnings": []
  }
  ```
- **Important caveats:**
  - `discussion` is the discussion ID (`discuss.php?d=<discussion>`), whereas `id` is the first post's ID.
  - `created` is the starter post creation timestamp; `timemodified` is the **discussion** modification timestamp (updated on every reply).
  - `userfullname` and `userpictureurl` can be **`null`** if `forum_is_author_hidden` is true.
  - In **Q&A** or group-restricted forums, Moodle skips discussions the user cannot view and appends entries to `warnings[]`. Pagination `hasMore` therefore checks `(discussions.size + warnings.size) >= perPage`.

### 3.3 `mod_forum_get_discussion_posts`
Upstream references: `mod/forum/externallib.php`, `mod/forum/classes/local/exporters/post.php`, `mod/forum/classes/local/exporters/author.php`

- **Parameters:**
  - `discussionid`
  - `sortby=created` (allowed: `id`, `created`, `modified`)
  - `sortdirection=ASC` (allowed: `ASC`, `DESC`)
- **Response:**
  ```json
  {
    "posts": [
      {
        "id": 12001,
        "discussionid": 7001,
        "subject": "Root subject",
        "message": "<p>Root HTML body</p>",
        "hasparent": false,
        "parentid": null,
        "timecreated": 1763200000,
        "timemodified": 1763200000,
        "isdeleted": false,
        "isprivatereply": false,
        "author": {
          "id": 42,
          "fullname": "Student A",
          "urls": {
            "profileimage": "https://moodle.bgu.ac.il/moodle/..."
          }
        },
        "attachments": [
          {
            "filename": "diagram.png",
            "filesize": 45120,
            "url": "https://moodle.bgu.ac.il/moodle/pluginfile.php/.../diagram.png?forcedownload=1",
            "isimage": true
          }
        ]
      }
    ],
    "forumid": 501,
    "courseid": 68800,
    "warnings": []
  }
  ```
- **Important caveats:**
  - The root post has `hasparent == false` and `parentid == null` (or `0`). Replies have `hasparent == true` and `parentid` pointing to either the root post or another reply (forming the nested reply tree).
  - When `isdeleted == true` or the user cannot view a post (e.g., Q&A forum), `timecreated` is **`null`** and `message`/`subject` contain localized placeholder text.
  - `attachments[]` uses `stored_file_exporter` (`url`, no `mimetype`, `/pluginfile.php/` instead of `/webservice/pluginfile.php/`). See [Section 2.4](#24-file--image-downloads-pluginfilephp-vs-webservicepluginfilephp).
  - `isprivatereply == true` marks instructor-only private replies (rendered with a `Private reply` pill in the UI).

### 3.4 `core_course_get_contents`
Upstream references: `course/externallib.php`, `mod/resource/lib.php`, `mod/folder/lib.php`, `mod/url/lib.php`

- **Parameters:** `courseid=<id>`
- **Response:** JSON array of course sections:
  ```json
  [
    {
      "id": 10,
      "section": 1,
      "name": "Week 1 &amp; Intro",
      "visible": 1,
      "uservisible": true,
      "component": null,
      "itemid": null,
      "modules": [
        {
          "id": 1002,
          "instance": 33,
          "modname": "resource",
          "name": "Lecture 1 Slides",
          "url": "https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=1002",
          "visible": 1,
          "uservisible": true,
          "contents": [
            {
              "type": "file",
              "filename": "lecture1.pdf",
              "filepath": "/",
              "filesize": 204800,
              "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/...",
              "timemodified": 1763200000,
              "sortorder": 1,
              "mimetype": "application/pdf"
            }
          ]
        }
      ]
    }
  ]
  ```
- **Critical Moodle 4.5 schema details:**
  - **`uservisible` is a JSON boolean (`PARAM_BOOL`: `true`/`false`), whereas `visible` is an integer (`PARAM_INT`: `1`/`0`).** Parsers must read `booleanOrNull` before falling back to `intOrNull` so restricted/unavailable modules (`visible: 1, uservisible: false`) are filtered out properly.
  - **Completely hidden items** (`visible: 0`) are stripped server-side by Moodle and never sent to students.
  - **Moodle 4.5 Delegated Subsections (`mod_subsection`):**
    - A subsection appears both as a placeholder module (`modname: "subsection"`, `instance: <itemid>`) inside its parent section **and** as a top-level section object with `component: "mod_subsection"`, `itemid: <itemid>`, and a trailing `section` number.
    - `MoodleCourseFilesParsers` maps each delegated subsection back to its parent section (`sectionIndex = parentSectionNum`, `sectionName = "<Parent> › <Subsection>"`) and HTML-unescapes section names (which may contain HTML entities or `<span class="course-mod_subsection">`).
  - **Module-specific `contents[]` rules:**
    - `resource`: `resource_export_contents` exports all files sorted by `sortorder DESC, id ASC`; the main file has the highest `sortorder` (typically `1`).
    - `folder`: `folder_export_contents` exports every file with `filepath` (e.g., `/`, `/Week1/`) and `filename`.
    - `url`: `url_export_contents` exports 1 entry with `type: "url"` and `fileurl` containing the unescaped external destination URL.
    - `page` (`mod_page`): `page_export_contents` exports `index.html` (`webservice/pluginfile.php/.../mod_page/content/.../index.html`); full page bodies can also be loaded via `mod_page_get_pages_by_courses` or `/mod/page/view.php?id=<cmid>` HTML fallback.
  - **Full Course Homepage Fields (`MoodleCoursePageParsers`):**
    - Section `summary` HTML and module `description` HTML (used by `mod_label` inline notes and shown activity descriptions) are parsed alongside `CourseFiles` from the exact same `core_course_get_contents` payload (zero duplicate requests).
    - Stealth activities (`visible: 1, uservisible: true, visibleoncoursepage: 0`) are excluded from the native Course Page outline.

### 3.5 `core_webservice_get_site_info`
Upstream reference: `webservice/externallib.php`

- **Parameters:** none
- **Response:** `{ "userid": 12345, "username": "...", "fullname": "...", "sitename": "..." }`
- **Why it is required:** `gradereport_user_get_grade_items` requires passing the authenticated student's numeric `userid` explicitly — passing `userid=0` triggers Moodle's teacher capability check (`moodle/grade:viewall`) and fails for students. The app resolves `userid` once on demand and caches it in `CredentialStore`.

### 3.6 `mod_assign_get_assignments`
Upstream reference: `mod/assign/externallib.php`

- **Parameters:** `courseids[0]=<id0>`, `courseids[1]=<id1>`, …, `includenotenrolledcourses=1` (supports 1 course or a single cross-course batch call for global Upcoming Deadlines; `includenotenrolledcourses=1` still enforces Moodle's `validate_context` per course while allowing guest/open-access courses).
- **Response:** `{ "courses": [ { "id": 68800, "fullname": "...", "assignments": [ { "id": 401, "cmid": 9101, "course": 68800, "name": "...", "intro": "<p>...</p>", "activity": "<p>...</p>", "duedate": 1765000000, "allowsubmissionsfromdate": 1764000000, "cutoffdate": 0, "grade": 100, "teamsubmission": 0, "nosubmissions": 0, "introattachments": [...] } ] } ], "warnings": [...] }`
- **Note:** `introattachments[]` entries use `external_files` (`filename`, `fileurl` via `/webservice/pluginfile.php/`, `filesize`, `mimetype`).
- **Moodle 4.5 hidden/restricted assignment warnings:** Unlike `mod_quiz_get_quizzes_by_courses` (which filters via `get_all_instances_in_courses`), `mod_assign_get_assignments` iterates all raw `course_modules` rows and emits `{"item": "module", "itemid": <cmid>, "warningcode": "1", "message": "No access rights in module context"}` for every hidden, draft, or availability/group-restricted assignment in a course while returning all visible assignments normally.

#### Deadline cache replacement rules

- An HTTP 2xx alone does not authorize deletion. Reject invalid JSON, missing arrays, invalid or duplicate activity IDs, unexpected course IDs, and warnings that cannot be tied to a requested course (except Moodle 4.5's expected `mod_assign_get_assignments` per-module access warning `item == "module"` with `warningcode == "1"` and a positive `itemid`). Do not turn an incomplete response into an HTML retry.
- For assignments, only a returned course with an explicit `assignments` array may replace its cache. An empty array confirms removal. An omitted course retains its data.
- For quizzes, the result is a flat `quizzes` array. A valid list covers all requested courses except those with a course warning. A course with no visible quizzes in this response has an empty list.
- For either endpoint, skip courses identified by a `course` warning. Record each verified course's snapshot and section sync time together. If an ordinary REST failure triggers HTML fallback, require all cached module IDs to be present before replacing rows and preserve their REST IDs.
- `IncompleteDeadlineResponse` carries a static `reasonCode` logged as `incomplete_deadline:<reasonCode>` in `ApiErrorSink` so release builds never log obfuscated R8 class names.

### 3.7 `mod_assign_get_submission_status`
Upstream reference: `mod/assign/externallib.php`

- **Parameters:** `assignid=<assignId>` (`userid` defaults to `0` → `$USER->id`).
- **Response highlights:**
  - `lastattempt.teamsubmission` (when group submission is enabled) or `lastattempt.submission` (individual): `status` (`"new"`, `"draft"`, `"submitted"`, `"reopened"`), `timemodified`, `plugins[]` (file submissions under `fileareas[].files[]`, online text under `editorfields[].text`).
  - `lastattempt.gradingstatus` (`"graded"` / `"notgraded"`), `lastattempt.locked`, `lastattempt.extensionduedate` (per-student extension timestamp in seconds, overriding `duedate` when `> 0`).
  - `feedback.gradefordisplay` (HTML-formatted score), `feedback.gradeddate`, and `feedback.plugins[]` (TA comments in `editorfields[]` and annotated PDFs in `fileareas[].files[]`).
  - `assignmentdata.attachments.activity[]` and `assignmentdata.activity` (Moodle 4.x activity instructions/attachments revealed when submission opens).

### 3.8 `gradereport_user_get_grade_items`
Upstream reference: `grade/report/user/classes/external/user.php`

- **Parameters:** `courseid=<courseId>`, `userid=<studentUserId>` (must be non-zero for students!).
- **Response:** `{ "usergrades": [ { "courseid": 68800, "userid": 12345, "gradeitems": [ ... ] } ] }`
- **Item types (`itemtype`):**
  - `"course"`: Course Total summary row.
  - `"category"`: Gradebook category summary row (`iteminstance` holds the category ID referenced by child items' `categoryid`).
  - `"mod"` / `"manual"`: Individual graded activity or manual column, carrying `graderaw`, `grademin`, `grademax`, `gradeformatted`, `rangeformatted`, `percentageformatted`, `lettergradeformatted`, `weightformatted`, `averageformatted`, `feedback` (HTML), `gradeishidden`, `locked`.

### 3.9 `gradereport_overview_get_course_grades`
Upstream reference: `grade/report/overview/classes/external.php`

- **Parameters:** `userid=0` (defaults to `$USER->id`).
- **Response:** `{ "grades": [ { "courseid": 68800, "grade": "91.50", "rawgrade": "91.50000", "rank": null } ], "warnings": [] }` — fetches all enrolled courses' final grades in a single batch call for the global Overall Grades screen.

---

## 4. Enrolled Courses AJAX API

Endpoint: `POST /lib/ajax/service.php?sesskey=<sesskey>&info=<methodname>`  
Payload: JSON array `[{"index": 0, "methodname": "<method>", "args": {...}}]`

1. **Primary (BGU custom block):** `block_mycourses_get_enrolled_courses_by_timeline_classification`
   - Passes `offset: 0`, `limit: 0`, `classification` (`"inprogress"`, `"favourites"`, `"all"`), `sort: "fullname"`, `customfieldname: ""`, `customfieldvalue: "category-0"`.
   - Returns `data.courses[]`, `data.nextoffset`, and BGU-specific **`data.coursesteachers`** (a JSON-encoded string containing `[{"courseid": ..., "teachers": [...]}]`).
2. **Fallback (Standard Moodle 4.5 core):** `core_course_get_enrolled_courses_by_timeline_classification`
   - Upstream references: `course/externallib.php`, `course/classes/external/course_summary_exporter.php`.
   - Same `data.courses[]` structure (`id`, `fullname`, `shortname`, `coursecategory`, `viewurl`, `courseimage`, `isfavourite`, `startdate`, `enddate`, `visible`).

---

## 5. Moodle 4.5 Boost HTML Formats (Fallback Parsers)

When Mobile REST is unavailable or returns an error, the app falls back to session-authenticated HTML scraping and logs the REST error to `ApiErrorSink`.

### 5.1 Timestamps: `core/time_element` (`lib/templates/time_element.mustache`)
```html
<time id="time-created-8801" datetime="" data-timestamp="1763200000" data-datetimeformat="%Y-%m-%dT%H:%M%z">
  15 נוב 2025
</time>
```
- **Crucial quirk:** Server-rendered HTML leaves `datetime=""` **empty** (Moodle's `core/user_date` JS populates `datetime` client-side in browsers).
- Always read **`data-timestamp`** (exact locale-independent Unix epoch seconds) first, then fall back to `datetime` ISO-8601 and localized text parsers.

### 5.2 Forum Discussion List (`mod/forum/templates/discussion_list.mustache`)
Used by `news_discussion_list`, `qanda_discussion_list`, and general forums on `/mod/forum/view.php?id=<cmid>`.

```html
<table class="table discussion-list generaltable">
  <tbody>
    <tr class="discussion pinned" data-region="discussion-list-item" data-discussionid="8801">
      <td class="p-0 text-center"><!-- favourite star toggle --></td>
      <th scope="row" class="topic p-0 align-middle">
        <a href=".../mod/forum/discuss.php?d=8801" title="Subject">Subject</a>
        <span class="badge bg-danger" data-region="locked-label" hidden>Locked</span>
      </th>
      <!-- optional: <td class="group ..."> when groupmode enabled -->
      <td class="author">
        <img class="rounded-circle userpicture" src="..." />
        <div class="author-info">
          <div class="text-truncate">Author Name</div>
          <time id="time-created-8801" datetime="" data-timestamp="...">...</time>
        </div>
      </td>
      <td class="text-start"><!-- Last post (NO .lastpost class in Boost 4.5!) -->
        <time id="time-modified-8801" datetime="" data-timestamp="...">...</time>
      </td>
      <td class="p-0 text-center"><!-- Replies (NO .replies class in Boost 4.5!) -->
        <span>4</span>
        <span class="lead"><a class="badge">2</a></span> <!-- optional unread pill -->
      </td>
    </tr>
  </tbody>
</table>
```

- **Locked status:** `tr.discussion` has no `.locked` class; `[data-region="locked-label"]` is **always rendered** with the HTML `hidden` attribute when unlocked → check `lockedLabel != null && !lockedLabel.hasAttr("hidden")`.
- **Replies count:** There is no `td.replies` in Moodle 4.5 Boost. Locate the cell immediately following the last-post `<td>` (identified via `time[id^="time-modified-"]`) and read its direct `> span` so the unread pill (`<span class="lead">`) is not merged.

### 5.3 Forum Discussion Detail (`forum_discussion_post.mustache` & Nested v2)
Upstream templates: `mod/forum/templates/forum_discussion_post.mustache`, `forum_discussion_nested_post.mustache`, `forum_discussion_nested_v2_first_post.mustache`.

```html
<article id="p100" class="forum-post-container mb-2" data-post-id="100" data-region="post">
  <div class="d-flex border p-2 mb-2 forumpost firstpost starter" data-post-id="100" data-content="forum-post">
    <header>
      <img class="rounded-circle w-100" src="..." /> <!-- NO .userpicture class! -->
      <h3 data-region-content="forum-post-core-subject">Subject</h3>
      <a href=".../user/view.php?id=5">Author</a> <!-- or a[data-region="author-name"] in Nested v2 -->
      <time id="time-created-100" datetime="" data-timestamp="...">...</time>
      <div class="privatereplyinfo">This is a private reply</div>
    </header>
    <div id="post-content-100" class="post-content-container"> <!-- .post-message in Nested v2 -->
      <p>Body HTML</p>
    </div>
    <div class="attachedimages"><img src=".../pluginfile.php/.../img.png" alt="..." /></div>
    <div><a href=".../pluginfile.php/.../mod_forum/attachment/100/file.pdf">file.pdf</a></div>
  </div>
  <div class="indent" data-region="replies-container">
    <!-- Nested child <article class="forum-post-container"> elements -->
  </div>
</article>
```

- **Avoid double-matching:** Every Boost post has `<article class="forum-post-container">` wrapping `<div class="forumpost">`. Never select both together — select `article.forum-post-container` exclusively (falling back to `div.forumpost` only on legacy themes), and clone + strip `[data-region="replies-container"], article.forum-post-container` before querying a post's own body/attachments.
- **Root post detection:** Prefer `.firstpost` / `.starter` rather than assuming `containers.first()` (users with Moodle's "Display replies flat, newest first" preference render the starter post last).
- **Parent tracking:** For nested replies, `rawPost.parent()?.closest("article.forum-post-container")?.attr("data-post-id")` preserves the exact thread tree.

### 5.4 Course Page & Folders (`course/format` & `mod_folder`)
Upstream templates: `course/format/templates/local/content/section.mustache`, `delegatedsection.mustache`, `section/cmitem.mustache`, `mod/folder/templates/folder.mustache`, `tree.mustache`.

- **Top-level sections:** `<li id="section-{{num}}" class="section course-section main ..." data-number="{{num}}" data-sectionname="{{sectionname}}">`
- **Delegated subsections:** `<li id="section-{{num}}" class="section course-section main ... delegated-section" data-number="{{num}}" data-sectionname="{{sectionname}}">` nested **inside** the parent section's `<li>`. Filter out `.delegated-section` when scanning parent activities so subsections aren't double-counted or given duplicate folder stubs.
- **Activity items:** `<li class="activity activity-wrapper modtype_<mod>" id="module-<cmid>" data-id="<cmid>">` with `<span class="instancename">Title<span class="accesshide"> Type</span></span>`.
- **Inline folders (`FOLDER_DISPLAY_INLINE`):** Rendered directly inside `li.activity.modtype_folder` via `.foldertree` without a `/mod/folder/view.php` anchor.
- **Folder tree (`tree.mustache`):** Links appear inside `.foldertree` / `.filemanager` as `<span class="fp-filename"><a href=".../pluginfile.php/<ctx>/mod_folder/content/<rev>/<subpath>/<file>?forcedownload=1">name</a></span>`. Subfolder paths are recovered from the URL segment between `/mod_folder/content/<rev>` and the filename.

### 5.5 In-App Rich HTML Rendering (`MoodleAnnouncementParsers.parseHtmlBlocks`)
Post/announcement HTML is converted to native Jetpack Compose blocks (no WebView required):
- Strips `script`, `style`, `iframe`, `noscript`.
- Converts `h1`–`h6` → `HtmlBlock.Heading`, `p`/`div`/`blockquote`/`section`/`article` → `HtmlBlock.Paragraph`, `ul`/`ol > li` → `HtmlBlock.BulletItem`, `img` → `HtmlBlock.Image`.
- Converts inline `strong`/`b`, `em`/`i`, `code`/`pre`, `a[href]`, and bare URLs / `www.*` / email addresses (auto-linked while stripping unbalanced trailing punctuation) into `HtmlInlineSpan` entries rendered with `LinkAnnotation.Url` inside `SelectionContainer`.

### 5.6 Assignments & Grades HTML Fallbacks
- **Course assignments (`/course/view.php?id=<cid>`):** `li.activity.modtype_assign` with `a[href*="/mod/assign/view.php?id="]` and `.instancename`.
- **Assignment detail (`/mod/assign/view.php?id=<cmid>`):** `.submissionstatustable table.generaltable` (submission status, grading status, due date, submitted files/online text) and `.feedbacktable table.generaltable` (grade, TA comments, feedback files).
- **User grade report (`/grade/report/user/index.php?id=<cid>`):** `table.user-grade` rows with `.column-itemname` (`.category`, `.item`, `.baggt` / course total), `.column-weight`, `.column-grade`, `.column-range`, `.column-percentage`, `.column-average`, `.column-feedback`.

### 5.7 Quizzes (`mod_quiz`) — Strictly Read-Only REST + HTML Fallbacks
- **Read-only REST endpoints used (never calls `mod_quiz_start_attempt`, `mod_quiz_save_attempt`, or `mod_quiz_process_attempt`):**
  - `mod_quiz_get_quizzes_by_courses`: single-course or cross-course batch fetch of quiz metadata (`timeopen`, `timeclose`, `timelimit`, `attempts`, `grademethod`, `grade`, `sumgrades`, `intro`, `introfiles`).
  - `mod_quiz_get_user_attempts` (`status=all`, `includepreviews=0`, explicit `userid`) + `mod_quiz_get_user_best_grade`: bounded (`Semaphore(2)` + WAF short-circuit) student attempt summary & best grade.
  - `mod_quiz_get_quiz_access_information`: on-demand access rules, review capability, and prevent-access reasons on Quiz Detail open.
  - `mod_quiz_get_attempt_review` (`page=-1` for all questions in 1 call) & `mod_quiz_get_attempt_data` (paginated, strictly for an already in-progress attempt): returns Boost `<div class="que ...">` question HTML parsed via Jsoup (`MoodleQuizParsers.parseQuestionHtml`) into native read-only cards and cached offline in Room (`quiz_attempt_details`).
- **HTML fallbacks:** `/course/view.php?id=<cid>` (`li.activity.modtype_quiz`), `/mod/quiz/view.php?id=<cmid>` (`table.quizattemptsummary`, `.quizinfo`), `/mod/quiz/review.php?attempt=<id>&showall=1`, and `/mod/quiz/attempt.php?attempt=<id>` (`div.que`).

---

## 6. BGU-Custom Plugins (Non-Upstream)

These endpoints are specific to Ben-Gurion University's Moodle installation (`block_mycourses`, `block_video`, `local_video_directory`, `local_syllabus_creator`) and do **not** exist in upstream `moodle/moodle`:

- **Course recordings list:** `GET /blocks/video/videoslist.php?courseid=<cid>&page=<p>`
  - Table rows in `table.generaltable tbody tr` with columns `c0..c5` (thumbnail/link/dual-stream icon `icondual`, title, group, duration, lecturer, date in `Asia/Jerusalem`).
  - Pagination discovered from `nav.pagination a[href*="page="]` / `.paging a[href*="page="]`.
  - Thumbnails served from `/local/video_directory/thumb.php?id=<videoId>` (cookie-authenticated).
- **Video playback page:** `GET /blocks/video/viewvideo.php?id=<vid>&courseid=<cid>&type=2[&dual=1]`
  - Dual-stream players: `video#player-base` + `video#player-dual` (or `.dual-resize-container video`).
  - Single-stream player: `video#my-player` (or first `<video>`), with CloudFront MP4 / HLS `.m3u8` `<source>` (and inline `<script>` regex fallback).
  - Subtitles: `<track>` elements pointing to authenticated `subs.php` WebVTT endpoints.
  - For streamed and offline WebVTT, the optional speaker filter runs locally before Media3 parses the track. It hides a prefix of one to four Hebrew or English words followed by a colon and whitespace when it starts at least two distinct cues. Later lines do not count. Original subtitle files and timing stay unchanged.
- **Course Syllabus (`local_syllabus_creator`, read-only):**
  - **Discovery:** `GET /course/view.php?id=<cid>` → same-origin `a[href*="local/syllabus_creator/syllabus_view.php"]` injected by `theme_bguacademi` inside `.page-context-header` (not exposed by `core_course_get_contents`). Missing links are recorded as `NOT_AVAILABLE` only when the HTML is positively identified as a valid Moodle course page; malformed/error pages throw `SyllabusParseException`.
  - **Syllabus view:** `GET /local/syllabus_creator/syllabus_view.php?id=<syllabusId>&preview=1[&state=1|2]` (`state=1` Hebrew, `state=2` English; available languages parsed from `.fix_on_scroll .dropdown-menu a.dropdown-item`; rendered language detected via `.course-detail.hidden` / `<html lang dir>`).
  - **Blocks:** Preserves `.pin_blocks` (`course_info`, `course_staff`) followed by `#dynamic_blocks` (`description`, `free_text`, `learn_outcome`, `manner_sessment` including non-numeric bonus weights like `ללא`, `requirements`, `study_subject` respecting `.hidden` columns & custom column titles, `bibliography` with `is_title="true"` headings and links, plus custom block fallback).
  - **Single-language & error handling:** Automatically falls back once to the alternate dropdown language when Moodle returns a 0-block unavailable-language placeholder (e.g., `"הסילבוס אינו זמין בעברית..."`), and throws `SyllabusParseException` on missing `.syllabus_body` / `.main_blocks` or unparseable empty blocks without overwriting cached Room data.
  - **Caching policy:** Cached per course (with separate Hebrew/English JSON slots) in Room `course_syllabi`; auto-loads once when never synced, then updates **only on manual refresh** (or switching to an uncached language).

---

## 7. Codebase Reference Map

| Area | Implementation | Unit Tests |
| :--- | :--- | :--- |
| Mobile REST client & token/pluginfile auth | `app/src/main/java/com/betterbgu/app/core/network/MoodleMobileClient.kt` | `MoodleMobileClientTest.kt` |
| Web session login & CSRF `sesskey` | `app/src/main/java/com/betterbgu/app/core/network/MoodleAuthManager.kt` | `MoodleAuthManagerTest.kt` |
| High-level API client + HTML fallbacks | `app/src/main/java/com/betterbgu/app/core/network/MoodleApiClient.kt` | `MoodleApiClientTest.kt` |
| Courses AJAX & BGU video HTML parsers | `app/src/main/java/com/betterbgu/app/core/network/MoodleParsers.kt` | `MoodleParsersTest.kt` |
| Forums/Announcements REST, HTML & rich blocks | `app/src/main/java/com/betterbgu/app/core/network/MoodleAnnouncementParsers.kt` | `MoodleAnnouncementParsersTest.kt` |
| Course Files/Folders/URLs REST & HTML parsers | `app/src/main/java/com/betterbgu/app/core/network/MoodleCourseFilesParsers.kt` | `MoodleCourseFilesParsersTest.kt` |
| Course Page outline & `mod_page` parsers | `app/src/main/java/com/betterbgu/app/core/network/MoodleCoursePageParsers.kt` | `MoodleCoursePageParsersTest.kt` |
| Assignments & Grades REST + HTML parsers | `app/src/main/java/com/betterbgu/app/core/network/MoodleAssignmentsGradesParsers.kt` | `MoodleAssignmentsGradesParsersTest.kt` |
| Quizzes read-only REST, HTML & question parsers | `app/src/main/java/com/betterbgu/app/core/network/MoodleQuizParsers.kt` | `MoodleQuizParsersTest.kt` |
| BGU Course Syllabus (`local_syllabus_creator`) parser & rules | `app/src/main/java/com/betterbgu/app/core/network/MoodleSyllabusParsers.kt`, `SyllabusRules.kt` | `MoodleSyllabusParsersTest.kt`, `SyllabusRulesTest.kt` |
| Local due-soon assignment & quiz reminder rules | `app/src/main/java/com/betterbgu/app/core/notifications/AssignmentReminderRules.kt` | `AssignmentReminderRulesTest.kt` |
| Attachment & offline file downloaders | `AttachmentOpener.kt`, `CourseFileManager.kt` | `CourseFileSyncRulesTest.kt` |

## 8. Links in rendered HTML

On the BGU Moodle HTTPS origin, accept plain view links under either the site root or `/moodle`. Resolve `mod/assign/view.php?id=` and `mod/quiz/view.php?id=` by course module ID in Room, preserving the stored activity ID even for HTML fallback rows. Course and user grade report links use the course ID. For `mod/forum/discuss.php?d=`, check announcements before forum discussions. Extra parameters and nonempty fragments retain browser behavior. Resolution makes no network requests.

For `mod/resource/view.php?id=`, look up the latest synced standalone file (`itemType = FILE`) by module ID. Older offline copies may still exist after a rename. Use the stored file URL and the existing course file manager for downloads. On a cache miss in a forum post, announcement, or reply, refresh only the source course via the existing course contents sync and retry once. Keep the web fallback for unresolved files after a successful refresh. On sync failure, show a retry message without launching the browser.

## Announcement course selection

Resolve the background scope from cached courses before batching news forums. An empty explicit selection makes no announcement requests. The picker refreshes through the existing All courses listing.

## Announcement activity in Room 12

Track reply activity, stale details, the read position and alert version per discussion. Migration seeds existing counts without replaying old alerts. A section sync timestamp distinguishes a successful empty sync from first use.

## Background news checks

Every scheduled check reads the latest discussion page for each scoped news forum even when metadata is unchanged. Pages are ordered by latest activity. Read at most three pages per forum per pass and resume long scans. Save data and sync markers together. Pending unread activities are delivered by discussion ID with version-specific acknowledgements, even after a previous fetch failed.

## Metadata comparison

Read optional istracked and unreadpostscount from the existing forum batch. Compare discussion totals and tracked unread counts to the previous sample without influencing actual alerts. Score successful REST checks, excluding failed runs, HTML fallback and incomplete pagination. Estimate saved discussion-page requests with one shared batch counted per comparable run. Changes are net visible count increases, so simultaneous deletion and addition can cancel out.
