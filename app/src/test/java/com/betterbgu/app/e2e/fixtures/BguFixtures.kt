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

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
}
