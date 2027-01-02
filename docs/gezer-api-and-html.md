# BGU Gezer / Meser (Exam Grades & Scans) API & HTML Reference

This document describes the HTTP endpoints, authentication lifecycle, `windows-1255` encoding rules, HTML table structures, and 2-step PDF download protocol for Ben-Gurion University's **Meser / Gezer** exam system (`gezer1.bgu.ac.il/meser/`), live-verified for **Better BGU Mobile**.

---

## 1. Server Overview & Encoding

| Property | Value |
| :--- | :--- |
| Base URL | `https://gezer1.bgu.ac.il/meser/` |
| Server Stack | Apache 2.4 / OpenSSL 1.0.2k / PHP 7.2 |
| Session Cookie | `PHPSESSID` (host-scoped to `gezer1.bgu.ac.il`) |
| Edge Cookie | `ak_bmsc` may be set on `.bgu.ac.il` (Akamai Bot Manager) |
| Character Encoding | **`windows-1255`** (Hebrew) |
| Language Flag | `isheb=1` (Hebrew UI, live-verified); English login link exists at `elogin.php` |

### Critical `windows-1255` Encoding Rules
Unlike Moodle 4.5 (UTF-8), `gezer1.bgu.ac.il/meser/` uses **`windows-1255`** for both HTML responses and form submissions:
- **Form POST encoding:** Every `application/x-www-form-urlencoded` body that contains Hebrew submit values (`ok`, `ex...`, `toopen:...`) MUST be encoded with `Charset.forName("windows-1255")` (e.g., `FormBody.Builder(Charset.forName("windows-1255"))`).
  - Verified examples:
    - `ok=המשך` → `ok=%E4%EE%F9%EA`
    - `<exInputName>=קובץ המחברת` → `<exInputName>=%F7%E5%E1%F5+%E4%EE%E7%E1%F8%FA`
- **HTML response decoding:** Read the `Content-Type` header charset when present; if omitted (common on legacy PHP pages), decode response bytes with `windows-1255` (unless valid UTF-8 / explicit `<meta charset="utf-8">` is detected) so Hebrew text is never corrupted.

---

## 2. Authentication & Session Lifecycle

Gezer uses a **separate cookie session** (`PHPSESSID`) from Moodle (`MoodleSession`). Use a dedicated cookie jar and auth manager (`GezerAuthManager`) isolated from Moodle's session and Akamai WAF circuit breaker.

### 2.1 Login + Initial Exam Schedule (`POST /meser/main.php`)
A single `POST` authenticates the student, sets `PHPSESSID`, and immediately returns the current + previous semester exam schedule HTML on success.

- **Endpoint:** `POST https://gezer1.bgu.ac.il/meser/main.php`
- **Content-Type:** `application/x-www-form-urlencoded` (`windows-1255`)
- **Form parameters:**
  - `username` — BGU username (same as Moodle, max 32 chars)
  - `pass` — BGU password (same as Moodle, max 32 chars)
  - `id` — Israeli ID / Passport (`ת.ז./דרכון`, max 16 chars)
  - `ok` — `המשך` (`%E4%EE%F9%EA` in `windows-1255`)
  - `isheb` — `1`
- **Optional warmup:** If no `PHPSESSID`/`ak_bmsc` cookie is held yet, an initial `GET /meser/main.php` initializes cookies before `POST`.

### 2.2 Session Expiration vs. Invalid Credentials Detection
Both unauthenticated requests and failed logins return **`HTTP 200 OK`** with the same `<form action="main.php" method="POST">` login form (`input#username`, `input#pass`, `input#id`) and a `<span class="redhebText" id="errorfound">` error banner.

| Condition | Trigger | HTML Signals |
| :--- | :--- | :--- |
| **Unauthenticated / Expired `PHPSESSID`** | `GET /meser/main.php` or `GET /meser/crslist.php?...` without a valid session | `form[action*="main.php"] input[name="pass"]` present; `#errorfound` text contains `נמצאו שגיאות במילוי השדות הבאים` (plus per-field `#usernameerror`, `#passerror`, `#iderror` with `זה שדה חובה, ולא הוזן ערך`) |
| **Wrong Credentials or ID** | `POST /meser/main.php` with invalid `username`, `pass`, or `id` | `form[action*="main.php"] input[name="pass"]` present; `#errorfound` text equals `כניסה שגויה - נא לנסות שנית` |
| **Authenticated Exam Page** | Valid `POST /meser/main.php` or authenticated `GET` | No `form[action*="main.php"] input[name="pass"]`; contains `<form name="form1" action="tiflink.php" method="POST">` (or `form3`+ on historical page) |

**Auth recovery rule:**
- Treat **Unauthenticated / Expired** as a retryable session expiry → single-flight silent re-login via `POST /meser/main.php` (max 1 retry).
- Treat **`כניסה שגויה`** as an authentication failure → do **not** retry in a loop; surface a clear error prompting the user to verify their BGU ID / credentials.

### 2.3 Security & Privacy Invariants
- Reuse `username` and `password` already encrypted in `CredentialStore`; store `id` encrypted with AES-256-GCM via Android Keystore alongside them, and wipe it in `CredentialStore.clear()` on sign-out.
- Persist Gezer's `PHPSESSID` cookie jar encrypted at rest via Android Keystore AES-256-GCM (`EncryptedCookiePersistence` / `AndroidKeystoreCrypto`) with synchronous `.commit()` cleanup on sign-out.
- Enforce HTTPS-only transport (`network_security_config.xml`, `followSslRedirects(false)`) and strict same-origin validation on parsed `tiflink.php` → `exam.php` form action URLs (`GezerClient.resolveRelativeUrl`) so `expars` can never be posted to an external or downgraded origin.
- **PII in Gezer payloads:** Meser's `mm...` (special moed button name), `expars` (PDF download hidden input), and `exam.php` `Content-Disposition` filename embed the student's ID number.
  - Never log `id`, `PHPSESSID`, `ak_bmsc`, `bm_sz`, `expars`, `mm*`, or student PII values (sanitize in `LogRedactor`).
  - Never store or expose raw `Content-Disposition` filenames containing the student ID; rename cached PDFs cleanly (see §4.3).

---

## 3. Exam Schedule & Grades Endpoints

### 3.1 Endpoints
| Scope | Request | Page Title (`<h1>`) | Semesters Included |
| :--- | :--- | :--- | :--- |
| **Recent (2 semesters)** | `POST /meser/main.php` (login) or `GET /meser/main.php` or `GET /meser/crslist.php?moresemesters=0&isheb=1` | `סריקת מחברות בחינה - לוח בחינות עדכני` | `הסמסטר הנוכחי` (`form1`), `הסמסטר הקודם` (`form2`) |
| **Historical (older)** | `GET /meser/crslist.php?moresemesters=1&isheb=1` | `סריקת מחברות בחינה - לוח בחינות היסטורי` | `2 סמסטרים אחורה` (`form3`), `3 סמסטרים אחורה` (`form4`), … |

### 3.2 Semester Block Structure
Each semester is rendered as a heading followed by a `<form>` targeting `tiflink.php`:

```html
<h3 class="myBHebh3">2 סמסטרים אחורה</h3>
<form name="form3" action="tiflink.php" method=POST>
  <table>
    <caption><span class="hebLargerText">שנה"ל תשפ''ו סמסטר ב'</span></caption>
    <tr>
      <th scope="col"><span class="hebText">מס' קורס</span></th>
      <!-- 11 header <th> columns -->
    </tr>
    <tr>
      <th scope="row" dir=ltr><span class="hebText">20212011</span></th>
      <td><span class="hebText">מודלים חישוביים</span></td>
      <!-- remaining <td> columns -->
    </tr>
  </table>
  <input type=hidden name="isheb" value="1">
</form>
```

- **Empty semester** (e.g., summer semester with no exams): omits `<table>` and renders:
  ```html
  <span class="hebLargerText">שנה"ל תשפ''ו סמסטר קיץ  - לא נמצאו מבחנים</span>
  ```
- **Jsoup selector gotchas:**
  1. **Column 0 is `<th scope="row">`, not `<td>`!** Always select data row cells with `row.select("> th, > td")` (skipping header rows that contain `th[scope=col]`).
  2. **Variable cell count:** Ungraded / paper (`עבודה`) / upcoming rows frequently omit the last 1–2 `<td>` columns (producing 9 or 10 cells instead of 11). Always read cells safely via `cells.getOrNull(index)`.

### 3.3 Table Column Specification (11 Columns)

| Index | Element | Hebrew Header | Example Values & HTML Variants | Parsing Notes |
| :---: | :---: | :--- | :--- | :--- |
| `0` | `<th scope="row">` | `מס' קורס` | `20212011` | 8-digit BGU course code (`trim()`). Can match against Moodle `CourseEntity.shortname`/`fullname` for course accent color & icon. |
| `1` | `<td>` | `שם קורס` | `מודלים חישוביים`, ` ניתוח ועיצוב מערכות תוכנה` | Course title (`trim()`; may have leading whitespace). Render via `BidiText`. |
| `2` | `<td>` | `קב'` | `1`, `2`, `8` | Course group number. |
| `3` | `<td>` | `תקופת בחינות` | `תום לימודים סמסטר א'`, `תום לימודים סמסטר ב'`, `בחינה חריגה`, `עבודות בתום סמסטר` | Exam period / category. |
| `4` | `<td>` | `מועד` | `א'`, `ב'`, `מיוחד`, `ד'`, `בוחן 1`, `בוחן 2` | Exam sitting / moed. Used for selective calendar export type filters. |
| `5` | `<td>` | `תאריך הבחינה` | `05.02.2027`, `טרם שובצה`, `עבודה` | Date format is **`dd.MM.yyyy`** (dot-separated, no time). Treat `טרם שובצה` (unscheduled) and `עבודה` (paper/assignment) as no exam date. |
| `6` | `<td>` | `מחברת בחינה` | See §3.4 below | Scanned notebook submit button, status string, or in-person viewing schedule + link. |
| `7` | `<td>` | `שאלון/ציונים` | See §3.5 below | Exam grade, final grade, optional lecturer comment link, or status string. |
| `8` | `<td>` | `עירעורים` | `<input type=submit name="ap<B64>" value="הגשת ערעור">` or `&nbsp;` | Appeal button (informational only — **never** submit programmatically). |
| `9` | `<td>` | `בקשות` | `<input type=submit name="mm<B64>" value="מועד מיוחד">` or `&nbsp;` | Special moed request button (informational only — **never** submit programmatically; `mm` value embeds student ID). |
| `10` | `<td>` *(optional)* | `תאריך פירסום ציונים` | `23/07/2026 11:56:11` | Grade publication timestamp in **`dd/MM/yyyy HH:mm:ss`** (slash-separated, `Asia/Jerusalem`). Omitted when ungraded. |

### 3.4 Column 6 (`מחברת בחינה`) Variants
1. **Scanned PDF available:**
   ```html
   <input type=submit name="ex<BASE64>" value="קובץ המחברת" class="buttonSmallEntry">
   ```
   Store both the exact `name` (`ex...`) and `value` (`קובץ המחברת`) to initiate Step 1 of the PDF download (§4).
2. **Exam not yet held:** `הבחינה טרם התקיימה`
3. **Notebook not scanned yet:** `המחברת טרם נסרקה`
4. **In-person viewing at lecturer (`חשיפת בחינה אצל המרצה`):**
   Contains viewing timestamps (`ת. חשיפה ראשונה: dd.MM.yyyy  HH:mm`, `ת. חשיפה שנייה: ...`) and a details link:
   ```html
   <a href="showlockdesc.php?examcode=li<BASE64>" target=_blank>פרטי חשיפה</a>
   ```

### 3.5 Column 7 (`שאלון/ציונים`) Variants
1. **Graded exam or quiz:**
   ```html
   <span class="hebText">ציון בחינה: 74.4</span>
   <span class="hebText">ציון סופי: 75</span>
   <!-- Optional lecturer comments link -->
   <a href="gradecomment.php?exam=<BASE64>" target=_blank>הערות המרצה</a>
   ```
   - `ציון בחינה:` supports both integers (`89`, `100`) and decimals (`74.4`, `55.7`, `85.6`, `59.8`).
   - `ציון סופי:` is present on final exams (`מועד א'/ב'`) and omitted on mid-semester quizzes (`בוחן 1`, `בוחן 2`).
2. **No grade yet:** `אין`
3. **Not taken / no grade reported:** `לא דווח לך ציון לבחינה. אם נבחנת בבחינה ,אנא פנה/י למחלקה`
   *(Note: can still include a `gradecomment.php?exam=...` link on that row.)*

---

## 4. Two-Step Exam Notebook PDF Download (`tiflink.php` → `exam.php`)

Downloading a scanned exam notebook (`קובץ המחברת`) is a verified 2-step `POST` flow using the active `PHPSESSID` session:

### 4.1 Step 1 — Resolve Download Form (`POST /meser/tiflink.php`)
- **Request:**
  - `POST https://gezer1.bgu.ac.il/meser/tiflink.php`
  - `Content-Type: application/x-www-form-urlencoded` (**`windows-1255`**)
  - Body: `<exInputName>=<exInputValue>&isheb=1` (e.g., `ex<BASE64>=%F7%E5%E1%F5+%E4%EE%E7%E1%F8%FA&isheb=1`)
- **Response (`200 OK`, HTML):**
  ```html
  <span class="hebLargerText">20212011 מודלים חישוביים מועד א' שנה 2026 סמסטר ב'</span>
  ...
  <form action="exam.php" method=POST>
    <input type=submit name="toopen:2:1" value="הורדה כקובץ PDF" class="buttonLongEntry">
    <input type="hidden" name="expars" value="<BASE64_EXPARS>">
  </form>
  ```
- **Parsing:** Select `form[action*="exam.php"]`, extract the submit input (`input[type=submit][name^="toopen:"]` → `name` & `value`) and hidden `input[name="expars"]` value. If the response instead renders the login form (§2.2), refresh `PHPSESSID` and retry once.

### 4.2 Step 2 — Fetch PDF Binary (`POST /meser/exam.php`)
- **Request:**
  - `POST https://gezer1.bgu.ac.il/meser/exam.php`
  - `Content-Type: application/x-www-form-urlencoded` (**`windows-1255`**)
  - Body: `<toopenName>=<toopenValue>&expars=<exparsValue>`
- **Verified Response Headers:**
  ```http
  HTTP/1.1 200 OK
  Content-Disposition: attachment; filename=<STUDENT_ID>_<COURSE_NUM>_<GROUP>_<MOED_NUM>.pdf
  Content-Type: Application/PDF
  ```
- **Response guards:**
  - Match `Content-Type` **case-insensitively** (`Application/PDF` uses mixed case on BGU's Apache/PHP server).
  - Reject `text/html` responses (session expiry / server error) rather than writing HTML bytes into a `.pdf` file.
  - **Live-verified leading whitespace quirk:** `exam.php` emits 3 leading whitespace bytes (`0x20 0x0D 0x0A`, `" \r\n"`) immediately before `%PDF-1.2`. Loop-read up to 1024 bytes (avoiding short chunked first reads), locate `%PDF-` after optional BOM/whitespace via `findPdfHeaderOffset`, and strip the leading bytes before writing the cached `.pdf` file.

### 4.3 Local Caching & Filename Privacy
- Never reuse the server's `Content-Disposition` filename directly because it prefixes the student's ID number (`<STUDENT_ID>_...`).
- Save locally as a clean name such as `<courseNumber>_<moedKey>_<examDate>.pdf` in app-private storage using `.part` streaming + atomic rename, expose via `FileProvider` (`ACTION_VIEW`, `application/pdf`), account for it in Storage Manager, and clear it on sign-out.

---

## 5. Other Observed Endpoints & Read-Only Safety

### 5.1 Secondary Informational Endpoints (Not Yet Captured)
- `GET /meser/gradecomment.php?exam=<BASE64>` — Lecturer comments on a specific exam (`הערות המרצה`).
- `GET /meser/showlockdesc.php?examcode=li<BASE64>` — In-person exam viewing location & instructions (`פרטי חשיפה`).
- `GET /meser/idscans.php?isheb=1` — History of prior exam notebook accesses (`רשימת הגישות הקודמות`).

### 5.2 Strictly Read-Only Actions
- **NEVER** programmatically submit appeal forms (`input[name^="ap"]`, `הגשת ערעור`) or special-moed request forms (`input[name^="mm"]`, `מועד מיוחד`).

---

## 6. Planned App Integration Notes

- **Navigation (Phase 1 — Option A):** 4-tab root shell `Courses · Deadlines · Exams · Saved`, moving `Settings` to a top-bar gear icon (keeping `SettingsScreen` as a standalone route so a future migration to a `More` / BGU hub tab is effortless).
- **Offline Cache:** Room `exam_records` table with explicit migration (`MIGRATION_10_11`), `isInitialLoading = true` zero-flash contract, and full wipe on sign-out.
- **Selective Calendar Export:** Extend `IcsCalendarBuilder` / `CalendarExportHelper` with RFC 5545 all-day events (`VALUE=DATE`) and a multi-select moed-type picker (`מועד א'`, `מועד ב'`, `מיוחד`, `בוחן 1`, `בוחן 2`, etc.), automatically excluding past dates, `טרם שובצה`, and `עבודה`.
- **Per-Course Integration (`CourseHub` + `Grades & Exams`):** `CourseExamMatchRules` links Moodle courses to Gezer exam rows, Mobitti hours/rooms, and BGU4U fallback grades/distributions via 8-digit digit-containment matching, retake semester scoping, and safe normalized title fallback. `ExamSyncCoordinator` shares a single-flight 5-min Gezer/Mobitti and 15-min BGU4U staleness TTL across `ExamsScreen`, `CourseHub`, and `Grades & Exams`.

## Notification scope

The custom course selection applies only to Moodle announcement checks. Gezer requests and grade settings remain independent.
