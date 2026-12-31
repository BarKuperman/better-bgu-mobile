# BGU4U / APEX Student Portal (Grades, Distribution & Transcript) API & HTML Reference

This document describes the HTTP endpoints, TLS certificate chain, Oracle APEX 20.2 authentication/session lifecycle, HTML/JSON structures, and 2-step Oracle Reports PDF extraction formats for Ben-Gurion University's **Student Information Portal** (`bgu4u22.bgu.ac.il` + `reports4u22.bgu.ac.il`), live-verified for **Better BGU Mobile**.

---

## 1. Server Overview, TLS & Platform Stack

| Property | Value |
| :--- | :--- |
| Portal Base URL | `https://bgu4u22.bgu.ac.il/apex/` (`/apex/10g/r/<app>/<page>` and `/apex/f?p=...`) |
| Portal Platform | **Oracle APEX `20.2.0.00.20`**, Universal Theme 42 (`theme_42/1.6`), Oracle JET `9.1.0` |
| Portal Edge / WAF | F5 BIG-IP (`BIGipServerp_bgu4u22`) + **F5 BIG-IP ASM WAF** (`TS010fd5f8`, `TS01a3854e`) |
| Portal Encoding & Direction | **`UTF-8`**, `lang="he" dir="rtl"` (`Content-Type: text/html;charset=utf-8`) |
| Reports Base URL | `https://reports4u22.bgu.ac.il/` |
| Reports Stack | PHP `8.5.12` launcher (`GeneratePDF.php`) → Oracle Reports (`POST /reports/rwservlet`) |
| Reports Server Name | `aristo4stu419c` |
| Legacy Course Catalog Link | `https://bgu4u.bgu.ac.il/pls/scwp/!app.gate?app=ann&lang=he` |

### TLS Certificate Chain (`HARICA TLS RSA Root CA 2021`)
Both `bgu4u22.bgu.ac.il:443` and `reports4u22.bgu.ac.il:443` negotiate **TLS 1.3** and serve a 3-certificate chain:
1. Leaf: `CN=*.bgu.ac.il, O=Ben-Gurion University of the Negev, ...`
2. Intermediate: `CN=GEANT TLS RSA 1, O=Hellenic Academic and Research Institutions CA, C=GR`
3. Root: **`CN=HARICA TLS RSA Root CA 2021, O=Hellenic Academic and Research Institutions CA, C=GR`** (valid `2021–2045`)

> **Android Compatibility Note (`minSdk = 26`):** `HARICA TLS RSA Root CA 2021` is present in modern desktop browsers, Windows, and Android 14+/updated Mainline Conscrypt stores, but is **absent** from Oracle JDK `cacerts` and older Android 8–13 devices without Mainline CA updates. Bundle the official public `HARICA TLS RSA Root CA 2021` certificate in `res/raw/` and trust it **only** inside a `<domain-config>` scoped to `bgu4u22.bgu.ac.il` and `reports4u22.bgu.ac.il` alongside `<certificates src="system" />` in `network_security_config.xml`.

### Key Architectural Discovery
- **Transcript PDFs (`SCRRE31W` English & `SCRR031W` Hebrew) extract cleanly via PDFBox in logical UTF-8 order!** One single `SCRRE31W` (`p_terms=1`) fetch returns **every semester, every course (including current ungraded `====` courses), credits (`נק"ז`), hours, exemptions (`*600 Exempt`), pass courses (`400 Pass`), per-moed grades (`Term One`, `Term Two`, ...), official cumulative GPA, and total credits** — eliminating any need to loop Page `22` course-by-course to load all grades. Pairing with `SCRR031W` (`p_terms=0`, also logical-order Hebrew!) provides Hebrew course & lecturer titles.
- **Grade distribution (`התפלגות ציונים`) has TWO clean sources:**
  1. **Official Registrar Distribution PDF (`SCRR016w` on `reports4u22.bgu.ac.il`):** Extracts via PDFBox (`sortByPosition = true`) into **~14 clean logical-order lines** (header, `<count> <bucket>` lines for the 10 BGU buckets, `<total> סך תלמידים`, `ממוצע <avg>`, `סטיית תקן <std>`). Supports **All Examinees (`grade=5`), Moed A (`grade=1`), and Moed B (`grade=2`)**, works for any enrolled semester/year (including pre-2021), and requires only `p_key` (available immediately on initial `GET f_kiosk1009/22`, zero Page `22` submits needed!).
  2. **Per-Exam Lecturer JSON (`f_kiosk1009` Page `35` — `התפלגויות`):** Accessible from Page `22`'s `table#my_published_grades` (`DAEvent` `<EXAM_ID>`) with **no `cs=` checksum**. Renders HTML mean/std dev and fetches the same 10-bucket histogram as JSON via Oracle JET `POST /apex/wwv_flow.ajax`, distinguishing **exam grade (`P35_TYPE=1`)** from **final course grade (`P35_TYPE=2`)** for grades published after `15.8.21`.

---

## 2. Authentication & Oracle APEX Session Lifecycle (Live-Verified)

BGU4U uses an **independent Oracle APEX session** (`BGU_SC` cookie + `session=<SID>` / `p_instance`) separate from Moodle (`MoodleSession`) and Gezer (`PHPSESSID`). Use a dedicated isolated `OkHttpClient` and `EncryptedCookiePersistence`.

### 2.1 Cookies Set on `bgu4u22.bgu.ac.il`
Verified after `GET login_desktop` and `POST wwv_flow.accept`:

| Cookie Name | Domain | Path | Flags | Role |
| :--- | :--- | :--- | :--- | :--- |
| `BGU_SC` | `bgu4u22.bgu.ac.il` | `/apex/` | `Secure`, `HttpOnly` | APEX session cookie (~32 chars) |
| `BIGipServerp_bgu4u22` | `bgu4u22.bgu.ac.il` | `/` | `Secure`, `HttpOnly` | F5 BIG-IP pool persistence |
| `TS010fd5f8` | `.bgu4u22.bgu.ac.il` | `/` | — | F5 BIG-IP ASM WAF cookie |
| `TS01a3854e` | `bgu4u22.bgu.ac.il` | `/apex/` | — | F5 BIG-IP ASM WAF cookie |

### 2.2 Login Flow (`f_login1004`, Page `101` → `POST /apex/wwv_flow.accept`)
1. **GET Login Page:** `GET https://bgu4u22.bgu.ac.il/apex/10g/r/f_login1004/login_desktop?p_lang=` (`200 OK`, `text/html;charset=utf-8`, `<base href="/apex/">`, `<form id="wwvFlowForm" action="wwv_flow.accept" method="post">`).
2. **Parse Hidden Inputs (Jsoup decodes HTML entities automatically):**
   - `p_flow_id` (`#pFlowId` = `"1004"`), `p_flow_step_id` (`#pFlowStepId` = `"101"`), `p_instance` (`#pInstance`), `p_page_submission_id` (`#pPageSubmissionId`), `p_reload_on_submit` (`#pReloadOnSubmit` = `"A"`), `#pSalt`, `#pPageItemsProtected`, `#pPageItemsRowVersion`, `#pPageFormRegionChecksums` (`&#x5B;&#x5D;` → `[]`).
   - Page items: `P0_PERSON`, `P0_DEVICE`, `P0_LANG` (`"he"`), `P101_PATH` (plus its item checksum `<input type="hidden" data-for="P101_PATH" value="...">`).
3. **Visible Credentials** (reuses `CredentialStore` fields):
   - `P101_X1` = BGU username, `P101_X2` = BGU password, `P101_X3` = Israeli ID (`ID`).
4. **POST `https://bgu4u22.bgu.ac.il/apex/wwv_flow.accept`** (`application/x-www-form-urlencoded; charset=UTF-8`, `X-Requested-With: XMLHttpRequest`, `Origin: https://bgu4u22.bgu.ac.il`, `Referer: <login_desktop URL>`):
   - Form fields:
     - `p_flow_id=1004`
     - `p_flow_step_id=101`
     - `p_instance=<pInstance>`
     - `p_debug=` *(empty string — required)*
     - `p_request=P101_LOGIN`
     - `p_reload_on_submit=A`
     - `p_page_submission_id=<pPageSubmissionId>`
     - `p_json`:
       ```json
       {
         "pageItems": {
           "itemsToSubmit": [
             {"n": "P0_PERSON", "v": ""},
             {"n": "P0_DEVICE", "v": ""},
             {"n": "P0_LANG", "v": "he"},
             {"n": "P101_X1", "v": "<username>"},
             {"n": "P101_X2", "v": "<password>"},
             {"n": "P101_X3", "v": "<id>"},
             {"n": "P101_PATH", "v": "", "ck": "<data-for=P101_PATH value>"}
           ],
           "protected": "<decoded pPageItemsProtected>",
           "rowVersion": "",
           "formRegionChecksums": []
         },
         "salt": "<pSalt>"
       }
       ```
5. **Verified Success Response:** `HTTP 302 Found` with `Location: https://bgu4u22.bgu.ac.il/apex/10g/r/f_login1004/home?session=<SESSION_ID>`.

> **Critical F5 BIG-IP ASM WAF Gotcha:** APEX HTML-escapes `/` as `&#x2F;` and `[`/`]` as `&#x5B;`/`&#x5D;` inside `pPageItemsProtected`, `data-for="P101_PATH"`, and `pPageFormRegionChecksums`. If raw undecoded `&#x2F;` entities are sent inside `p_json` (or `p_debug=` is omitted), F5 ASM rejects the POST with `HTTP 200` and a yellow `#FFC764` HTML page titled `Request Error Please Recheck Your Input` (`הייתה שגיאה בבקשה`). Always parse hidden attributes via Jsoup (`element.attr("value")`), which decodes all numeric/hex HTML entities cleanly.

### 2.3 Fast Bootstrap Path (3 Requests to `p_key`)
The portal home cards on `f_login1004/home` are JS-rendered, but `f_kiosk1009/home` requires **no `cs=` checksum**:
1. Login (`GET login_desktop` → `POST wwv_flow.accept` → extract `session=<SID>` from `302 Location`).
2. `GET https://bgu4u22.bgu.ac.il/apex/10g/r/f_kiosk1009/home?session=<SID>` → parse sidebar links for Page `22`, Page `16`, and Page `3` (note: unescape `\u002F` if matched from `<script>` and normalize relative `10g/r/...` to `/apex/10g/r/...`).
3. `GET <Page 22 URL with cs=>` → immediately extract **`p_key=<32-char uppercase hex>`** from the `#P22_ARISTO_STATISTICS` `window.open('https://reports4u22.bgu.ac.il/GeneratePDF.php?.../p_key=<HEX_KEY>/...')` script!
   - Once `p_key` is extracted, the client can immediately fetch `SCRRE31W` / `SCRR031W` transcripts and `SCRR016w` grade distributions for any enrolled course/semester without submitting Page `22`, `3`, or `16`.

### 2.4 Verified Session Expiration Signals
- **`bgu4u22.bgu.ac.il` (APEX):** Requests with an expired session redirect to `/apex/10g/r/f_kiosk1009/login_desktop?session=<NEW_SESSION>` displaying `BGU-1202 : אירעה שגיאה במערכת, אנא התחבר מחדש.`
- **`reports4u22.bgu.ac.il` (`GeneratePDF.php`):** Requests using an expired `p_key` return plain text `Session expired...` (no `<form>`), confirming `p_key` is bound to the live APEX session lifetime.
- **Recovery rule:** On either signal, run single-flight silent re-login, re-extract `session` / `p_key`, and retry once.

---

## 3. Portal Navigation Map (`f_kiosk1009`, App `1009`)

| Group | Page | Hebrew Label | URL Pattern | Notes |
| :--- | :---: | :--- | :--- | :--- |
| *(Home)* | `home` | `פרטים אישיים` | `/apex/10g/r/f_kiosk1009/home?session=<SID>` | No `cs=` required; hosts sidebar links |
| `מידע על קורסים` | **`22`** | **`הציונים שלי`** | `/apex/10g/r/f_kiosk1009/22?p0_lang=he&session=<SID>&cs=<CS>` | Per-course exam/final grades HTML, `p_key`, & Page `35` links |
| *(via Page 22)* | **`35`** | **`התפלגויות`** | `/apex/f?p=1009:35:<SID>::NO::P35_EXAM,P35_TYPE:<EXAM_ID>,<TYPE>` | Interactive JSON histogram + HTML mean/std dev (**no `cs=`**) |
| `מידע על קורסים` | **`3`** | **`התפלגות ציונים בקורס`** | `/apex/10g/r/f_kiosk1009/3?p0_lang=he&session=<SID>&cs=<CS>` | Standalone registrar grade distribution PDF (`SCRR016w`) |
| `מידע אקדמי` | **`16`** | **`תקציר רשומה אקדמית (גליון ציונים)`** | `/apex/10g/r/f_kiosk1009/16?p0_lang=he&session=<SID>&cs=<CS>` | Degree selector (`select#P16_DEGREE`) + full transcript PDF (`SCRR031W` / `SCRRE31W`) |
| `מידע אקדמי` | `5`, `6`, `32`, `38`, `30` | Registration printout, studies cert, reg windows, schedule, thesis | `.../f_kiosk1009/<N>?...` | Read-only informational pages |
| `מידע על בחינות` | `26`, `24`, `25` | Exam room/seat locator, exam schedule printout, moed B printout | `.../f_kiosk1009/<N>?...` | Read-only exam pages (`26` = exam room!) |
| *(Write pages)* | `15`, `18`, `27`, `31` | Exemptions, extra time, binary pass, moed B reg | `.../f_kiosk1009/<N>?...` | **State-changing — NEVER automate** |

---

## 4. Per-Course Grades (`f_kiosk1009`, Page `22` — `הציונים שלי`)

**Entry URL:** `https://bgu4u22.bgu.ac.il/apex/10g/r/f_kiosk1009/22?p0_lang=he&session=<SID>&cs=<CS>`

### 4.1 Filter Inputs & Course Number Mapping
- `select#P22_YEAR`: `"1998"`..`"2027"` (label e.g. `2026-תשפ"ו`)
- `select#P22_SEMESTER`: `"1"` (`1-סתו`), `"2"` (`2-אביב`), `"3"` (`3-קייץ`)
- `select#P22_COURSE_LIST`: `<dep>.<deg_level>.<course>` (e.g. `101.1.2031`, scoped strictly to the student's enrolled courses for that year/semester)
- Hidden items: `P22_COURSE_DEP`, `P22_COURSE_DEG_LEVEL`, `P22_COURSE`, `P22_INSTITUTION` (`"0"` = BGU), `P22_SHOW_REGION`
- **Course code bridge with Moodle & Gezer:** `<dep>.<deg_level>.<course>` concatenates directly to the 8-digit BGU course number: `101.1.2031` ↔ `10112031` (`3` digits dept + `1` digit degree level + `4` digits course code).

### 4.2 Verified `<script>` Extraction & AJAX Details
- **Cascading LOV `ajaxIdentifier`s (in Page `22` init `<script>`):**
  ```js
  apex.widget.selectList("#P22_YEAR", {"ajaxIdentifier": "<ID_YEAR>"});
  apex.widget.selectList("#P22_SEMESTER", {"ajaxIdentifier": "<ID_SEM>"});
  apex.widget.selectList("#P22_COURSE_LIST", {
    "dependingOnSelector": "#P22_YEAR,#P22_SEMESTER",
    "optimizeRefresh": false,
    "pageItemsToSubmit": "#P22_COURSE_LIST",
    "ajaxIdentifier": "<ID_COURSE_LIST>"
  });
  ```
  - **Parser rule:** Match **forward** immediately after `"#P22_COURSE_LIST"` (matching backward grabs `#P22_SEMESTER`'s identifier instead!) and **unescape `\u002F` → `/`** before sending `p_request=PLUGIN=<ajaxIdentifier>` to `POST /apex/wwv_flow.ajax`.
- **Dynamic Actions on `P22_COURSE_LIST` change:**
  - `NATIVE_EXECUTE_PLSQL_CODE` (`attribute01/02`: `#P22_COURSE,#P22_COURSE_DEG_LEVEL,#P22_COURSE_DEP,#P22_INSTITUTION`) splits the course code.
  - `NATIVE_SET_VALUE` (`affectedElements`: `P22_FINAL_GRADE`) returns `{"value":"  85"}` or `{"value":"ציון טרם פורסם"}`.
- **Verified `#P22_SUBMIT` (`POST /apex/wwv_flow.accept`):**
  - Sending `p_flow_id=1009`, `p_flow_step_id=22`, `p_instance`, `p_debug=""`, `p_request=P22_SUBMIT`, `p_reload_on_submit`, `p_page_submission_id`, and `p_json` returns `HTTP 302` → `GET /apex/10g/r/f_kiosk1009/22?p22_show_region=1&p22_year=...&cs=<NEW_CS>`.

### 4.3 Rendered DOM (`p22_show_region=1`)
- **Ungraded / ongoing courses:** Render `<div class="nodatafound">לא קיים מידע עבור הקורס המבוקש</div>` inside `#my_published_grades` and omit `#R1376860763704183642`.
- **Exam Grades Table (`table#my_published_grades`, grades published after `15.8.21`):**

| Col (`data-colstart`) | Hebrew Header | Example Values / Markup | Parsing Notes |
| :---: | :--- | :--- | :--- |
| `1` | `מועד` | `1(א')`, `2(ב')`, `3(ג')`, `4(ד')`, `11(בוחן 1)`, `12(בוחן 2)` | Check midterm keywords (`בוחן`, `אמצע`) **before** moed letters/numbers so `בוחן` never matches `ב` → Moed B; normalize internal sitting codes `11..19` → midterm `1..9` (`code - 10`) to match Gezer `בוחן 1`/`בוחן 2` |
| `2` | `תאריך בחינה/עבודה` | `01/02/2026` | **`dd/MM/yyyy`** (slash-separated) |
| `3` | `ציון בחינה/עבודה כפי שדווח ע"י המרצה` | `85`, `84.5`, *(empty)* | Integer or decimal |
| `4` | `ציון סופי כפי שדווח ע"י המרצה` | `88`, `91`, *(empty)* | Lecturer-reported course final grade |
| `5` | `התפלגות ציוני בחינה/עבודה כפי שהוזנו ע"י המרצה` | `javascript:$.event.trigger('DAEvent', [['<EXAM_ID>',1]]);` | Opens Page `35` with `P35_TYPE=1` (§5). APEX HTML-escapes quotes as `&#x27;` — read decoded `anchor.attr("href")` rather than raw cell HTML. |
| `6` | `התפלגות ציונים סופיים כפי שהוזנו ע"י המרצה` | `javascript:$.event.trigger('DAEvent', [['<EXAM_ID>',2]]);` | Opens Page `35` with `P35_TYPE=2` (§5). Shares the exact same `<EXAM_ID>` sitting ID as col `5`. |
| `7` | `הערת מרצה` | `javascript:alert('...');` | Lecturer comment |

- **Parser quirks (live-verified):**
  - Match `table#my_published_grades`, `#my_published_grades table` (region `<div>` wrapper), or any table containing `a[href*=DAEvent]`.
  - Some courses hide the column-5 (`P35_TYPE=1`) link while exposing column 6 (`P35_TYPE=2`) or an empty-text anchor with the same `<EXAM_ID>`. Querying Page `35` with `P35_EXAM=<EXAM_ID>,P35_TYPE=1` still returns the exam distribution whenever the lecturer uploaded exam grades (falling back to unavailable if Page `35` returns an empty series).

- **Verified `DAEvent` JS Handler (from Page `22` `<script>`):**
  ```js
  window.open('f?p=1009:35:<SID>::NO::P35_EXAM,P35_TYPE:' + this.data[0] + ',' + this.data[1], '_top');
  ```
- **Official Final Grade Region (`#R1376860763704183642`):**
  - `span#P22_FINAL_GRADE.display_only.apex-item-display-only` (`trim()` leading spaces)
  - `#P22_TERM` radio (`5` = all examinees, `1` = Moed A, `2` = Moed B)
  - `button#P22_ARISTO_STATISTICS` opens `reports4u22.bgu.ac.il/GeneratePDF.php?...report=SCRR016w...` directly using `p_key` embedded in the page script.

---

## 5. JSON Grade Distribution (`f_kiosk1009`, Page `35` — `התפלגויות`)

### 5.1 URL & Parameters (No `cs=` Checksum Required)
```text
GET https://bgu4u22.bgu.ac.il/apex/f?p=1009:35:<SESSION>::NO::P35_EXAM,P35_TYPE:<EXAM_ID>,<TYPE>
```
- `P35_EXAM`: Sequential DB sitting ID extracted from Page `22` `DAEvent` link (`[['<EXAM_ID>',<TYPE>]]`). Works even for Moed 2 when the student did not sit Moed 2.
- `P35_TYPE`: `1` = Exam/assignment grades (`התפלגויות ציוני בחינה/עבודה`), `2` = Final course grades (`התפלגויות ציונים סופיים`).

### 5.2 Rendered HTML Stats & Oracle JET JSON Endpoint
- **Metadata & Stats Selectors:**
  - `#P35_COURSE_DETAILS` (`101.1.2031-<course name>  (מועד 1)`), `#P35_EXAM_DATE` (`dd/MM/yyyy`), `#P35_SYSDATE` (`dd/MM/yyyy`)
  - `P35_TYPE=1` (in `#R999605043862569440`): `#P35_AVG_1` (`ממוצע`), `#P35_STD_1` (`סטיית תקן`)
  - `P35_TYPE=2` (in `#R999605584606569445`): `#P35_AVG_FINAL_1` (`ממוצע`), `#P35_STD_FINAL_1` (`סטיית תקן`)
- **Chart JSON Endpoint (`POST /apex/wwv_flow.ajax`, `Accept: application/json`, `Content-Type: application/x-www-form-urlencoded; charset=UTF-8`):**
  - Oracle APEX 20.2's `apex.widget.jetChart.init(...)` passes the region plugin `ajaxIdentifier` either as a positional string argument (`"UkVHSU9OIFRZUEV..."` — Base64 of `"REGION TYPE~"`, unescaping `\u002F` → `/`) or inside a multi-KB options object (`> 1,200` chars after `"jetChart"`). Match `UkVHSU9OIFRZUEV...` directly inside `<script>` tags first, then fall back to a wide forward `"ajaxIdentifier"` search.
  - Send `p_flow_id=1009`, `p_flow_step_id=35`, `p_instance=<SESSION>`, `p_debug=""`, `p_request=PLUGIN=<ajaxIdentifier>`, and `p_json={"salt":"<pSalt>"}` (~290 bytes, matching live browser traffic; fall back once with full `pageItems` if needed).
  - Treat missing chart scripts, empty `series`/`items`, or `totalExaminees == 0` as **unavailable** (`SessionCallResult.Value(null)`), never as an expired session.
  - Returns `200 OK`, `Content-Type: application/json`:
    ```json
    {
      "series": [{
        "name": "התפלגות ציונים",
        "color": "#C05802",
        "items": [
          { "id": "1", "value": 18, "color": "#C05802", "name": "0-55", "labelPosition": "none" },
          { "id": "2", "value": 4,  "color": "#C05802", "name": "56-59", "labelPosition": "none" }
        ]
      }],
      "groups": [
        { "name": "0-55", "drilling": "off" },
        { "name": "56-59", "drilling": "off" }
      ]
    }
    ```
- **Normalization Rules (shared with `SCRR016w` PDF parser):**
  - Canonical 10 BGU buckets: `["0-55", "56-59", "60-64", "65-69", "70-74", "75-79", "80-84", "85-89", "90-94", "94<"]` (`"94<"` = `95–100`).
  - Zero-count buckets are omitted by the server — key by bucket label and zero-fill missing buckets.
  - Derive `totalExaminees = sum(counts)`, `failCount = count("0-55")`, `passRate = (totalExaminees - failCount) / totalExaminees`, and highlight the student's own grade bucket locally.

---

## 6. Official Registrar Grade Distribution PDF (`SCRR016w` — Live-Verified PDFBox Format)

### 6.1 `GeneratePDF.php` URL & Exact `rwservlet` Form Inputs
```text
GET https://reports4u22.bgu.ac.il/GeneratePDF.php?server=aristo4stu419c/report=SCRR016w/p_key=<HEX_KEY>/p_year=<YEAR>/p_semester=<1|2|3>/out_institution=<0|1|2|4|6>/grade=<5|1|2>/list_department=*<DEP>@/list_degree_level=*<DEG_LEVEL>@/list_course=*<COURSE>@/LIST_GROUP=*@/P_FOR_STUDENT=1
```
- `grade`: `5` = All examinees so far (`ציון סופי לכלל הנבחנים`), `1` = Moed A (`ציון סופי לנבחני מועד א`), `2` = Moed B (`ציון סופי לנבחני מועד ב`).
- `out_institution`: `0` = BGU, `1` = Sapir, `2` = Achva, `4` = Eilat, `6` = Arava.
- **Step 1 (`GET GeneratePDF.php`, `~1534` bytes) exact hidden `<form id="generatedform" action="https://reports4u22.bgu.ac.il/reports/rwservlet" method="post">` fields:**
  `server`, `report`, `p_key`, `p_year`, `p_semester`, `out_institution`, `grade`, `list_department`, `list_degree_level`, `list_course`, `LIST_GROUP`, `P_FOR_STUDENT`, **`envid=AM`**, **`cmdkey=prod`**, **`destype=cache`**, **`desformat=pdf`**, **`accessible=yes`**.
- **Step 2 (`POST /reports/rwservlet`):** Returns `200 OK`, `Content-Type: application/pdf` (`%PDF-1.4`, 1 page, `~40–42 KB` when populated, or `1,910` bytes blank PDF when no data exists for that course/term).

### 6.2 Verified PDFBox Text Extraction (`PDFTextStripper` with `sortByPosition = true`)
Extracts cleanly in **logical UTF-8 order** into ~14 deterministic lines (synthetic example values):

```text
2026/1 (ציון סופי לכלל הנבחנים)   קורס 101.1.2031 -קורס לדוגמה
12 0-55
4 56-59
9 60-64
15 65-69
22 70-74
28 75-79
30 80-84
18 85-89
14 90-94
8 94<
160 סך תלמידים
ממוצע 79.25
סטיית תקן 11.40
```

#### Parsing Specification (`Bgu4uDistributionPdfParser`)
- **Always set `stripper.sortByPosition = true`** (with `sortByPosition = false`, bucket labels and counts split into two separate columns).
- **Header line regex:** `^(\d{4})/([123])\s*\(([^)]+)\)\s+קורס\s+(\d+\.\d+\.\d+)\s*-\s*(.+)$`
- **Bucket line regex:** `^(\d+)\s+(0-55|56-59|60-64|65-69|70-74|75-79|80-84|85-89|90-94|94<)$`
  - Zero-count buckets are omitted (e.g., `56-59` omitted when count is `0`) — normalize onto the 10 canonical buckets.
- **Summary lines:**
  - Total examinees: `^(\d+)\s+סך תלמידים$` (sanity-check against sum of bucket counts)
  - Mean: `^ממוצע\s+([0-9]+(?:\.[0-9]+)?)$`
  - Std Dev: `^סטיית תקן\s+([0-9]+(?:\.[0-9]+)?)$`
- **Empty/blank PDF guard:** If `pdfBytes.size < 4096` or extracted text has no bucket/summary lines, treat as "no published distribution for this term".

---

## 7. Full Academic Transcript & GPA PDFs (`SCRRE31W` / `SCRR031W` — Live-Verified PDFBox Format)

### 7.1 `GeneratePDF.php` URL & Exact `rwservlet` Form Inputs
Degree code `P_STUDENT_DEGREE` is read from `select#P16_DEGREE` on Page `16` (defaults to `"1"`).

```text
GET https://reports4u22.bgu.ac.il/GeneratePDF.php?server=aristo4stu419c/report=<SCRRE31W|SCRR031W>/p_key=<HEX_KEY>/p_terms=<0|1>/P_STUDENT_DEGREE=<DEGREE_NUM>
```
- `report`: `SCRRE31W` (English) or `SCRR031W` (Hebrew).
- `p_terms`: `0` (final grades only) or `1` (includes per-moed `Term One` / `Term Two` / ... lines).
- **Step 1 (`GET GeneratePDF.php`, `~1090` bytes) hidden `<form>` fields:**
  `server`, `report`, `p_key`, `p_terms`, `P_STUDENT_DEGREE`, `cmdkey=prod`, `destype=cache`, `desformat=pdf`, `accessible=yes`.
- **Step 2 (`POST /reports/rwservlet`):** Returns `200 OK`, `Content-Type: application/pdf` (`%PDF-1.4`, multi-page).

### 7.2 Verified `SCRRE31W` (English Transcript) PDFBox Layout (`sortByPosition = true`)
Extracts cleanly in logical LTR order. Each page repeats the header block (`Ben-Gurion University of the Negev ...` through `Department: ... Degree: ...`) and footer legend (`Note: * - Exemption, # - Exemption was not approved, F - Failed ,9999 - Grade not reported because of overdue tuition`).

Synthetic structural example (`p_terms=1`):
```text
Ben-Gurion University of the Negev 30/12/26 11:00:00
Student Administration Page Number: 1
Academic Secretariat
To: <STUDENT_NAME>
ID. Number: <STUDENT_ID>
Academic Record
Year/
Semester Group Course Course Name Lecturer  Type Grade Credits Hours Comments
Institution: Ben-Gurion University Of The Negev
Department: 101 Example Engineering Degree: .B.Sc in Example Engineering
 - 153.1.1051 English Advanced B *600    2 Exempt
203.1.0111 Introduction to Physics 1- *600    0 Exempt
Completed Studies
2027 - 1 1 101.1.2081 Example Ongoing Course Dr. A. Example Lecture ====    2 2.5
1 101.1.3021 Example Multi-Line Course Dr. B. Example Lecture ====  3.5 4
Title Continuation
2026 - 2 2 101.1.2011 Example Graded Course Dr. C. Example Lecture  85    5 6
Term One: 85
1 101.1.2041 Multi-Moed Course Dr. D. Example Lecture  92    5 6
Continuation Term One: 92  Term
Two: 91  Term Four: 92
2025 - 2 1 101.1.0021 Example Online Pass Course Prof. E. Example Online  400    0 0 Pass
Course Term One:  400
Path Credits:   60.00 Path Average:   85.50
.B.Sc in Example Engineering - Credits: 60  Total Average: 85.50
Note:
* - Exemption, # - Exemption was not approved, F - Failed ,9999 - Grade not reported because of overdue tuition
This document is for internal use only and does not constitute an official university transcript.
```

#### Key `SCRRE31W` Parsing Rules
- **Header & Footer Filtering:** Skip repeated page headers (`Ben-Gurion University...` through `Department: ... Degree: ...`) and footers (`Note:` through `...official university transcript.`). Capture `Department:` and `Degree:` once.
- **Semester Marker:** Optional leading `(\d{4})\s*-\s*([123])` at the start of the first course row in each semester (persists for subsequent rows until the next `YYYY - S` marker). Rows before the first `YYYY - S` are exemptions (`- <courseCode> ... *600 <credits> Exempt`).
- **Course Row Anchor:** Every course row contains a 3-part BGU course code `(\d{3}\.\d\.\d{4})` followed by title, lecturer, `Type` (`Lecture`, `Online`, `Seminar`, `Lab`, etc.), and a structured tail:
  - **Graded numeric:** `(\d{1,3})\s+(\d+(?:\.\d+)?)\s+(\d+(?:\.\d+)?)$` (`grade`, `credits`, `hours`)
  - **Ongoing / ungraded:** `====\s+(\d+(?:\.\d+)?)\s+(\d+(?:\.\d+)?)$`
  - **Exemption:** `\*600\s+(\d+(?:\.\d+)?)\s+Exempt$` (non-GPA, counts toward earned credits if `credits > 0`)
  - **Unapproved exemption (`#`):** `#\d+` (non-GPA)
  - **Binary / Online Pass:** `400\s+(\d+(?:\.\d+)?)\s+(\d+(?:\.\d+)?)\s+Pass$` (non-GPA)
  - **Failed (`F`) / Tuition hold (`9999`):** Handle `F` and `9999` tokens cleanly per the legend.
- **Continuation & Per-Moed Lines (`p_terms=1`):** Lines between course rows may wrap long course titles, second lecturers, and `Term One: 92  Term Two: 91  Term Four: 92` (which can wrap mid-label across lines, e.g., `Term` on line N and `Two: 91` on line N+1 — join continuation lines before running `Term\s+(One|Two|Three|Four|Special|\w+)\s*:\s*(\d+|F)`!).
- **Official GPA & Credits Summary Lines:**
  - `Path Credits:\s*([0-9]+(?:\.[0-9]+)?)\s+Path Average:\s*([0-9]+(?:\.[0-9]+)?)`
  - `Credits:\s*([0-9]+(?:\.[0-9]+)?)\s+Total Average:\s*([0-9]+(?:\.[0-9]+)?)`

### 7.3 Verified `SCRR031W` (Hebrew Transcript) PDFBox Layout (`sortByPosition = true`)
Also extracts in **logical UTF-8 Hebrew order** (no character reversal!):
- Columns appear right-to-left visually → left-to-right in `sortByPosition = true`:
  `<Hours> <Credits> <Grade> <Type> <Lecturer> <Hebrew Course Name> <CourseCode> <Group> [<Year - Sem>]`
  - Ongoing: `2.5 2  ==== ש  ד"ר ... <course name> 101.1.2081 1 2027 - 1`
  - Graded: `6 ש  85   5 ד"ר ... <course name> 101.1.2011 2 2026 - 2`
  - Pass: `עובר 0 קמ  400  0 ... <course name> 101.1.0011 1`
  - Exemption: `פטור 2  600* <course name> 153.1.1051 -`
  - Summary: `ממוצע מצטבר:  85.50 נקודות זכות מצטבר:  60.00`
- **Recommended Strategy:** Use **`SCRRE31W` (`p_terms=1`)** as the primary structured source (cleanest fixed column order + per-moed breakdown + GPA/credits), and optionally pair with **`SCRR031W` (`p_terms=0`)** matched by `(\d{3}\.\d\.\d{4})` to display natural Hebrew course & lecturer titles (falling back to Moodle `CourseEntity` Hebrew titles or `SCRRE31W` English titles).

---

## 8. Two-Step Oracle Reports PDF Protocol (`reports4u22.bgu.ac.il`)

1. **Step 1:** `GET https://reports4u22.bgu.ac.il/GeneratePDF.php?<slash-delimited params>` → `HTTP 200`, `text/html; charset=UTF-8` (`~1090`–`1534` bytes). Reject plain text `Session expired...` and trigger silent re-login.
2. **Step 2:** Parse `<form id="generatedform">` action (enforce strict same-origin `https://reports4u22.bgu.ac.il`), collect all `<input type="hidden">` pairs, and `POST https://reports4u22.bgu.ac.il/reports/rwservlet` (`application/x-www-form-urlencoded`, `Origin: https://reports4u22.bgu.ac.il`, `Referer: <Step 1 URL>`).
3. **Validation:** Confirm `Content-Type` contains `application/pdf` (case-insensitively) and leading bytes contain `%PDF-` before passing to PDFBox or caching via `FileProvider`.

---

## 9. Security, Privacy & Read-Only Safety Invariants

- **Isolated client & encrypted session storage:** Keep `bgu4u22.bgu.ac.il` and `reports4u22.bgu.ac.il` on an isolated OkHttp client (`followSslRedirects(false)`, HTTPS-only) with `EncryptedCookiePersistence`, completely separate from Moodle and Gezer.
- **Scoped TLS root for older Android:** Add `HARICA TLS RSA Root CA 2021` strictly inside a `<domain-config>` for `bgu4u22.bgu.ac.il` and `reports4u22.bgu.ac.il` alongside `<certificates src="system" />` (never weaken hostname verification or trust arbitrary roots).
- **Reuse existing `CredentialStore`:** `P101_X1`/`P101_X2`/`P101_X3` reuse the encrypted username, password, and `ID`.
- **Sensitive token & PII redaction:** Redact `p_key`, `session`, `cs`, `pSalt`, `pPageItemsProtected`, `BGU_SC`, `TS01*`, `P101_X2`, `P101_X3`, and student IDs in `LogRedactor`. Delete cached BGU4U PDFs and Room rows in `MoodleRepository.clearAllUserData()` on sign-out.
- **Strictly read-only:** Never submit state-changing pages (`f_bi1007` tuition, Pages `15`, `18`, `27`, `31`). Keep multi-year `SCRR016w` lookups strictly user-triggered (on-demand) and sequentially paced (never burst-probe dozens of semesters in parallel).

---

## 10. Historical Course Catalog & Campus Isolation (`bgu4u.bgu.ac.il/pls/scwp/!app.ann`)

- **Public Catalog Source:** `https://bgu4u.bgu.ac.il/pls/scwp/!app.ann` (`ISO-8859-8-I`), scraped via `tools/update_bgu_catalog.py` (`GET ?st=a&step=1&lang=he` for the official `<select id="on_course_department_list">` Hebrew department map; `POST !app.ann` with `step=2`, `on_course_ins=0` (Beer-Sheva) / `4` (Eilat), `on_year`, `on_semester=1..3`).
- **Strict Campus Isolation (Never Combined):**
  - Bundled baseline assets live separately in `app/src/main/assets/bgu_catalog_bs.json.gz` (Beer-Sheva, `campus=0`) and `app/src/main/assets/bgu_catalog_eilat.json.gz` (Eilat, `campus=4`), backfilled `2015–2027` via append-only merge (preserving retired course numbers and distinct historical course name aliases `a`, with offered terms packed as descending `year * 10 + semester` ints `t`).
  - Only one campus catalog is loaded into memory at a time; Beer-Sheva and Eilat courses, departments, recent searches, Room distribution cache keys (`_ins4` suffix for Eilat), and cached PDF filenames (`_ins4.pdf`) are strictly isolated.
  - Default campus is auto-detected from BGU4U (`SCRRE31W` `Institution:` / `SCRR031W` `מוסד:` / Page `22` `P22_INSTITUTION`) with zero extra requests, and manually overridable (`Auto` / `Beer-Sheva` / `Eilat`) in **Settings → Account & Security → BGU Campus**.
  - `BguCourseCatalogParser.parseStream(...)` auto-detects GZIP magic (`0x1F 0x8B`) vs plain UTF-8 JSON (since Android AAPT2 unpacks `.json.gz` assets to `.json` inside the APK), streaming directly into memory once per process without intermediate byte/string copies.
  - **Automatic department migration unification (`unifyMigratedLineages`):** At load time, detects verified department-wide course renumberings (`≥ 8` exact-name + exact-suffix chronological handover pairs — e.g. CS `202 → 232`, ISE `372 → 237`, DS `382 → 238`, Math `201 → 214/212`, etc.), links exact-name same-degree handovers across those migrations (handling both same-suffix `202.1.3051 → 232.1.3051` and renumbered suffix `202.1.2081 → 232.1.2082` without falsely merging unrelated new courses that reuse a suffix like `232.1.2081`), collapses split entries under the newest code (`previousCodes`), and tracks exact per-term `termCourseCodes` so `SCRR016w` automatically queries `202.*` for `2015–2026` and `232.*` for `2027+`.
- **Lazy CDN Refresh (`BguCourseCatalogRemoteClient` + `.github/workflows/update-bgu-catalog.yml`):**
  - A monthly GitHub Action runs `tools/update_bgu_catalog.py` incrementally and publishes updated `.json.gz` files to the orphan `catalog-data` branch.
  - When opening Historical Search, an isolated credential-free client (`CookieJar.NO_COOKIES`, HTTPS-only `raw.githubusercontent.com`) checks only the active campus at most once every 7 days using `If-None-Match` (`ETag`), validates schema + expected campus + size before atomically caching under `filesDir/bgu4u_catalog/`, and fails silently offline.
