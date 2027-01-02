# BGU Mobitti (MyBGU) API Reference

This document describes the HTTP endpoints, authentication lifecycle, XML/JSON schemas, and client integration rules for Ben-Gurion University's **MyBGU / Mobitti** mobile backend (`www.mobitti.com`, based on `com.mobitti.bgu` v2.3.6 and verified live HTTP calls) for **Better BGU Mobile**.

> **Disclaimer:** Mobitti's API is unofficial and undocumented for third-party clients. Endpoints, `api_version`, or WAF rules may change at any time. Never commit real credentials, session tokens, `device_id` values, or personal JSON/XML dumps to the repository.

---

## Table of Contents
1. [Constants, Base URLs & HTTP Conventions](#1-constants-base-urls--http-conventions)
2. [Core Verified Endpoints](#2-core-verified-endpoints)
   - [2.1 Authentication & Token Refresh (`RashimAppSrv`)](#21-authentication--token-refresh-rashimappsrv)
   - [2.2 Exams, Hours & Exam Rooms (`getExamsList`)](#22-exams-hours--exam-rooms-getexamslist)
   - [2.3 Private Announcements & Personal Messages (`getClientMessages`)](#23-private-announcements--personal-messages-getclientmessages)
   - [2.4 Digital Student Card (`getStudentCard`)](#24-digital-student-card-getstudentcard)
   - [2.5 Student Profile (`getUserInfo`)](#25-student-profile-getuserinfo)
   - [2.6 Additional Verified Modules](#26-additional-verified-modules)
3. [Secondary Endpoints (Discovered in `libapp.so`)](#3-secondary-endpoints-discovered-in-libappso)
4. [Better BGU Mobile Architecture, Security & Integration Rules](#4-better-bgu-mobile-architecture-security--integration-rules)

---

## 1. Constants, Base URLs & HTTP Conventions

### BGU Constants
| Constant | Value | Where It Is Used |
| :--- | :--- | :--- |
| Super Club ID | `56` | `<club>` in `RashimAppSrv`, `superClubId` in `getSummaryPageInfoWithShortMenu`, `theme=56` in reference web URLs |
| Student Role Club ID | `256` | `clubId` in all `MobittiController` endpoints (also returned as `<club_id>` from login) |
| Student Role ID | `1` | `<role_id>` in login (`סטודנט.ית`), `roleId` in homepage summary |
| Feed / Messages Module ID | `646` | Required `moduleId` for `mobitti/getClientMessages` |
| API Version | `44` | `<api_version>` in `RashimAppSrv` (as of v2.3.6) |
| Languages | `he`, `en`, `ar` | `lang` form field |

### Base URLs
| Service | URL |
| :--- | :--- |
| Host | `https://www.mobitti.com` |
| Auth / Legacy XML Servlet | `https://www.mobitti.com/servlet/RashimAppSrv` |
| Main JSON API Root | `https://www.mobitti.com/servlet/MobittiController/1.0` |
| Verified JSON Prefixes | `/mobitti`, `/mobittif`, `/eca_client`, `/circle_client` |
| Web Modules Base (reference only) | `https://www.mobitti.com/web_client/mobile-app/` |
| Media CDN Prefix | `https://cfacademic.mobitti.com` |

### Required HTTP Headers (`MobittiController` JSON Endpoints)
Mobitti's WAF returns `403 Forbidden` on raw `application/xml` requests. All verified endpoints use `POST` with `application/x-www-form-urlencoded; charset=UTF-8`:

```http
Content-Type: application/x-www-form-urlencoded; charset=UTF-8
Origin: https://www.mobitti.com
X-Requested-With: XMLHttpRequest
User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36
```

### Standard JSON Response Envelope
```json
{
  "status": {
    "errorCode": "",
    "errorMessage": "",
    "developerErrorMessage": ""
  },
  "data": []
}
```
- `status.errorCode == ""` with HTTP `200` means success.
- `status.errorCode == "1008"` (with `errorMessage: "Session Expired"`), `"1022"`, `"350"`, or `"er1004"` indicate an expired/invalid `token` (note `er1004` is also returned for a missing required parameter or wrong servlet prefix). Always trigger single-flight relogin on any of these codes or `"Session Expired"` messages.

---

## 2. Core Verified Endpoints

### 2.1 Authentication & Token Refresh (`RashimAppSrv`)
BGU uses direct username/password login on Mobitti's XML servlet (no Microsoft OAuth and **no Israeli ID / ת.ז. required** — reuses the BGU username and password already stored in `CredentialStore`).

- **Endpoint:** `POST https://www.mobitti.com/servlet/RashimAppSrv`
- **Content-Type:** `application/x-www-form-urlencoded; charset=UTF-8`
- **Body:** single URL-encoded form field `appRequest=<XML>`
- **Important:**
  - Always use `<club>56</club>` (Super Club ID). Sending `256` fails with `ret_code=212` (`לקוח לא קיים`).
  - **XML-escape user inputs:** `<login_name>` and `<pass>` MUST escape `&`, `<`, `>`, `"`, and `'` before embedding into the XML payload so passwords containing XML metacharacters never break login or inject tags.

#### Login / Relogin (`<req>203</req>`)
Generates a new session `token` UUID (`<data><id>`). There is no separate refresh token — when a token expires (~15 min), call `<req>203</req>` again with `<usingStoredCredentials>true</usingStoredCredentials>`.

```xml
<?xml version="1.0"?>
<app>
  <req>203</req>
  <club>56</club>
  <api_version>44</api_version>
  <m_model>Android</m_model>
  <m_version>14</m_version>
  <osVersion>android</osVersion>
  <device_type>android</device_type>
  <device_id><RANDOM_PERSISTENT_16_HEX_ID></device_id>
  <appVersion>2.3.6</appVersion>
  <appBuildNumber>41</appBuildNumber>
  <role_id>1</role_id>
  <login_name><XML_ESCAPED_BGU_USERNAME></login_name>
  <pass><XML_ESCAPED_BGU_PASSWORD></pass>
  <usingStoredCredentials>false</usingStoredCredentials>
  <isPincodeEnabled>false</isPincodeEnabled>
</app>
```

**Response XML:**
```xml
<?xml version="1.0" encoding="utf-8" ?>
<app>
  <result>
    <ret_code>0</ret_code>
    <text></text>
  </result>
  <data>
    <id><SESSION_TOKEN_UUID></id>
    <name><STUDENT_FULL_NAME></name>
    <user_id><BGU_USERNAME></user_id>
    <relogin_timeout>15</relogin_timeout>
    <club_id>256</club_id>
    <creditCardRegistered>false</creditCardRegistered>
    <payToken></payToken>
    <profileMode>1</profileMode>
    <profileImplementationType>1</profileImplementationType>
    <showProfileInSideMenu>1</showProfileInSideMenu>
    <profilePageURL>https://www.mobitti.com/web_client/mobile-app/userprofile.html?...</profilePageURL>
    <profileUpdateRequired>0</profileUpdateRequired>
  </data>
</app>
```

| Field / Code | Meaning |
| :--- | :--- |
| `<data><id>` | **Session `token` UUID** — pass as `token` to all `MobittiController` requests |
| `<data><club_id>` | Role club ID (`256`) — pass as `clubId` to all `MobittiController` requests |
| `<data><relogin_timeout>` | Session lifetime in minutes (`15`) |
| `ret_code = 0` | Success |
| `ret_code = 13` | **Wrong username or password** — stop retries immediately to avoid BGU account lockout |
| `ret_code = 212` | Invalid `<club>` ID |
| `ret_code = 350` | Missing or expired session token |
| `ret_code = -1` | Missing or malformed request fields |

#### Pre-Login Utility Calls (No Credentials Required)
Use the base `<app>` envelope above (`<club>56</club>`, without login tags):
- `<req>347</req>` (`getClubRoles`): returns available BGU roles (`<role_id>1</role_id>`, `<role_name>סטודנט.ית</role_name>`, `<club_id>256</club_id>`, etc.).
- `<req>346</req>` (minimum app version): returns `<mandatory_android>` and `<mandatory_ios>`.

---

### 2.2 Exams, Hours & Exam Rooms (`getExamsList`)
- **Endpoint:** `POST https://www.mobitti.com/servlet/MobittiController/1.0/mobitti/getExamsList`
- **Form Body:**
  ```
  lang=he&clubId=256&token=<TOKEN>&deviceId=<DEVICE_ID>&forTest=2
  ```
- **Response Schema:**
  ```json
  {
    "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
    "data": [
      {
        "id": "1",
        "name": "<COURSE_NAME>",
        "term": "א'",
        "type": "1",
        "date": "DD/MM/YYYY",
        "startTime": "HH:MM",
        "endTime": null,
        "room": "חדר <ROOM_NUMBER>",
        "building": "בנין <BUILDING_NUMBER>",
        "campus": "<CAMPUS_NAME>",
        "addToCalendarUrl": "MobittiCalendar://AddEvent?...",
        "lastUpdatedDate": "DD/MM/YYYY",
        "lastUpdatedTime": "HH:MM",
        "registeredToExam": false,
        "status": null,
        "sem": null,
        "task": null,
        "teacher": null,
        "dayOfWeek": null,
        "group": null,
        "firstExam": null,
        "secondExam": null,
        "thirdExam": null,
        "termAllowedToAssignDate": null
      }
    ],
    "displayType": 1
  }
  ```
- **Implementation Notes:**
  - Unassigned locations come back as `"טרם נקבע מקום "` (with a **trailing space** — always `.trim()` before checking).
  - `endTime` is commonly `null` even when `startTime` is populated; treat `endTime` as optional.
  - `getExamsList` does **not** return BGU's 8-digit `courseNumber`. Reconciling with Gezer `exam_records` matches on `(examDateEpochDay, normalizedMoed, normalizedCourseName)` (with single-candidate date+moed fallback and safe non-destructive merge so Gezer grades/PDFs are never overwritten).
  - Detect room publication or schedule changes by diffing `(normalizedName, normalizedTerm, date)` → `(campus, building, room, startTime)` against local Room state.
  - Official app reference web URL (not used as a WebView in Better BGU Mobile): `https://www.mobitti.com/web_client/mobile-app/texams.html?lang=he&token=<TOKEN>&deviceId=<DEVICE_ID>&clubId=256&forTest=2&inapp=0&theme=56&isTestServer=0&darkmode=0`

---

### 2.3 Private Announcements & Personal Messages (`getClientMessages`)
Primary inbox/feed endpoint used by the official app (`Core API Manager.getNewAndOldMessages`).

- **Endpoint:** `POST https://www.mobitti.com/servlet/MobittiController/1.0/mobitti/getClientMessages`
- **Form Body:**
  ```
  lang=he&clubId=256&token=<TOKEN>&deviceId=<DEVICE_ID>&moduleId=646&onlyInFeed=false&limit=20&offset=0
  ```
  - `moduleId=646` is **required** (omitting it returns `er1004`).
  - **`onlyInFeed=false`** → **Personal student inbox messages / private announcements** (registrar, department, personal student notices). **This is the feed used by Better BGU Mobile.**
  - `onlyInFeed=true` → Campus/homepage public feed (general campus banners & promotional/ad posts — **not** fetched by default in Better BGU Mobile).
- **Response Schema:**
  ```json
  {
    "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
    "data": [
      {
        "messageId": "<MESSAGE_ID>",
        "sender": "<SENDER_NAME>",
        "title": "<PLAIN_TEXT_SUMMARY>",
        "htmlContent": null,
        "time": "YYYY-MM-DD HH:MM",
        "backgroundColor": "#fff",
        "fields": [
          {
            "id": "<FIELD_ID>",
            "messageId": "<MESSAGE_ID>",
            "type": "text",
            "data": "<p>HTML body...</p>",
            "messageLangsData": [{ "lang": "he", "title": "", "message": "<p>HTML body...</p>" }],
            "desc": "text",
            "order": 1,
            "imageLink": ""
          },
          {
            "id": "<FIELD_ID>",
            "messageId": "<MESSAGE_ID>",
            "type": "image",
            "data": "https://cfacademic.mobitti.com/prod/BGU/646/<FILENAME>.png",
            "desc": "image",
            "order": 2,
            "imageType": 1,
            "imageLink": "https://<OPTIONAL_CLICK_URL>"
          }
        ],
        "postItemSettings": {
          "postId": "",
          "supportLikesOnPost": false,
          "supportCommentsOnPost": false,
          "showCommentsOnMobile": true
        },
        "mobittiMessage": true,
        "acdemicMessage": false,
        "pinToTop": false,
        "readByUser": false,
        "idToDelete": "<MESSAGE_ID>"
      }
    ],
    "localList": null,
    "canDeleteMessages": true,
    "supportReadByUser": true,
    "offset": {
      "endOfSearch": true,
      "currentOffset": 6
    }
  }
  ```
- **Schema & Rendering Notes:**
  - Note the upstream JSON spelling **`acdemicMessage`** (missing `a`). Always use `@SerialName("acdemicMessage")` when deserializing.
  - Paginate using `offset` until `offset.endOfSearch == true` (cap total pages to prevent runaway loops).
  - Sort `fields[]` by `order` and render natively in Compose (no WebView):
    - `"text"` → HTML in `data` (fallback `messageLangsData[0].message` or top-level `htmlContent`) rendered with `HtmlBlocksRenderer` + `BidiText`.
    - `"image"` → image URL in `data` loaded via Coil's cookie-less `externalImageHttpClient` (validating HTTPS); optional click target in `imageLink` opened via `ExternalLinkOpener` (`ExternalUrlPolicy`).
    - `"video"` → MP4 URL in `data` (validated HTTPS) with caption in `desc`.
- **Legacy / fallback endpoints (also verified HTTP 200, usually empty on BGU):**
  - `POST .../mobitti/getAnnouncements` (`forTest=2&ownerType=1`) — banner notices
  - `POST .../eca_client/getMessagesList` (`currentOffset=0&showInHomePage=true|false`) — older ECA inbox

---

### 2.4 Digital Student Card (`getStudentCard`)
- **Endpoint:** `POST https://www.mobitti.com/servlet/MobittiController/1.0/mobitti/getStudentCard`
- **Form Body:** `lang=he&clubId=256&token=<TOKEN>&deviceId=<DEVICE_ID>`
- **Response Schema:**
  ```json
  {
    "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
    "data": {
      "name": "<FULL_NAME>",
      "nameEn": null,
      "collgeHebName": "אוניברסיטת בן-גוריון",
      "collegeEngName": "Ben Gurion University",
      "year": "<YEAR>",
      "currentYear": "<YEAR>",
      "studentId": "<ISRAELI_ID>",
      "queryUrl": "https://www.mobitti.com/web_client/mobile-app/studentinfo.html?token=<CARD_TOKEN>&inapp=0&lang=he&theme=56&isTestServer=0",
      "imageBase64": "<BASE64_JPEG>",
      "studentInUnion": false,
      "title": "כרטיס סטודנט",
      "nameTitle": "שם בעל הכרטיס",
      "organizationTitle": "שם המוסד האקדמי",
      "idTitle": "תעודת זהות"
    }
  }
  ```
- **Notes:** Note upstream typo `collgeHebName`. Contains sensitive PII (`studentId`, `queryUrl` with embedded card token, portrait photo) — if implemented later, encrypt cached payload at rest via `AndroidKeystoreCrypto` and wipe on sign-out.

---

### 2.5 Student Profile (`getUserInfo`)
- **Endpoint:** `POST https://www.mobitti.com/servlet/MobittiController/1.0/mobitti/getUserInfo`
- **Form Body:** `lang=he&clubId=256&token=<TOKEN>&deviceId=<DEVICE_ID>`
- **Response Schema:**
  ```json
  {
    "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
    "data": {
      "userId": "<ISRAELI_ID>",
      "name": [
        { "lang": "he", "firstName": "<FIRST>", "lastName": "<LAST>", "title": "", "middleName": "" }
      ],
      "phoneNumber": "",
      "email": "<BGU_USERNAME>@post.bgu.ac.il",
      "studentStatus": {
        "paidTuition": true,
        "paidRevacha": false,
        "inStudentAguda": false
      },
      "inUnion": false,
      "printerLoginStatus": 0,
      "imageUrl": null,
      "imageBase64": null
    },
    "guestClub": false,
    "needToPayForAguda": false
  }
  ```

---

### 2.6 Additional Verified Modules
All verified HTTP 200 (`errorCode == ""`) with `lang=he&clubId=256&token=<TOKEN>&deviceId=<DEVICE_ID>`:

| Feature | Endpoint Path | Extra Params | Key Response Fields |
| :--- | :--- | :--- | :--- |
| Campus Map | `/mobittif/getMapLocations` | — | `mapView`, `categoryLocations`, `supportedLangs` |
| Circles / Forums | `/circle_client/getClientCircles` | — | `id`, `name`, `description`, `icon`, `numberOfPosts`, `lastPostDate` |
| Semester Dates | `/mobitti/getSchoolSemesterDates` | — | Semester list (`displayStartDate`, `displayEndDate`, `displaySemester`) |
| Campus News | `/mobitti/getNews` | `forApp=true` | `data`, `categories` |
| Union Membership | `/mobitti/isStudentInUnion` | — | Boolean `data` + localized status strings |
| Emergency Contact | `/mobitti/getEmergencyPhoneNumber` | — | Campus emergency number |
| Role Tabs Config | `/mobitti/getTabsForClub` | — | Role navigation tabs |
| Pre-Login Config | `/mobitti/getApplicationDataBeforeLogin` | — | `s3PublicUrlPrefix`, terms/privacy URLs |
| Profile Stats | `/mobitti/getUserProfileStatistics` | — | `supportStatistics`, `statisticsUrl` |

---

## 3. Secondary Endpoints (Discovered in `libapp.so`)

Identified in the app binary for future expansion (not all live-verified):

| Category | Endpoints | Notes |
| :--- | :--- | :--- |
| Homepage Summary | `/mobitti/getSummaryPageInfoWithShortMenu` | Uses `superClubId=56`, `roleId=1`, `token`, `deviceId`, `lang` |
| Message Actions | `/mobitti/markUserMessageAsRead`, `/mobitti/deleteUserMessage` | Params: `isMobittiMessage`, `idToDelete` (use only if explicit user write-back is desired) |
| Schedule / Calendar | `getAllSemesters`, `getCalendarEvents`, `getSemesterEvents` | Returns `courseName`, `courseCode`, `dayOfWeek`, `startTime`, `endTime`, `building`, `campus`, `linkToMap` |
| Phonebook | `/mobitti/getProfileForPhoneBookSearch`<br>`/mobitti/getPhoneBookUsersForNameFilter`<br>`/mobitti/getPhoneBookUserUsersForFilter`<br>`/mobitti/getPhoneBookUserProfileImage` | All `POST` form-encoded with `lang`, `token`, `clubId=256`, `deviceId`, plus `searchParam` (name search), `searchParam` + `filters` (filter search), or `userId` (contact photo) |
| Forum Interactions | `/getClientPostsForCircle`, `/getClientCirclePostComments`, `/addLikeToPost`, `/removeLikeFromPost` | Posts, comments, likes inside circles |
| Procedures | `/getOrgProcedureList`, `/getOrgProcedure` | University documents/procedures |

---

## 4. Better BGU Mobile Architecture, Security & Integration Rules

### 4.1 Client Isolation & Transport Security
- **Zero-backend, device-only:** Credentials and Mobitti session tokens stay strictly on-device.
- **Isolated `OkHttpClient`:** Dedicated client separate from Moodle (`MoodleCookieJar` / Akamai circuit breaker), Gezer (`PHPSESSID`), and BGU4U (`BGU_SC`), configured with `followSslRedirects(false)`, `CookieJar.NO_COOKIES`, and standard system TLS trust anchors (`network_security_config.xml` enforces `cleartextTrafficPermitted="false"`).
- **Media CDN isolation:** Load `cfacademic.mobitti.com` images strictly via Coil's cookie-less `externalImageHttpClient`, never attaching Moodle/Gezer/BGU4U cookies or Mobitti session tokens.
- **External links:** Route any `imageLink` or HTML anchor tap through `ExternalLinkOpener` / `ExternalUrlPolicy` (strict URI scheme allowlist).

### 4.2 Auth, Persistent `device_id`, Token Refresh & Account-Lockout Guard
1. **Per-install `device_id`:** Generate a cryptographically random 16-hex-character string (`SecureRandom`) once on first Mobitti use, persist it in `CredentialStore` (encrypted via Android Keystore AES-256-GCM), and reuse it across `RashimAppSrv` and `MobittiController` requests. Never hardcode a shared `device_id`. Clear on full sign-out / account switch.
2. **Encrypted token storage:** Store the Mobitti session `token` UUID in `CredentialStore` (Android Keystore AES-256-GCM) alongside existing Moodle/Gezer secrets, and wipe it in `CredentialStore.clear()` / `SignOutCoordinator`.
3. **Single-flight lazy relogin:**
   - Guard token refresh with a `Mutex` so concurrent requests don't trigger parallel logins.
   - Send requests with the cached `token` first; only call `RashimAppSrv` (`req=203`, `<usingStoredCredentials>true</usingStoredCredentials>` on relogin / `false` on initial login, `User-Agent: Dart/3.8 (dart:io)`, `Content-Type: application/x-www-form-urlencoded; charset=UTF-8`) when no token is cached or a response fails with `1008` (`"Session Expired"`), `1022`, `er1004`, or `ret_code=350`.
   - Retry the failed request **at most once** after refreshing the token. If the retry still returns `er1004`, immediately invalidate the rejected token in memory and `CredentialStore` and record a redacted diagnostic entry in `ApiErrorLogger` so manual Retry starts cleanly.
4. **Account-lockout guard (critical):** If `req=203` returns **`ret_code=13`** (wrong username or password, e.g. user changed their BGU password), immediately:
   - Stop retrying (`MobittiAuthException(isInvalidCredentials = true)`),
   - Clear the cached Mobitti session token and set a persisted auth-paused flag so background `WorkManager` sync does not keep hitting `RashimAppSrv`,
   - Surface a re-authentication banner prompting the user to update their BGU password in Settings/Sign-in without silently wiping unrelated offline Moodle data.
5. **Diagnostics & PII redaction:** Never log `appRequest`, `<pass>`, `token`, `studentId`, or `queryUrl` to Logcat; extend `LogRedactor` to scrub Mobitti `token=`, `appRequest=`, `<pass>...</pass>`, and `studentId` patterns from any error logs.
6. **Coexistence with official MyBGU:** Both apps coexist cleanly — if Mobitti invalidates an older token when the other app logs in, the next request transparently refreshes via `req=203`.

### 4.3 Local Read State, UI Integration & Background Policy
- **Exams (`ExamsScreen` → Upcoming tab):** `MobittiExamMatchRules` merges Mobitti exam hours, buildings, rooms, and campuses onto Gezer `exam_records` (and shows Mobitti upcoming exams standalone even before a Gezer Israeli ID is entered, keeping the ID gate solely on the **Gezer** grades/scans tab).
- **Private Announcements (`AllAnnouncementsScreen` → `BGU Inbox` tab):** Fetches strictly `getClientMessages(moduleId=646, onlyInFeed=false)` into Room (`mobitti_messages`), unified under the Notifications unread badge. Read state is strictly **local-only** in Room (never mutates remote Mobitti state via `markUserMessageAsRead` or `deleteUserMessage`).
- **Background sync:** Not scheduled for Mobitti currently; sync runs on-demand when opening/refreshing `Exams` or `BGU Inbox`. If background polling is added in the future, note that official MyBGU pushes rely on Mobitti's private Firebase project (`mobitti-bgu`), so third-party apps must poll via `WorkManager` respecting Quiet Hours (`00:00–06:00`) and the `ret_code=13` pause guard.

### 4.4 Calendar Export Upgrade
- Upgrade `CalendarExportHelper` / `IcsCalendarBuilder.buildExamEventSpec` to build **timed** `.ics` `VEVENT`s and native `CalendarContract` intents whenever Mobitti provides `startTime` (defaulting duration when `endTime == null`, e.g. 3 hours, with `LOCATION` populated from `campus` / `building` / `room` when assigned), falling back cleanly to all-day events when only a Gezer date is available — never relying on Mobitti's custom `MobittiCalendar://` scheme.
