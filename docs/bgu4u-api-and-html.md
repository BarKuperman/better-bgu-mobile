# BGU4U / APEX Student Portal (Grades, JSON Distribution & Transcript) API & HTML Reference

This document describes the HTTP endpoints, Oracle APEX 20.2 authentication/session lifecycle, HTML/JSON structures, and 2-step Oracle Reports PDF protocol for Ben-Gurion University's **Student Information Portal** (`bgu4u22.bgu.ac.il` + `reports4u22.bgu.ac.il`), live-verified for **Better BGU Mobile**.

---

## 1. Server Overview & Platform Stack

| Property | Value |
| :--- | :--- |
| Portal Base URL | `https://bgu4u22.bgu.ac.il/apex/` (`/apex/10g/r/<app>/<page>` and `/apex/f?p=...`) |
| Portal Platform | **Oracle APEX `20.2.0.00.20`**, Universal Theme 42 (`theme_42/1.6`), Oracle JET `9.1.0` |
| Portal Encoding & Direction | **`UTF-8`**, `lang="he" dir="rtl"` (`Content-Type: text/html;charset=utf-8`) |
| Reports Base URL | `https://reports4u22.bgu.ac.il/` |
| Reports Stack | PHP `8.5.12` launcher (`GeneratePDF.php`) → Oracle Reports (`POST /reports/rwservlet`) |
| Reports Server Name | `aristo4stu419c` |
| Legacy Course Catalog Link | `https://bgu4u.bgu.ac.il/pls/scwp/!app.gate?app=ann&lang=he` |

### Key Architectural Discovery
- **Per-course exam & official final grades** live in HTML/AJAX on **`f_kiosk1009` Page `22`** (`הציונים שלי`), one course at a time. There is **no multi-course HTML grades/GPA table** in `f_kiosk1009`.
- **Grade distribution (`התפלגות ציונים`) has TWO endpoints:**
  1. **Native JSON + HTML Stats (`f_kiosk1009` Page `35` — `התפלגויות`, recommended primary):** Accessible directly from Page `22`'s exam table (`table#my_published_grades` cols 5 & 6) via `GET /apex/f?p=1009:35:<SESSION>::NO::P35_EXAM,P35_TYPE:<EXAM_ID>,<TYPE>` (**no `cs=` checksum required**). Renders course metadata + `ממוצע` + `סטיית תקן` in HTML and fetches histogram buckets (`0-55` .. `94<`) as **pure JSON** via Oracle JET `POST /apex/wwv_flow.ajax` (`application/json`).
  2. **Official Registrar PDF (`SCRR016w` on `reports4u22.bgu.ac.il`, secondary/fallback):** Accessible from Page `22` (`#P22_ARISTO_STATISTICS`) and Page `3` (`התפלגות ציונים בקורס`). Covers combined "all examinees so far" (`grade=5`), Moed A (`1`), Moed B (`2`), older courses before `15.8.21`, and courses without lecturer-published rows on Page `22`.
- **Full multi-course academic transcript & GPA** is an **Oracle Reports PDF** (`SCRR031W` Hebrew / `SCRRE31W` English) launched from **`f_kiosk1009` Page `16`**.

---

## 2. Authentication & Oracle APEX Session Lifecycle

BGU4U uses an **independent Oracle APEX session** (`session=<SID>` / `p_instance` + APEX cookies) separate from Moodle (`MoodleSession`) and Gezer (`PHPSESSID`). Use a dedicated isolated `OkHttpClient` and encrypted cookie jar.

### 2.1 Login Page (`f_login1004`, Page `101`)
- **Entry URL:** `GET https://bgu4u22.bgu.ac.il/apex/10g/r/f_login1004/login_desktop?p_lang=`
- **Title / Heading:** `מסך הזדהות` / `שירותי מידע לסטודנטים`
- **Form:** `<form id="wwvFlowForm" name="wwv_flow" action="wwv_flow.accept" method="post">`

#### Visible Form Inputs
Reuses the exact same 3 credentials already stored encrypted in `CredentialStore` for Moodle + Gezer:

| Field ID / Name | Type | Placeholder | Meaning |
| :--- | :--- | :--- | :--- |
| `P101_X1` | `text` | `שם משתמש` | BGU username |
| `P101_X2` | `password` | `סיסמה` | BGU password |
| `P101_X3` | `text` | `תעודת זהות` | Israeli ID / Passport (`ID`) |

#### Hidden APEX Inputs
The login `<form>` renders 15 hidden inputs required by Oracle APEX 20.2 submission:
- APEX routing/protection fields: `p_flow_id` (`#pFlowId`), `p_flow_step_id` (`#pFlowStepId`), `p_instance` (`#pInstance`), `p_page_submission_id` (`#pPageSubmissionId`), `p_request` (`#pRequest`), `p_reload_on_submit` (`#pReloadOnSubmit`), `#pSalt` *(id-only, no `name` attribute)*, `#pPageFormRegionChecksums`, `#pPageItemsRowVersion`, `#pPageItemsProtected`
- Page/App items: `P0_PERSON`, `P0_DEVICE`, `P0_LANG`, `P101_PATH` (plus `<input type="hidden" data-for="...">`)

#### Login Submit Mechanics
- Submit button: `<button id="P101_LOGIN" type="button" onclick="apex.submit({request:'P101_LOGIN',validate:true});">כניסה</button>`
- Because `#pSalt` has no `name` attribute (standard APEX 18+/20.2 JSON-submit mode), `apex.submit()` posts to `POST https://bgu4u22.bgu.ac.il/apex/wwv_flow.accept` (`application/x-www-form-urlencoded; charset=UTF-8`) with:
  - `p_flow_id`, `p_flow_step_id`, `p_instance`, `p_page_submission_id`, `p_reload_on_submit`
  - `p_json`: JSON object containing `salt`, `request: "P101_LOGIN"`, and `pageItems` (`itemsToSubmit` array of `{"n":"P101_X1","v":"..."}` etc., plus `protected`, `rowVersion`, `formRegionChecksums`).
- On success, APEX redirects to the Portal Home:
  `https://bgu4u22.bgu.ac.il/apex/10g/r/f_login1004/home?session=<SESSION_ID>` (`דף הבית`).

### 2.2 Cross-App Sessions & Session State Protection (`cs=`)
- The `session=<SESSION_ID>` (`p_instance`) created in `f_login1004` is shared directly with `f_kiosk1009` (App `1009`, `מידע אקדמי`).
- Most parameterized pages (e.g., Pages `3`, `16`, `22`) enforce APEX Session State Protection (`cs=<CHECKSUM>`). Follow rendered `<a href>` links from the portal HTML (`f_login1004/home` → `f_kiosk1009/home` → sidebar links) and `302` Post-Redirect-Get (PRG) redirects from `wwv_flow.accept` rather than hand-forging `cs=`.
- **Exception:** Page `35` (`התפלגויות`) does **not** require a `cs=` checksum (§5.1).

### 2.3 Verified Session Expiration Signals
- **`bgu4u22.bgu.ac.il` (APEX):** Requests with an expired session redirect to `/apex/10g/r/f_kiosk1009/login_desktop?session=<NEW_SESSION>` displaying `BGU-1202 : אירעה שגיאה במערכת, אנא התחבר מחדש.`
- **`reports4u22.bgu.ac.il` (`GeneratePDF.php`):** Requests using an expired `p_key` return plain text `Session expired...` (no `<form>` / no redirect to `/reports/rwservlet`), confirming `p_key` is bound to the live APEX session lifetime.
- **Recovery rule:** On either signal, run single-flight silent re-login via `f_login1004/login_desktop` → `wwv_flow.accept`, re-extract `session` / `p_key`, and retry once.

---

## 3. Portal Navigation Map

### 3.1 Portal Home Cards (`f_login1004/home`)
Rendered as `a.a-CardView-fullLink`:

| Hebrew Label | Target Path | Purpose |
| :--- | :--- | :--- |
| **`מידע אקדמי`** | `/apex/10g/r/f_kiosk1009/home?session=<SID>` | **Main academic portal (grades, distribution, transcript)** |
| `שכר לימוד ותשלומים מקוונים` | `/apex/10g/r/f_bi1007/home?session=<SID>` | Tuition & payments *(do not automate)* |
| `תמיכה וטיפול בסטודנטים` | `/apex/10g/r/f_dk_srv1120/home?dk_scholar_dorms_flag=1&session=<SID>` | Student support |
| `מלגות וסיוע כלכלי` | `/apex/10g/r/f_dk_srv1120/home?dk_scholar_dorms_flag=2&session=<SID>` | Scholarships |
| `מתחמי המגורים` | `/apex/10g/r/f_dk_srv1120/home?dk_scholar_dorms_flag=3&session=<SID>` | Dormitories |

### 3.2 `f_kiosk1009` Pages (App `1009`)
`f_kiosk1009/home` (`פרטים אישיים`) displays only personal contact details (no grade or GPA widgets). Key pages in the sidebar tree (`widget.treeView`) and linked views:

| Group | Page | Hebrew Label | URL Pattern | Notes |
| :--- | :---: | :--- | :--- | :--- |
| `מידע על קורסים` | **`22`** | **`הציונים שלי`** | `/apex/10g/r/f_kiosk1009/22?p0_lang=he&session=<SID>&cs=<CS>` | **Per-course exam/final grades HTML + links to Page `35` & `SCRR016w`** |
| *(via Page 22)* | **`35`** | **`התפלגויות`** | `/apex/f?p=1009:35:<SID>::NO::P35_EXAM,P35_TYPE:<EXAM_ID>,<TYPE>` | **Interactive JSON histogram + HTML mean/std dev (no `cs=`)** |
| `מידע על קורסים` | **`3`** | **`התפלגות ציונים בקורס`** | `/apex/10g/r/f_kiosk1009/3?p0_lang=he&session=<SID>&cs=<CS>` | **Standalone registrar grade distribution PDF (`SCRR016w`)** |
| `מידע אקדמי` | **`16`** | **`תקציר רשומה אקדמית (גליון ציונים)`** | `/apex/10g/r/f_kiosk1009/16?p0_lang=he&session=<SID>&cs=<CS>` | **Full transcript & GPA PDF (`SCRR031W` / `SCRRE31W`)** |
| `מידע אקדמי` | `5` | `תדפיס רישום לקורסים` | `.../f_kiosk1009/5?...` | Course registration printout (PDF launcher) |
| `מידע אקדמי` | `6`, `32`, `38`, `30`, `15` | Studies certificate, registration windows, schedule, thesis, exemptions | `.../f_kiosk1009/<N>?...` | `15` is state-changing *(read-only safety)* |
| `מידע על בחינות` | `26`, `24`, `31`, `25`, `18` | Exam seat, exam schedule printout, moed B reg/printout, extra time | `.../f_kiosk1009/<N>?...` | `31`, `18` are state-changing *(read-only safety)* |
| `חרבות ברזל` | `27` | `בחירת קורס עובר בינארי` | `.../f_kiosk1009/27?...` | Legacy Summer 2022–2023 binary-pass selection *(do not automate)* |

---

## 4. Per-Course Grades (`f_kiosk1009`, Page `22` — `הציונים שלי`)

**Entry URL:** `https://bgu4u22.bgu.ac.il/apex/10g/r/f_kiosk1009/22?p0_lang=he&session=<SID>&cs=<CS>`

### 4.1 Filter Inputs & Course Number Format

| Control Selector | Type | Values & Format |
| :--- | :--- | :--- |
| `select#P22_YEAR` | `<select>` | Academic year `"1998"`..`"2027"` (label e.g. `2026-תשפ"ו`) |
| `select#P22_SEMESTER` | `<select>` | `"1"` (`1-סתו`), `"2"` (`2-אביב`), `"3"` (`3-קייץ`) |
| `select#P22_COURSE_LIST` | `<select>` | Dotted 3-part key **`<dep>.<deg_level>.<course>`**, e.g. `101.1.2031` (`<course name>`) |
| `P22_COURSE_DEP`, `P22_COURSE_DEG_LEVEL`, `P22_COURSE`, `P22_INSTITUTION` | hidden | Split components (e.g. `101`, `1`, `2031`, `0`) populated via AJAX when `P22_COURSE_LIST` changes |
| `P22_SHOW_REGION` | hidden | `"1"` after submit; controls visibility of the results table |
| `button#P22_SUBMIT` | button | `הצג` — submits page via `wwv_flow.accept` |

> **Course code mapping with Moodle & Gezer:** BGU's dotted key `<dep>.<deg_level>.<course>` concatenates directly to the 8-digit course number used in Gezer (`מס' קורס`) and Moodle (`shortname`/`fullname`): e.g. `101.1.2031` ↔ `10112031` (`3` digits department + `1` digit degree level + `4` digits course code).

### 4.2 Cascading AJAX Endpoints (`POST /apex/wwv_flow.ajax`)
Dropdown changes send `POST https://bgu4u22.bgu.ac.il/apex/wwv_flow.ajax` with `Content-Type: application/x-www-form-urlencoded; charset=UTF-8` and `X-Requested-With: XMLHttpRequest`:

1. **Course List for Year + Semester (`P22_YEAR` or `P22_SEMESTER` change):**
   Returns cascading LOV JSON (~708 B request):
   ```json
   {
     "values": [
       { "d": "&#x05E7;&#x05D5;&#x05E8;&#x05E1; &#x05D0;", "r": "101.1.2031" },
       { "d": "&#x05E7;&#x05D5;&#x05E8;&#x05E1; &#x05D1;", "r": "202.1.1041" }
     ],
     "default": null
   }
   ```
   - `d` is HTML-entity-encoded Hebrew display text (decode entities before rendering with `BidiText`).
   - `r` is the `<dep>.<deg_level>.<course>` return value.

2. **Course Selection Dynamic Actions (`P22_COURSE_LIST` change — 2 calls):**
   - **Call 1** (~754–763 B request) splits the selected course into hidden items:
     ```json
     {
       "item": [
         { "id": "P22_COURSE", "value": "2031" },
         { "id": "P22_COURSE_DEG_LEVEL", "value": "1" },
         { "id": "P22_COURSE_DEP", "value": "101" },
         { "id": "P22_INSTITUTION", "value": "0" }
       ]
     }
     ```
   - **Call 2** (~521–582 B request) fetches the **official registrar final grade** for `P22_FINAL_GRADE` without needing a full page submit:
     ```json
     { "value": "  85" }
     ```
     Other observed formats: `{"value":" 92"}` (note leading spaces — always `trim()`), or `{"value":"ציון טרם פורסם"}` when unpublished.

### 4.3 Full Course View Submit (`#P22_SUBMIT` PRG Redirect)
Clicking `button#P22_SUBMIT` (`הצג`) posts to `wwv_flow.accept` and `302`-redirects to:
```text
GET /apex/10g/r/f_kiosk1009/22
  ?p22_show_region=1
  &p22_year=2026
  &p22_semester=1
  &p22_course_list=101.1.2031
  &p22_course_dep=101
  &p22_course_deg_level=1
  &p22_course=2031
  &p22_institution=0
  &p22_term=5
  &p22_final_grade=%20%2085
  &session=<SESSION_ID>
  &cs=<NEW_CHECKSUM>
```

### 4.4 Rendered DOM Structure (`p22_show_region=1`)
- **Main Container:** `#R1376860445350178388` (`#R1376860445350178388_heading`: `הציונים שלי`)
- **Info Banner:** `#R147385861215855410` (notes that lecturer-reported exam rows cover grades published after `15.8.21` only)
- **Filter Region:** `#R147386852650855420`

#### Exam Grades Table (`table#my_published_grades`)
Wrapped in `div#my_published_grades`, headers in `thead th.u-tL[data-colstart="1..7"]`:

- **Ungraded / ongoing courses:** Enrolled current-semester courses appear in `P22_COURSE_LIST` (which strictly lists the student's own enrolled courses for the selected year/semester; years without enrollment return `{"values":[],"default":null}`). Submitting an ungraded course renders `<div class="nodatafound">לא קיים מידע עבור הקורס המבוקש</div>` inside `#my_published_grades` (no `<table>` rows, no `<EXAM_ID>` links) and omits `#R1376860763704183642`.

| Col (`data-colstart`) | Hebrew Header | Example Values / Markup | Parsing Notes |
| :---: | :--- | :--- | :--- |
| `1` | `מועד` | `1(א')`, `2(ב')` | Exam moed number + Hebrew letter |
| `2` | `תאריך בחינה/עבודה` | `01/02/2026` | **`dd/MM/yyyy`** (slash-separated, unlike Gezer's `dd.MM.yyyy`) |
| `3` | `ציון בחינה/עבודה כפי שדווח ע"י המרצה` | `85`, `84.5`, *(empty)* | Supports integers and decimals |
| `4` | `ציון סופי כפי שדווח ע"י המרצה` | `88`, `91`, *(empty)* | Lecturer-reported course final grade for this moed |
| `5` | `התפלגות ציוני בחינה/עבודה כפי שהוזנו ע"י המרצה` | `<a href="javascript:$.event.trigger('DAEvent', [['<EXAM_ID>',1]]);">התפלגות ציוני בחינה/עבודה</a>` | Extract `<EXAM_ID>` → opens **Page `35`** with `P35_TYPE=1` (§5). Anchor text is empty when unavailable. |
| `6` | `התפלגות ציונים סופיים כפי שהוזנו ע"י המרצה` | `<a href="javascript:$.event.trigger('DAEvent', [['<EXAM_ID>',2]]);">התפלגות ציונים סופיים</a>` | Extract `<EXAM_ID>` → opens **Page `35`** with `P35_TYPE=2` (§5). Anchor text is empty when unavailable. |
| `7` | `הערת מרצה` | `<a href="javascript:alert('...');">` | Lecturer note (often empty `alert('')`) |

#### Official Final Grade & Registrar PDF Region (`#R1376860763704183642`)
Hidden when no official final grade is published (`ציון טרם פורסם`). When visible:
- **Heading:** `#R1376860763704183642_heading` — `ציונים סופיים בקורס כפי שמדווח במערכת מנהל תלמידים`
- **Official Final Grade:** `span#P22_FINAL_GRADE.display_only.apex-item-display-only` (e.g. `"  85"`, `" 92"` — `trim()` required)
- **Distribution Scope Radio (`#P22_TERM`):**
  - `P22_TERM_0` = `"5"` — `כלל הנבחנים עד כה` (all examinees so far)
  - `P22_TERM_1` = `"1"` — `נבחני מועד א'` (Moed A examinees)
  - `P22_TERM_2` = `"2"` — `נבחני מועד ב'` (Moed B examinees)
- **Registrar PDF Button:** `button#P22_ARISTO_STATISTICS.t-Button.openPdf` — fires **0 XHR requests** and directly opens `reports4u22.bgu.ac.il/GeneratePDF.php?...` (§6.2) using `p_key` embedded in the page's `<script>` block on load.

---

## 5. JSON Grade Distribution (`f_kiosk1009`, Page `35` — `התפלגויות`)

This is the **primary native-friendly grade distribution endpoint** backing the `התפלגות ציוני בחינה/עבודה` and `התפלגות ציונים סופיים` links in Page `22`'s `table#my_published_grades`.

### 5.1 URL & Navigation (No `cs=` Checksum Required)
```text
GET https://bgu4u22.bgu.ac.il/apex/f?p=1009:35:<SESSION>::NO::P35_EXAM,P35_TYPE:<EXAM_ID>,<TYPE>
```

| Parameter | Values | Meaning |
| :--- | :--- | :--- |
| `<SESSION>` | Active APEX `p_instance` | Shared session ID from `f_login1004` / `f_kiosk1009` |
| `P35_EXAM` | Numeric exam sitting ID (e.g. `1000001`) | Sequential DB ID extracted from Page `22` `DAEvent` link `[['<EXAM_ID>',<TYPE>]]` |
| `P35_TYPE` | `1` or `2` | `1` = Exam/assignment grades (`התפלגויות ציוני בחינה/עבודה`), `2` = Final course grades (`התפלגויות ציונים סופיים`) |

- **No `cs=` checksum is required** on Page `35`, and **no intermediate `wwv_flow.ajax` call is needed** on Page `22` before navigating to Page `35`.
- **Moed accessibility:** Navigating to a Moed 2 `P35_EXAM` ID returns the Moed 2 distribution and statistics even when the logged-in student has no grade for Moed 2.

### 5.2 Rendered HTML Metadata & Summary Statistics
Page `35` renders metadata and summary statistics directly in the initial HTML response (title: `התפלגויות`, main region: `#R2220935614460118283`):

| Selector | Label | Example Value | Scope |
| :--- | :--- | :--- | :--- |
| `#R2220935614460118283_heading` | *(Region heading)* | `התפלגויות ציוני בחינה/עבודה` / `התפלגויות ציונים סופיים` | Both |
| `#P35_COURSE_DETAILS` | `שם הקורס` | `101.1.2031-<course name>  (מועד 1)` | Both |
| `#P35_EXAM_DATE` | `תאריך בחינה` | `01/02/2026` (`dd/MM/yyyy`) | Both |
| `#P35_SYSDATE` | `הנתונים נכונים לתאריך` | `01/03/2026` (`dd/MM/yyyy`) | Both |
| `#P35_AVG_1` *(in `#R999605043862569440`)* | `ממוצע` | `78.50` | `P35_TYPE=1` only |
| `#P35_STD_1` *(in `#R999605043862569440`)* | `סטיית תקן` | `12.40` | `P35_TYPE=1` only |
| `#P35_AVG_FINAL_1` *(in `#R999605584606569445`)* | `ממוצע` | `81.20` | `P35_TYPE=2` only |
| `#P35_STD_FINAL_1` *(in `#R999605584606569445`)* | `סטיית תקן` | `11.85` | `P35_TYPE=2` only |

- Hidden page items inside `#R2220935614460118283`: `P35_COURSE_LIST`, `P35_SEMESTER`, `P35_YEAR`, `P35_COURSE_DEP`, `P35_COURSE_DEG_LEVEL`, `P35_COURSE`, `P35_TEXT`, `P35_EXAM`, `P35_TYPE`.
- Chart container: `#R999602730319569417` → `#R999602730319569417_jet` (Oracle JET Bar Chart, title `"ציונים"`, Y-axis `"מספר תלמידים"`, X-axis `"תחום ציונים"`).
- Back button: `button#B991061748565704471` (`חזרה`) redirects to `/apex/10g/r/f_kiosk1009/22?session=<SESSION>`.
- Median, pass/fail counts, and total examinee count are **not** rendered as separate DOM fields (derive total examinees and pass rate directly from the JSON histogram items below).

### 5.3 Oracle JET Chart JSON Endpoint (`POST /apex/wwv_flow.ajax`)
On page load, Page `35` fires two `POST https://bgu4u22.bgu.ac.il/apex/wwv_flow.ajax` XHRs (the first is a 559-byte DA call returning an empty `200 OK`; the second is the Oracle JET chart data endpoint):

- **Endpoint:** `POST https://bgu4u22.bgu.ac.il/apex/wwv_flow.ajax`
- **Request Headers:**
  - `Content-Type: application/x-www-form-urlencoded; charset=UTF-8`
  - `Accept: application/json, text/javascript, */*; q=0.01`
  - `X-Requested-With: XMLHttpRequest`
  - `Origin: https://bgu4u22.bgu.ac.il`
  - `Referer: https://bgu4u22.bgu.ac.il/apex/f?p=1009:35:<SESSION>::NO::P35_EXAM,P35_TYPE:<EXAM_ID>,<TYPE>`
- **Request Body (`~290` bytes):** Standard Oracle APEX JET Chart plugin AJAX form (`p_flow_id=1009`, `p_flow_step_id=35`, `p_instance=<SESSION>`, `p_request=PLUGIN=<ajaxIdentifier>`, `p_json={"salt":"...","pageItems":...}`), where `<ajaxIdentifier>` and `pSalt` are parsed from the Page `35` HTML `<script>` (`apex.widget.jetChart` / `#R999602730319569417`).
- **Response (`200 OK`, `Content-Type: application/json`, `Cache-Control: no-store`):**
  ```json
  {
    "series": [
      {
        "name": "התפלגות ציונים",
        "assignedToY2": "off",
        "color": "#C05802",
        "displayInLegend": "auto",
        "items": [
          { "id": "1", "value": 18, "color": "#C05802", "name": "0-55", "labelPosition": "none" },
          { "id": "2", "value": 4, "color": "#C05802", "name": "56-59", "labelPosition": "none" },
          { "id": "3", "value": 12, "color": "#C05802", "name": "60-64", "labelPosition": "none" },
          { "id": "4", "value": 20, "color": "#C05802", "name": "65-69", "labelPosition": "none" },
          { "id": "5", "value": 28, "color": "#C05802", "name": "70-74", "labelPosition": "none" },
          { "id": "6", "value": 22, "color": "#C05802", "name": "75-79", "labelPosition": "none" },
          { "id": "7", "value": 25, "color": "#C05802", "name": "80-84", "labelPosition": "none" },
          { "id": "8", "value": 15, "color": "#C05802", "name": "85-89", "labelPosition": "none" },
          { "id": "9", "value": 10, "color": "#C05802", "name": "90-94", "labelPosition": "none" },
          { "id": "10", "value": 6, "color": "#C05802", "name": "94<", "labelPosition": "none" }
        ]
      }
    ],
    "groups": [
      { "name": "0-55", "drilling": "off" },
      { "name": "56-59", "drilling": "off" },
      { "name": "60-64", "drilling": "off" },
      { "name": "65-69", "drilling": "off" },
      { "name": "70-74", "drilling": "off" },
      { "name": "75-79", "drilling": "off" },
      { "name": "80-84", "drilling": "off" },
      { "name": "85-89", "drilling": "off" },
      { "name": "90-94", "drilling": "off" },
      { "name": "94<", "drilling": "off" }
    ]
  }
  ```

### 5.4 Histogram Parsing & Client-Side Normalization Rules
- **Canonical 10 BGU buckets:** `["0-55", "56-59", "60-64", "65-69", "70-74", "75-79", "80-84", "85-89", "90-94", "94<"]` (note `"94<"` represents `95–100` in RTL display).
- **Zero-count buckets are omitted by the server:** If no student scored in a range (e.g., `56-59`), the API omits that item and renumbers remaining `id`s (`"1"`..`"9"`). Always key by `item.name` and backfill missing canonical buckets with `0` for consistent chart rendering.
- **Derived stats:**
  - `totalExaminees = items.sumOf { it.value }`
  - `failCount = items.firstOrNull { it.name == "0-55" }?.value ?: 0`
  - `passRate = (totalExaminees - failCount) / totalExaminees.toDouble()` (when `totalExaminees > 0`)
- **Student bucket highlighting:** The JSON response does **not** highlight the student's own grade (all bars return `#C05802`). Highlight the student's bucket locally by mapping their grade from Page `22` / Gezer onto the canonical ranges.

---

## 6. Official Registrar Grade Distribution PDF (`SCRR016w`)

For combined "all examinees so far" (`grade=5`), courses prior to `15.8.21`, or courses without lecturer-published rows on Page `22`, BGU also provides an **Oracle Reports PDF (`SCRR016w`)** via `reports4u22.bgu.ac.il`.

### 6.1 Portal Entry Points
1. **From `f_kiosk1009` Page `22` (`הציונים שלי`):** Select `P22_TERM` (`5`/`1`/`2`) and trigger `#P22_ARISTO_STATISTICS`.
2. **From `f_kiosk1009` Page `3` (`התפלגות ציונים בקורס`):**
   - URL: `https://bgu4u22.bgu.ac.il/apex/10g/r/f_kiosk1009/3?p0_lang=he&session=<SID>&cs=<CS>`
   - Inputs:
     - `select#P3_YEAR` (30 options: `2027-תשפ"ז` down to `1998-תשנ"ח`)
     - `select#P3_SEMESTER` (`1`=סתו, `2`=אביב, `3`=קייץ)
     - `select#P3_INSTITUTION`: `0` (BGU), `4` (Eilat), `6` (Arava), `2` (Achva), `1` (Sapir)
     - `P3_TERM`: `5` (all), `1` (Moed A), `2` (Moed B)
     - `select#P3_COURSE_LIST` (`<dep>.<deg_level>.<course>` — **scoped strictly to the logged-in student's own enrolled courses** for the chosen year/semester) + hidden `P3_COURSE_DEP`, `P3_COURSE_DEG_LEVEL`, `P3_COURSE`, `P3_DUMMY`
     - Submit button `button#P3_URL` → redirects to Page `3` with `request=NEWWINDOW` and opens `GeneratePDF.php`.
   - **Empty-report PDF signal:** When no published distribution exists for a queried `(year, semester, course)` combination, `/reports/rwservlet` still returns `HTTP 200` `application/pdf`, but with a `1,910`-byte blank PDF (versus `~40–42 KB` for a populated distribution PDF). Keep client queries scoped to courses/semesters surfaced by the student's own portal dropdowns (`P22_COURSE_LIST` / `P3_COURSE_LIST`).

### 6.2 `GeneratePDF.php` URL Schema (`SCRR016w`)
Note that `GeneratePDF.php` uses **slash-delimited (`/` instead of `&`) query parameters** and wraps department, degree level, course, and group values in `*<VALUE>@`:

```text
GET https://reports4u22.bgu.ac.il/GeneratePDF.php?server=aristo4stu419c/report=SCRR016w/p_key=<HEX_KEY>/p_year=<YEAR>/p_semester=<SEMESTER>/out_institution=<INST>/grade=<TERM>/list_department=*<DEP>@/list_degree_level=*<DEG_LEVEL>@/list_course=*<COURSE>@/LIST_GROUP=*@/P_FOR_STUDENT=1
```

| Parameter | Example | Meaning |
| :--- | :--- | :--- |
| `server` | `aristo4stu419c` | Oracle Reports server instance |
| `report` | `SCRR016w` | Course grade distribution report definition |
| `p_key` | `<HEX_KEY>` | 32-char uppercase hex session/student key (16 ASCII bytes), identical across Pages 22, 3, and 16 in the same session |
| `p_year` | `2026` | Academic year |
| `p_semester` | `1` | `1` = Fall (סתו), `2` = Spring (אביב), `3` = Summer (קיץ) |
| `out_institution` | `0` | `0` = BGU, `1` = Sapir, `2` = Achva, `4` = Eilat, `6` = Arava |
| `grade` | `5` | `5` = All examinees, `1` = Moed A, `2` = Moed B |
| `list_department` | `*101@` | Department code wrapped in `*...@` |
| `list_degree_level` | `*1@` | Degree level wrapped in `*...@` |
| `list_course` | `*2031@` | 4-digit course code wrapped in `*...@` |
| `LIST_GROUP` | `*@` | Wildcard for all groups |
| `P_FOR_STUDENT` | `1` | Student-facing report flag |

> **Direct Fetch Advantage:** Opening `GeneratePDF.php` directly in a fresh context with **no `bgu4u22` `Referer`** succeeded (`200 OK`) and produced the PDF. Once the client extracts `p_key` once per session from Page `22`, `3`, or `16` HTML, it can request `SCRR016w` directly for any `(year, semester, institution, grade, dep, deg_level, course)`.

---

## 7. Full Academic Transcript & GPA (`f_kiosk1009`, Page `16` — `SCRR031W` / `SCRRE31W`)

**Entry URL:** `https://bgu4u22.bgu.ac.il/apex/10g/r/f_kiosk1009/16?p0_lang=he&session=<SID>&cs=<CS>`

Page 16 contains only region `#R173248487656558211` (no HTML grade table):

| Control | Values | Effect |
| :--- | :--- | :--- |
| `select#P16_DEGREE` | `"1"`, ... (e.g. `<degree title>`) | Maps to `P_STUDENT_DEGREE` |
| `P16_TERMS` radio | `P16_TERMS_0` (`1` = `כולל ציונים למועדים`), `P16_TERMS_1` (`0` = `לא כולל ציונים למועדים`) | Maps to `p_terms` |
| `P16_ENG_HEB` radio | `P16_ENG_HEB_0` (English), `P16_ENG_HEB_1` (Hebrew) | Selects `SCRRE31W` (EN) vs `SCRR031W` (HE) |
| `button#P16_URL.openPdf` | `onclick="apex.submit({request:'P16_URL',validate:true});"` | Redirects with `request=NEWWINDOW` and opens `GeneratePDF.php` |

### `GeneratePDF.php` URL Schema (Transcript)
```text
GET https://reports4u22.bgu.ac.il/GeneratePDF.php?server=aristo4stu419c/report=<SCRR031W|SCRRE31W>/p_key=<HEX_KEY>/p_terms=<0|1>/P_STUDENT_DEGREE=<DEGREE_NUM>
```

---

## 8. Two-Step Oracle Reports PDF Protocol (`reports4u22.bgu.ac.il`)

Both `SCRR016w` (registrar grade distribution) and `SCRR031W` / `SCRRE31W` (academic transcript) follow the same 2-step HTTP flow:

### Step 1 — Fetch Auto-Submit Launcher Form
- **Request:** `GET https://reports4u22.bgu.ac.il/GeneratePDF.php?<slash-delimited params>`
- **Verified Response:** `HTTP 200 OK`, `Content-Type: text/html; charset=UTF-8`, `X-Powered-By: PHP/8.5.12`
  - Response size: `~1534` bytes (`SCRR016w`) / `~1090` bytes (`SCRR031W`)
  - Body: lightweight HTML page containing an auto-submitting `<form>` targeting `https://reports4u22.bgu.ac.il/reports/rwservlet`.

### Step 2 — POST Form to Oracle Reports Servlet
- **Request:**
  - `POST https://reports4u22.bgu.ac.il/reports/rwservlet`
  - `Content-Type: application/x-www-form-urlencoded`
  - `Origin: https://reports4u22.bgu.ac.il`
  - `Referer: <exact GeneratePDF.php URL from Step 1>`
  - Body: form inputs parsed from Step 1 (`~292` bytes for `SCRR016w`, `~160` bytes for `SCRR031W`)
- **Verified Response:**
  - `HTTP 200 OK`
  - `Content-Type: application/pdf` (served inline without `Content-Disposition: attachment`)
  - Verified sizes: `~40 KB` (`SCRR016w`), `~100+ KB` (`SCRR031W`, varies by course history)
- **Client Validation Guards:**
  - Enforce strict same-origin check (`https://reports4u22.bgu.ac.il`) on the parsed Step 1 `<form action>` before POSTing `p_key`.
  - Verify `Content-Type` contains `application/pdf` (case-insensitively) and validate leading `%PDF-` magic bytes before caching or opening (reject HTML error pages).

---

## 9. Security, Privacy & Read-Only Safety Invariants

- **Isolated client & encrypted session storage:** Keep `bgu4u22.bgu.ac.il` and `reports4u22.bgu.ac.il` traffic on an isolated OkHttp client (`followSslRedirects(false)`, HTTPS-only) with `EncryptedCookiePersistence`, completely separate from Moodle's session/WAF circuit breaker and Gezer's `PHPSESSID`.
- **Reuse existing `CredentialStore`:** `P101_X1`, `P101_X2`, and `P101_X3` match the username, password, and `ID` already encrypted with Android Keystore AES-256-GCM.
- **Sensitive token & PII redaction:** Treat `p_key`, `session`, `cs`, `pSalt`, `P101_X2`, `P101_X3`, APEX cookies, and transcript PDFs as sensitive student data — add redaction patterns to `LogRedactor`, never log them, and delete cached PDFs on sign-out.
- **Strictly read-only:** Never submit state-changing portals (`f_bi1007` tuition, Page `15` exemptions, Page `18` extra time, Page `27` binary pass, Page `31` Moed B registration).

---

## 10. Remaining Items to Capture on First OkHttp Spike

Because the browser sandbox redacts cookies, strips executable `<script>` blocks, omits HTTP POST bodies/`document` response bodies in network logs, and renders inline PDFs inside Chromium's extension viewer, verify these concrete details during the first OkHttp integration spike:

1. **Exact `wwv_flow.accept` & `wwv_flow.ajax` POST payloads (Pages `101`, `22`, `35`):**
   - Inspect raw `<script>` blocks from `GET login_desktop`, `GET f_kiosk1009/22`, and `GET /apex/f?p=1009:35:...` via OkHttp to capture:
     - Exact `p_json` keys for `P101_LOGIN` and `P22_SUBMIT`.
     - Exact `p_request=PLUGIN=<ajaxIdentifier>` extraction patterns for:
       1. Page `22` `P22_COURSE_LIST` cascading LOV & `P22_FINAL_GRADE` dynamic action.
       2. Page `35` Oracle JET Chart (`#R999602730319569417` / `apex.widget.jetChart`) JSON endpoint.
   - Confirm exact login error HTML signals (wrong credentials vs. expired APEX session redirect) and APEX cookie names (`ORA_WWV_APP_*`).
2. **`p_key` extraction location (for PDF fallback / transcript):**
   - Confirm the exact JS/HTML pattern in `f_kiosk1009/22`, `/3`, and `/16` where `p_key=<32-hex>` is embedded.
3. **`GeneratePDF.php` `<form>` inputs:**
   - Inspect the 1.1–1.5 KB HTML returned by `GET GeneratePDF.php?...` to confirm parsing `<form> input[type=hidden]` dynamically suffices.
4. **Transcript PDF text extraction (`SCRRE31W` / `SCRR031W`):**
   - Check whether `SCRRE31W` (English) provides clean extractable text for GPA, cumulative credits, and full multi-semester course grade history without visual-order Hebrew bidi issues.
