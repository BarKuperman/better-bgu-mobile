package com.betterbgu.app.e2e.fixtures

import com.betterbgu.app.core.network.gezer.GezerExamsParsers

/**
 * Reusable bilingual (Hebrew + English) BGU Moodle 4.5 and Gezer fixtures for E2E tests.
 */
object BguFixtures {

    const val DEFAULT_USERNAME = "student1"
    const val DEFAULT_PASSWORD = "secret123"
    const val DEFAULT_USER_ID = 4242L
    const val DEFAULT_GEZER_ID = "123456789"

    const val SECOND_USERNAME = "student2"
    const val SECOND_PASSWORD = "otherpass456"

    const val COURSE_OS_ID = 68800L
    const val COURSE_OS_NAME = "202.1.2081 - מערכות הפעלה (Operating Systems)"
    const val COURSE_OS_SHORT = "OS-2026A"

    const val COURSE_ALGO_ID = 68801L
    const val COURSE_ALGO_NAME = "202.1.2041 - Algorithms & Data Structures"
    const val COURSE_ALGO_SHORT = "ALGO-2026A"

    const val COURSE_STUDENT2_ID = 79900L
    const val COURSE_STUDENT2_NAME = "301.1.1011 - Linear Algebra for Student 2"
    const val COURSE_STUDENT2_SHORT = "LINALG-2026A"

    const val FORUM_NEWS_ID = 501L
    const val FORUM_NEWS_CMID = 9001L
    const val DISCUSSION_WELCOME_ID = 7001L
    const val FORUM_QA_ID = 502L
    const val FORUM_QA_CMID = 9002L
    const val DISCUSSION_QA_ID = 7002L

    const val ASSIGN_1_ID = 301L
    const val ASSIGN_1_CMID = 8001L
    const val QUIZ_1_ID = 401L
    const val QUIZ_1_CMID = 8501L
    const val QUIZ_ATTEMPT_1_ID = 9501L
    const val RESOURCE_SYLLABUS_CMID = 8801L
    const val PAGE_OVERVIEW_CMID = 8901L

    data class FakeCourse(
        val id: Long,
        val fullName: String,
        val shortName: String,
        val category: String = "Computer Science",
        val isFavourite: Boolean = true,
        val isInProgress: Boolean = true,
    )

    fun defaultCourses(): List<FakeCourse> = listOf(
        FakeCourse(
            id = COURSE_OS_ID,
            fullName = COURSE_OS_NAME,
            shortName = COURSE_OS_SHORT,
            isFavourite = true,
            isInProgress = true,
        ),
        FakeCourse(
            id = COURSE_ALGO_ID,
            fullName = COURSE_ALGO_NAME,
            shortName = COURSE_ALGO_SHORT,
            isFavourite = false,
            isInProgress = true,
        ),
    )

    fun student2Courses(): List<FakeCourse> = listOf(
        FakeCourse(
            id = COURSE_STUDENT2_ID,
            fullName = COURSE_STUDENT2_NAME,
            shortName = COURSE_STUDENT2_SHORT,
            isFavourite = true,
            isInProgress = true,
        ),
    )

    fun coursesAjaxJson(courses: List<FakeCourse>, baseUrl: String): String {
        val items = courses.joinToString(",") { course ->
            """
            {
              "id": ${course.id},
              "fullname": "${escapeJson(course.fullName)}",
              "shortname": "${escapeJson(course.shortName)}",
              "coursecategory": "${escapeJson(course.category)}",
              "viewurl": "$baseUrl/course/view.php?id=${course.id}",
              "courseimage": "",
              "isfavourite": ${course.isFavourite},
              "startdate": 1730000000,
              "enddate": 0,
              "visible": true
            }
            """.trimIndent()
        }
        return """[{"error":false,"data":{"courses":[$items],"nextoffset":${courses.size}}}]"""
    }

    fun siteInfoJson(
        userId: Long = DEFAULT_USER_ID,
        username: String = DEFAULT_USERNAME,
        fullName: String = "Student One",
    ): String = """
        {
          "userid": $userId,
          "username": "${escapeJson(username)}",
          "fullname": "${escapeJson(fullName)}",
          "sitename": "BGU Moodle"
        }
    """.trimIndent()

    fun courseContentsJson(
        courseId: Long = COURSE_OS_ID,
        baseUrl: String,
    ): String = """
        [
          {
            "id": 1001,
            "name": "מבוא לקורס (Course Intro)",
            "visible": 1,
            "summary": "<p>ברוכים הבאים לקורס מערכות הפעלה</p>",
            "section": 0,
            "uservisible": true,
            "modules": [
              {
                "id": $FORUM_NEWS_CMID,
                "name": "הודעות",
                "modname": "forum",
                "instance": $FORUM_NEWS_ID,
                "visible": 1,
                "uservisible": true,
                "url": "$baseUrl/mod/forum/view.php?id=$FORUM_NEWS_CMID"
              },
              {
                "id": $RESOURCE_SYLLABUS_CMID,
                "name": "Syllabus 2026",
                "modname": "resource",
                "instance": 601,
                "visible": 1,
                "uservisible": true,
                "url": "$baseUrl/mod/resource/view.php?id=$RESOURCE_SYLLABUS_CMID",
                "contents": [
                  {
                    "type": "file",
                    "filename": "Syllabus 2026.pdf",
                    "filepath": "/",
                    "filesize": 12800,
                    "fileurl": "$baseUrl/webservice/pluginfile.php/100/mod_resource/content/1/Syllabus%202026.pdf",
                    "timemodified": 1763200000,
                    "mimetype": "application/pdf"
                  }
                ]
              },
              {
                "id": $PAGE_OVERVIEW_CMID,
                "name": "Course Policies",
                "modname": "page",
                "instance": 701,
                "visible": 1,
                "uservisible": true,
                "url": "$baseUrl/mod/page/view.php?id=$PAGE_OVERVIEW_CMID"
              },
              {
                "id": 9101,
                "name": "Weekly Labs Subsection",
                "modname": "subsection",
                "instance": 1002,
                "visible": 1,
                "uservisible": true
              }
            ]
          },
          {
            "id": 1002,
            "name": "Weekly Labs Subsection",
            "visible": 1,
            "summary": "",
            "section": 1,
            "component": "mod_subsection",
            "itemid": 1002,
            "uservisible": true,
            "modules": [
              {
                "id": $ASSIGN_1_CMID,
                "name": "Assignment 1 - Processes & Threads",
                "modname": "assign",
                "instance": $ASSIGN_1_ID,
                "visible": 1,
                "uservisible": true,
                "url": "$baseUrl/mod/assign/view.php?id=$ASSIGN_1_CMID"
              }
            ]
          }
        ]
    """.trimIndent()

    fun forumsByCoursesJson(courseId: Long = COURSE_OS_ID): String = """
        [
          {
            "id": $FORUM_NEWS_ID,
            "course": $courseId,
            "type": "news",
            "name": "הודעות",
            "intro": "<p>הודעות הקורס</p>",
            "cmid": $FORUM_NEWS_CMID,
            "numdiscussions": 1,
            "timemodified": 1763200000
          },
          {
            "id": $FORUM_QA_ID,
            "course": $courseId,
            "type": "general",
            "name": "פורום שאלות ותשובות",
            "intro": "<p>שאלות על תרגילי הבית</p>",
            "cmid": $FORUM_QA_CMID,
            "numdiscussions": 1,
            "timemodified": 1763201000
          }
        ]
    """.trimIndent()

    fun discussionsJson(forumId: Long): String = when (forumId) {
        FORUM_NEWS_ID -> """
            {
              "discussions": [
                {
                  "id": 1,
                  "discussion": $DISCUSSION_WELCOME_ID,
                  "name": "ברוכים הבאים לסמסטר",
                  "subject": "ברוכים הבאים לסמסטר",
                  "message": "<p>שלום לכולם! אנא עיינו ב-<a href=\"https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=$ASSIGN_1_CMID\">תרגיל 1</a> וב-<a href=\"https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=$RESOURCE_SYLLABUS_CMID\">סילבוס הקורס</a>.</p>",
                  "userfullname": "פרופ׳ דנה כהן",
                  "created": 1763200000,
                  "timemodified": 1763200000,
                  "numreplies": 0,
                  "pinned": true,
                  "locked": false,
                  "attachments": []
                }
              ]
            }
        """.trimIndent()

        FORUM_QA_ID -> """
            {
              "discussions": [
                {
                  "id": 2,
                  "discussion": $DISCUSSION_QA_ID,
                  "name": "Question about Lab 1",
                  "subject": "Question about Lab 1",
                  "message": "<p>Is pthread mutex required in part B?</p>",
                  "userfullname": "Alex Student",
                  "created": 1763201000,
                  "timemodified": 1763202000,
                  "numreplies": 1,
                  "pinned": false,
                  "locked": false,
                  "attachments": []
                }
              ]
            }
        """.trimIndent()

        else -> """{"discussions":[]}"""
    }

    fun discussionPostsJson(discussionId: Long): String = when (discussionId) {
        DISCUSSION_WELCOME_ID -> """
            {
              "posts": [
                {
                  "id": 70011,
                  "parentid": 0,
                  "subject": "ברוכים הבאים לסמסטר",
                  "message": "<p>שלום לכולם! אנא עיינו ב-<a href=\"https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=$ASSIGN_1_CMID\">תרגיל 1</a> וב-<a href=\"https://moodle.bgu.ac.il/moodle/mod/resource/view.php?id=$RESOURCE_SYLLABUS_CMID\">סילבוס הקורס</a>.</p>",
                  "author": {"fullname": "פרופ׳ דנה כהן"},
                  "timecreated": 1763200000,
                  "timemodified": 1763200000,
                  "attachments": []
                }
              ]
            }
        """.trimIndent()

        DISCUSSION_QA_ID -> """
            {
              "posts": [
                {
                  "id": 70021,
                  "parentid": 0,
                  "subject": "Question about Lab 1",
                  "message": "<p>Is pthread mutex required in part B?</p>",
                  "author": {"fullname": "Alex Student"},
                  "timecreated": 1763201000,
                  "timemodified": 1763201000,
                  "attachments": []
                },
                {
                  "id": 70022,
                  "parentid": 70021,
                  "subject": "Re: Question about Lab 1",
                  "message": "<p>Yes, please guard shared state with a mutex.</p>",
                  "author": {"fullname": "TA Ron"},
                  "timecreated": 1763202000,
                  "timemodified": 1763202000,
                  "attachments": []
                }
              ]
            }
        """.trimIndent()

        else -> """{"posts":[]}"""
    }

    fun assignmentsJson(
        courseId: Long = COURSE_OS_ID,
        dueEpochSec: Long = (System.currentTimeMillis() / 1000L) + 36L * 3600L,
    ): String = """
        {
          "courses": [
            {
              "id": $courseId,
              "fullname": "${escapeJson(COURSE_OS_NAME)}",
              "shortname": "${escapeJson(COURSE_OS_SHORT)}",
              "assignments": [
                {
                  "id": $ASSIGN_1_ID,
                  "cmid": $ASSIGN_1_CMID,
                  "course": $courseId,
                  "name": "Assignment 1 - Processes & Threads",
                  "intro": "<p>Implement a multi-threaded scheduler in C.</p>",
                  "duedate": $dueEpochSec,
                  "cutoffdate": 0,
                  "allowsubmissionsfromdate": 1760000000,
                  "grade": 100,
                  "timemodified": 1763200000,
                  "introattachments": []
                }
              ]
            }
          ],
          "warnings": [
            {
              "item": "module",
              "itemid": 99999,
              "warningcode": "1",
              "message": "No access rights in module context"
            }
          ]
        }
    """.trimIndent()

    fun assignmentSubmissionStatusJson(): String = """
        {
          "lastattempt": {
            "submission": {
              "status": "new",
              "timemodified": 0,
              "plugins": []
            },
            "submissionsenabled": true,
            "locked": false,
            "graded": false,
            "canedit": true,
            "cansubmit": true,
            "gradingstatus": "notgraded"
          }
        }
    """.trimIndent()

    fun quizzesByCoursesJson(
        courseId: Long = COURSE_OS_ID,
        closeEpochSec: Long = (System.currentTimeMillis() / 1000L) + 72L * 3600L,
    ): String = """
        {
          "quizzes": [
            {
              "id": $QUIZ_1_ID,
              "course": $courseId,
              "coursemodule": $QUIZ_1_CMID,
              "name": "Quiz 1 - Virtual Memory",
              "intro": "<p>Review quiz covering paging and TLBs.</p>",
              "timeopen": 1760000000,
              "timeclose": $closeEpochSec,
              "timelimit": 1800,
              "attempts": 2,
              "grade": 100,
              "sumgrades": 10,
              "timemodified": 1763200000
            },
            {
              "id": 402,
              "course": $courseId,
              "coursemodule": 8502,
              "name": "Quiz 2 - CPU Scheduling",
              "intro": "<p>Upcoming quiz on scheduling algorithms.</p>",
              "timeopen": 1760000000,
              "timeclose": $closeEpochSec,
              "timelimit": 1200,
              "attempts": 1,
              "grade": 100,
              "sumgrades": 10,
              "timemodified": 1763200000
            }
          ],
          "warnings": []
        }
    """.trimIndent()

    fun quizUserAttemptsJson(quizId: Long = QUIZ_1_ID): String =
        if (quizId == QUIZ_1_ID) {
            """
            {
              "attempts": [
                {
                  "id": $QUIZ_ATTEMPT_1_ID,
                  "quiz": $QUIZ_1_ID,
                  "userid": $DEFAULT_USER_ID,
                  "attempt": 1,
                  "state": "finished",
                  "timestart": 1763100000,
                  "timefinish": 1763101200,
                  "sumgrades": 9.0
                }
              ],
              "warnings": []
            }
            """.trimIndent()
        } else {
            """{"attempts":[],"warnings":[]}"""
        }

    fun quizAttemptReviewJson(): String = """
        {
          "grade": "90.00",
          "attempt": {
            "id": $QUIZ_ATTEMPT_1_ID,
            "quiz": $QUIZ_1_ID,
            "attempt": 1,
            "state": "finished",
            "sumgrades": 9.0
          },
          "questions": [
            {
              "slot": 1,
              "number": "1",
              "type": "multichoice",
              "status": "Correct",
              "mark": "9.00",
              "maxmark": 10.0,
              "html": "<div class=\"que multichoice\"><div class=\"content\"><div class=\"formulation\"><div class=\"qtext\"><p>What does TLB stand for?</p></div><div class=\"ablock\"><div class=\"answer\"><div class=\"r0 correct\"><input type=\"radio\" checked=\"checked\" /><label>Translation Lookaside Buffer</label></div></div></div></div></div></div>"
            }
          ],
          "warnings": []
        }
    """.trimIndent()

    fun gradeItemsJson(courseId: Long = COURSE_OS_ID): String = """
        {
          "usergrades": [
            {
              "courseid": $courseId,
              "userid": $DEFAULT_USER_ID,
              "gradeitems": [
                {
                  "id": 11,
                  "itemname": "Assignment 1 - Processes & Threads",
                  "itemtype": "mod",
                  "itemmodule": "assign",
                  "iteminstance": $ASSIGN_1_ID,
                  "cmid": $ASSIGN_1_CMID,
                  "graderaw": 95.0,
                  "gradeformatted": "95.00",
                  "grademin": 0.0,
                  "grademax": 100.0,
                  "percentageformatted": "95.00 %",
                  "weightformatted": "30.00 %",
                  "feedback": "<p>Great synchronization!</p>"
                },
                {
                  "id": 12,
                  "itemname": "Course total",
                  "itemtype": "course",
                  "graderaw": 95.0,
                  "gradeformatted": "95.00",
                  "grademin": 0.0,
                  "grademax": 100.0,
                  "percentageformatted": "95.00 %"
                }
              ]
            }
          ],
          "warnings": []
        }
    """.trimIndent()

    fun videosListHtml(baseUrl: String): String = """
        <html><body>
          <table class="generaltable">
            <tbody>
              <tr>
                <td class="cell c0">
                  <a href="$baseUrl/blocks/video/viewvideo.php?id=55001&courseid=$COURSE_OS_ID">
                    <img src="$baseUrl/local/video_directory/thumb.php?id=55001" />
                  </a>
                </td>
                <td class="cell c1">הרצאה 1 - מבוא למערכות הפעלה</td>
                <td class="cell c2">הרצאות</td>
                <td class="cell c3">01:15:00</td>
                <td class="cell c4">פרופ׳ דנה כהן</td>
                <td class="cell c5">12/11/2026</td>
              </tr>
            </tbody>
          </table>
        </body></html>
    """.trimIndent()

    fun viewVideoHtml(baseUrl: String): String = """
        <html><body>
          <video>
            <source src="$baseUrl/webservice/pluginfile.php/100/local_bguvideos/video/lecture1.mp4" type="video/mp4" />
          </video>
        </body></html>
    """.trimIndent()

    fun zoomHtmlFallback(baseUrl: String): String = """
        <html><body>
          <div class="activity zoom">
            <a href="https://bgu.zoom.us/j/9876543210">הרצאת זום שבועית</a>
          </div>
        </body></html>
    """.trimIndent()

    fun boostAnnouncementsFallbackHtml(baseUrl: String): String = """
        <html><body>
          <table class="discussion-list">
            <tbody>
              <tr class="discussion">
                <th class="topic"><a href="$baseUrl/mod/forum/discuss.php?d=$DISCUSSION_WELCOME_ID">הודעה מגיבוי HTML</a></th>
                <td class="author">פרופ׳ דנה כהן</td>
                <td class="lastpost"><time datetime="" data-timestamp="1763200000">15 Nov 2026</time></td>
                <td class="replies">0</td>
              </tr>
            </tbody>
          </table>
        </body></html>
    """.trimIndent()

    fun akamaiAccessDeniedHtml(): String = """
        <html><head><title>Access Denied</title></head><body>
        <h1>Access Denied</h1>
        You don't have permission to access "http://moodle.bgu.ac.il/moodle/webservice/rest/server.php" on this server.<p>
        Reference #18.123456.1763200000.abcdef (errors.edgesuite.net)
        </body></html>
    """.trimIndent()

    fun gezerRecentHtmlBytes(): ByteArray = """
        <html><body>
        <h3 class="myBHebh3">הסמסטר הנוכחי</h3>
        <form name="form1" action="tiflink.php" method=POST>
          <table>
            <caption><span class="hebLargerText">שנה"ל תשפ''ז סמסטר א'</span></caption>
            <tr>
              <th scope="row">20212081</th>
              <td>מערכות הפעלה</td>
              <td>1</td>
              <td>תום סמסטר</td>
              <td>א'</td>
              <td>05.02.2027</td>
              <td>הבחינה טרם התקיימה</td>
              <td>אין</td>
            </tr>
            <tr>
              <th scope="row">20212041</th>
              <td>אלגוריתמים</td>
              <td>1</td>
              <td>תום סמסטר</td>
              <td>א'</td>
              <td>12.02.2027</td>
              <td><input type=submit name="exSCAN_TOKEN==" value="קובץ המחברת"></td>
              <td>ציון בחינה: 91 ציון סופי: 94</td>
              <td>&nbsp;</td>
              <td>&nbsp;</td>
              <td>18/02/2027 09:15:00</td>
            </tr>
          </table>
        </form>
        </body></html>
    """.trimIndent().toByteArray(GezerExamsParsers.WINDOWS_1255)

    fun gezerHistoryHtmlBytes(): ByteArray = """
        <html><body>
        <h3 class="myBHebh3">סמסטר קודם</h3>
        <form name="form2" action="tiflink.php" method=POST>
          <table>
            <caption><span class="hebLargerText">שנה"ל תשפ''ו סמסטר ב'</span></caption>
            <tr>
              <th scope="row">20211011</th>
              <td>מבוא למדעי המחשב</td>
              <td>2</td>
              <td>תום סמסטר</td>
              <td>א'</td>
              <td>07.07.2026</td>
              <td><input type=submit name="exHIST_TOKEN==" value="קובץ המחברת"></td>
              <td>ציון בחינה: 88 ציון סופי: 90</td>
              <td>&nbsp;</td>
              <td>&nbsp;</td>
              <td>13/07/2026 07:53:18</td>
            </tr>
          </table>
        </form>
        </body></html>
    """.trimIndent().toByteArray(GezerExamsParsers.WINDOWS_1255)

    fun gezerInvalidIdHtmlBytes(): ByteArray = """
        <html><body>
        <form action="main.php" method=POST>
          <span id="errorfound">נמצאו שגיאות במילוי השדות הבאים: מספר תעודת זהות שגוי</span>
          <input type="text" name="username"><input type="password" name="pass"><input type="text" name="id">
        </form>
        </body></html>
    """.trimIndent().toByteArray(GezerExamsParsers.WINDOWS_1255)

    fun minimalValidPdfBytesWithBguLeadingWhitespace(): ByteArray {
        val leadingWhitespace = byteArrayOf(0x20, 0x0D, 0x0A)
        val pdfBody = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n".toByteArray(Charsets.US_ASCII)
        return leadingWhitespace + pdfBody
    }

    const val SYLLABUS_OS_ID = 1354L
    const val SYLLABUS_SINGLE_LANG_ID = 903L

    fun courseViewHtml(
        baseUrl: String,
        courseTitle: String = COURSE_OS_NAME,
        syllabusHref: String? = "$baseUrl/local/syllabus_creator/syllabus_view.php?id=$SYLLABUS_OS_ID&amp;preview=1&amp;state=2",
    ): String {
        val buttonHtml = if (!syllabusHref.isNullOrBlank()) {
            """
            <a target="_blank" href="$syllabusHref">
              <button class="d-flex"><span>Course Syllabus</span></button>
            </a>
            """.trimIndent()
        } else {
            ""
        }
        return """
            <html><body class="path-course-view">
              <div class="page-context-header d-flex flex-column">
                <div class="page-header-headings"><h1 class="h2">$courseTitle</h1></div>
                $buttonHtml
              </div>
              <section id="region-main">
                <div class="course-content">
                  <ul>
                    <li class="activity forum modtype_forum">
                      <a href="$baseUrl/mod/forum/view.php?id=$FORUM_NEWS_CMID">הודעות</a>
                    </li>
                  </ul>
                </div>
              </section>
            </body></html>
        """.trimIndent()
    }

    fun englishSyllabusHtml(
        baseUrl: String,
        syllabusId: Long = SYLLABUS_OS_ID,
        title: String = "Introduction to Data Communications",
        descriptionText: String = "Objective: Learn core operating systems and data communications.",
    ): String = """
        <html dir="ltr" lang="en"><body>
        <div class="syllabus_body preview">
          <input type="hidden" id="syllabus_id" value="$syllabusId"/>
          <input type="hidden" id="syllabus_name_he" value="מבוא לתקשורת נתונים"/>
          <input type="hidden" id="syllabus_name_en" value="$title"/>
          <input type="hidden" id="year" value="2027"/>
          <div class="fix_on_scroll">
            <div class="course-name">$title</div>
            <div class="dropdown-menu">
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=$syllabusId&amp;preview=1&amp;state=1">Hebrew</a>
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=$syllabusId&amp;preview=1&amp;state=2">English</a>
            </div>
          </div>
          <div class="main_blocks">
            <div class="pin_blocks">
              <div class="block-container" data-order="2" data-type="course_info">
                <div class="title"><div class="text">Course Details</div></div>
                <div class="course-details">
                  <div class="course-detail course_number"><span class="course-detail-desc">Course number</span><span class="course-detail-item">0-237.1.3041</span></div>
                  <div class="course-detail academic_year"><span class="course-detail-desc">Academic year</span><span class="course-detail-item">2027</span></div>
                  <div class="course-detail semester"><span class="course-detail-desc">Semester</span><span class="course-detail-item">Fall</span></div>
                  <div class="course-detail degree_level"><span class="course-detail-desc">Degree level</span><span class="course-detail-item">B.A/B.Sc</span></div>
                  <div class="course-detail department"><span class="course-detail-desc">Department</span><span class="course-detail-item">Information System Engineering</span></div>
                  <div class="course-detail passing_grade"><span class="course-detail-desc">Passing grade</span><span class="course-detail-item">56</span></div>
                  <div class="course-detail practice_hours"><span class="course-detail-desc">Hours</span><span class="course-detail-item">4</span></div>
                  <div class="course-detail credits"><span class="course-detail-desc">Credits</span><span class="course-detail-item">3.5</span></div>
                  <div class="course-detail ects"><span class="course-detail-desc">ECTS</span><span class="course-detail-item">5.25</span></div>
                  <div class="course-detail hidden"><span class="course-detail-desc">hidden</span><span class="course-detail-item">en</span></div>
                </div>
              </div>
              <div class="block-container" data-order="1" data-type="course_staff">
                <div class="title">
                  <div class="text">Course Staff</div>
                  <select class="filter_select">
                    <option value="all_groups">All groups</option>
                    <option value="1">Group 1</option>
                    <option value="2">Group 2</option>
                  </select>
                </div>
                <div class="course-staff">
                  <div class="group-container" group="1" main_group="1">
                    <div class="lecturer-warpper">
                      <div class="more-data">
                        <div class="reception_hours"><div class="col-text">Sunday 16:00-17:00</div></div>
                        <div class="learning_mode"><div class="col-text"><div>Hybrid</div><div>18.10.2026-15.01.2027</div></div></div>
                        <div class="learning_place"><div class="col-text"><div>[26] Kreitman Building</div><div>room 6</div></div></div>
                        <div class="learning_time"><div class="col-text"><div>Sunday</div><div>13:00-16:00</div></div></div>
                      </div>
                      <div class="lecturer-info-data">
                        <div class="lecturer-name"><div class="col-text">Prof. Y. OREN</div></div>
                        <div class="lecturer-email"><div class="col-text">yos@bgu.ac.il</div></div>
                        <div class="type"><div class="col-text">Lecture</div></div>
                      </div>
                    </div>
                  </div>
                  <div class="group-container" group="2" main_group="2">
                    <div class="lecturer-warpper">
                      <div class="more-data">
                        <div class="reception_hours"><div class="col-text"></div></div>
                        <div class="learning_mode"><div class="col-text"><div>Classroom</div><div>18.10.2026-15.01.2027</div></div></div>
                        <div class="learning_place"><div class="col-text"><div>[35] Deichmann</div><div>room 311</div></div></div>
                        <div class="learning_time"><div class="col-text"><div>Wednesday</div><div>09:00-12:00</div></div></div>
                      </div>
                      <div class="lecturer-info-data">
                        <div class="lecturer-name"><div class="col-text">MR. N. DOLEV</div></div>
                        <div class="lecturer-email"><div class="col-text">nivdol@post.bgu.ac.il</div></div>
                        <div class="type"><div class="col-text">Exercise</div></div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div id="dynamic_blocks">
              <div class="block-container" data-order="3" data-type="description">
                <div class="title"><div class="text">Course Description</div></div>
                <div class="plain-text-t">$descriptionText</div>
              </div>
              <div class="block-container" data-order="4" data-type="manner_sessment">
                <div class="title"><div class="text">Evaluation Methods</div></div>
                <input id="total_weight" type="hidden" value="100"/>
                <div class="td_manner"><div class="grade_component_name">Written exam</div><div class="ms_weight">60%</div><div class="ms_comments"></div><div class="grade_component_term">At the end of the semester</div></div>
                <div class="td_manner"><div class="grade_component_name">Homework</div><div class="ms_weight">25%</div><div class="ms_comments"></div><div class="grade_component_term">During the semester</div></div>
                <div class="td_manner"><div class="grade_component_name">Quiz</div><div class="ms_weight">15%</div><div class="ms_comments">Midterm</div><div class="grade_component_term">During the semester</div></div>
              </div>
              <div class="block-container" data-order="5" data-type="study_subject">
                <div class="title"><div class="text">Course Outline and Schedule</div></div>
                <div class="border_title">
                  <div class="col_date hidden"><div class="col_text">Date</div></div>
                  <div class="col_subject"><div class="col_text">Subject</div></div>
                  <div class="col_model hidden"><div class="col_text">Lesson Format</div></div>
                  <div class="col_bib hidden"><div class="col_text">Bibliography</div></div>
                  <div class="col_other hidden"><div class="col_text">Custom Column</div></div>
                </div>
                <div class="border_rows">
                  <div class="p-study-row"><div class="num_row">1.</div><div class="sub-t">Internet structure and packet switching</div></div>
                  <div class="p-study-row"><div class="num_row">2.</div><div class="sub-t">Transport layer and TCP congestion control</div></div>
                </div>
              </div>
              <div class="block-container" data-order="6" data-type="bibliography">
                <div class="title"><div class="text">Bibliography</div></div>
                <div class="bibliography-item" is_title="false"><div class="bb_text">Kurose J. (2005). Computer networking.</div></div>
              </div>
            </div>
          </div>
        </div>
        </body></html>
    """.trimIndent()

    fun hebrewSyllabusHtml(
        baseUrl: String,
        syllabusId: Long = SYLLABUS_OS_ID,
        title: String = "מבוא לתקשורת נתונים",
    ): String = """
        <html dir="rtl" lang="he"><body>
        <div class="syllabus_body preview">
          <input type="hidden" id="syllabus_id" value="$syllabusId"/>
          <input type="hidden" id="syllabus_name_he" value="$title"/>
          <input type="hidden" id="syllabus_name_en" value="Introduction to Data Communications"/>
          <input type="hidden" id="year" value="2027"/>
          <div class="fix_on_scroll">
            <div class="course-name">$title</div>
            <div class="dropdown-menu">
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=$syllabusId&amp;preview=1&amp;state=1">עברית</a>
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=$syllabusId&amp;preview=1&amp;state=2">אנגלית</a>
            </div>
          </div>
          <div class="main_blocks">
            <div class="pin_blocks">
              <div class="block-container" data-order="2" data-type="course_info">
                <div class="title"><div class="text">פרטי הקורס</div></div>
                <div class="course-details">
                  <div class="course-detail course_number"><span class="course-detail-desc">מספר הקורס</span><span class="course-detail-item">0-237.1.3041</span></div>
                  <div class="course-detail academic_year"><span class="course-detail-desc">שנה אקדמית</span><span class="course-detail-item">תשפ"ז</span></div>
                  <div class="course-detail foreign_year"><span class="course-detail-desc">שנה לועזית</span><span class="course-detail-item">2027</span></div>
                  <div class="course-detail semester"><span class="course-detail-desc">סמסטר</span><span class="course-detail-item">א</span></div>
                  <div class="course-detail credits"><span class="course-detail-desc">נקודות זכות</span><span class="course-detail-item">3.5</span></div>
                  <div class="course-detail hidden"><span class="course-detail-desc">מוסתר</span><span class="course-detail-item">he</span></div>
                </div>
              </div>
              <div class="block-container" data-order="1" data-type="course_staff">
                <div class="title"><div class="text">צוות הקורס</div></div>
                <div class="course-staff">
                  <div class="group-container" group="1" main_group="1">
                    <div class="lecturer-warpper">
                      <div class="more-data">
                        <div class="reception_hours"><div class="col-text">בזום בקביעה מראש</div></div>
                        <div class="learning_time"><div class="col-text"><div>יום ראשון</div><div>13:00-16:00</div></div></div>
                      </div>
                      <div class="lecturer-info-data">
                        <div class="lecturer-name"><div class="col-text">פרופ׳ י. אורן</div></div>
                        <div class="lecturer-email"><div class="col-text">yos@bgu.ac.il</div></div>
                        <div class="type"><div class="col-text">שעור</div></div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div id="dynamic_blocks">
              <div class="block-container" data-order="3" data-type="free_text">
                <div class="title"><div class="text">קורסי קדם</div></div>
                <div class="editfree_text_wrapper"><div class="plain-text-t">202-12031: תכנות מערכות<br/>372-1-2102: תכנות מתקדם</div></div>
              </div>
              <div class="block-container" data-order="4" data-type="manner_sessment">
                <div class="title"><div class="text">אופן הערכה</div></div>
                <input id="total_weight" type="hidden" value="100"/>
                <div class="td_manner"><div class="grade_component_name">בחינה בכתב</div><div class="ms_weight">70%</div><div class="ms_comments">חובת מעבר</div><div class="grade_component_term">סוף הסמסטר</div></div>
                <div class="td_manner"><div class="grade_component_name">תרגילי בית</div><div class="ms_weight">30%</div><div class="ms_comments"></div><div class="grade_component_term">במהלך הסמסטר</div></div>
                <div class="td_manner"><div class="grade_component_name">בונוס</div><div class="ms_weight">ללא</div><div class="ms_comments">עד 5 נקודות בונוס</div><div class="grade_component_term"></div></div>
              </div>
            </div>
          </div>
        </div>
        </body></html>
    """.trimIndent()

    fun hebrewUnavailablePlaceholderHtml(
        baseUrl: String,
        syllabusId: Long = SYLLABUS_SINGLE_LANG_ID,
    ): String = """
        <html dir="rtl" lang="he"><body>
        <div class="syllabus_body preview">
          <input type="hidden" id="syllabus_id" value="$syllabusId"/>
          <input type="hidden" id="syllabus_name_he" value="כותבים אהבה"/>
          <input type="hidden" id="syllabus_name_en" value="Writing Love in Renaissance England"/>
          <div class="fix_on_scroll">
            <div class="dropdown-menu">
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=$syllabusId&amp;preview=1&amp;state=1">עברית</a>
              <a class="dropdown-item" href="$baseUrl/local/syllabus_creator/syllabus_view.php?id=$syllabusId&amp;preview=1&amp;state=2">אנגלית</a>
            </div>
          </div>
          <div class="main_blocks">הסילבוס אינו זמין בעברית. ניתן לצפות בו באנגלית</div>
        </div>
        </body></html>
    """.trimIndent()

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
}
