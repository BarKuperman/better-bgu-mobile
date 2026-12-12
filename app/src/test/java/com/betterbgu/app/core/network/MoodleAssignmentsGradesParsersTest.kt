package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleAssignmentsGradesParsersTest {

    @Test
    fun parseSiteInfoJson_extractsUserIdAndNames() {
        val raw = """
            {
              "userid": 12345,
              "username": "student1",
              "fullname": "Dana Cohen",
              "sitename": "BGU Moodle"
            }
        """.trimIndent()

        val info = MoodleAssignmentsGradesParsers.parseSiteInfoJson(raw)
        assertNotNull(info)
        assertEquals(12345L, info!!.userId)
        assertEquals("student1", info.username)
        assertEquals("Dana Cohen", info.fullName)
    }

    @Test
    fun parseAssignmentsByCoursesJson_parsesMultipleCoursesAndAttachments() {
        val raw = """
            {
              "courses": [
                {
                  "id": 68800,
                  "fullname": "Algorithms &amp; Data Structures",
                  "assignments": [
                    {
                      "id": 401,
                      "cmid": 9101,
                      "course": 68800,
                      "name": "Homework 1: Graphs",
                      "intro": "<p>Solve problems 1-4.</p>",
                      "activity": "<p>Submit PDF only.</p>",
                      "duedate": 1765000000,
                      "allowsubmissionsfromdate": 1764000000,
                      "cutoffdate": 1765100000,
                      "grade": 100,
                      "teamsubmission": 1,
                      "nosubmissions": 0,
                      "introattachments": [
                        {
                          "filename": "hw1.pdf",
                          "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/10/mod_assign/introattachment/0/hw1.pdf",
                          "filesize": 102400,
                          "mimetype": "application/pdf"
                        }
                      ]
                    }
                  ]
                }
              ],
              "warnings": []
            }
        """.trimIndent()

        val parsed = MoodleAssignmentsGradesParsers.parseAssignmentsByCoursesJson(
            rawJson = raw,
            baseUrl = "https://moodle.bgu.ac.il/moodle",
            requestedCourseIds = listOf(68800L),
        ).getValue(68800L)

        assertEquals(1, parsed.size)
        val item = parsed.first()
        assertEquals(401L, item.assignId)
        assertEquals(9101L, item.cmId)
        assertEquals(68800L, item.courseId)
        assertEquals("Algorithms & Data Structures", item.courseName)
        assertEquals("Homework 1: Graphs", item.name)
        assertEquals(1765000000L * 1000L, item.dueDateMs)
        assertTrue(item.isTeamSubmission)
        assertFalse(item.noSubmissions)
        assertEquals(1, item.introAttachments.size)
        assertEquals("hw1.pdf", item.introAttachments.first().filename)
        assertEquals("https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=9101", item.assignUrl)
    }

    @Test
    fun parseSubmissionStatusJson_handlesTeamSubmissionExtensionAndFeedback() {
        val raw = """
            {
              "gradingsummary": null,
              "lastattempt": {
                "submission": {
                  "id": 10,
                  "status": "new",
                  "timemodified": 0,
                  "plugins": []
                },
                "teamsubmission": {
                  "id": 22,
                  "status": "submitted",
                  "timemodified": 1764900000,
                  "plugins": [
                    {
                      "type": "file",
                      "fileareas": [
                        {
                          "area": "submission_files",
                          "files": [
                            {
                              "filename": "team_solution.pdf",
                              "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/10/assignsubmission_file/submission_files/22/team_solution.pdf",
                              "filesize": 204800,
                              "mimetype": "application/pdf"
                            }
                          ]
                        }
                      ]
                    },
                    {
                      "type": "onlinetext",
                      "editorfields": [
                        {
                          "name": "onlinetext",
                          "text": "<p>Team members: A & B</p>"
                        }
                      ]
                    }
                  ]
                },
                "gradingstatus": "graded",
                "locked": false,
                "extensionduedate": 1765200000
              },
              "feedback": {
                "grade": {
                  "timemodified": 1765300000
                },
                "gradefordisplay": "95.00&nbsp;/&nbsp;100.00",
                "gradeddate": 1765300000,
                "plugins": [
                  {
                    "type": "comments",
                    "editorfields": [
                      {
                        "name": "comments",
                        "text": "<p>Great proof on Q3!</p>"
                      }
                    ]
                  },
                  {
                    "type": "file",
                    "fileareas": [
                      {
                        "area": "feedback_files",
                        "files": [
                          {
                            "filename": "annotated.pdf",
                            "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/10/assignfeedback_file/feedback_files/22/annotated.pdf",
                            "filesize": 300000,
                            "mimetype": "application/pdf"
                          }
                        ]
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val status = MoodleAssignmentsGradesParsers.parseSubmissionStatusJson(raw)
        assertEquals("submitted", status.submissionStatus)
        assertEquals("graded", status.gradingStatus)
        assertTrue(status.isGraded)
        assertFalse(status.isLocked)
        assertEquals(1765200000L * 1000L, status.extensionDueDateMs)
        assertEquals(1764900000L * 1000L, status.submittedAtMs)
        assertEquals(1, status.submittedFiles.size)
        assertEquals("team_solution.pdf", status.submittedFiles.first().filename)
        assertTrue(status.submittedTextHtml.contains("Team members"))
        assertEquals("95.00 / 100.00", status.gradeForDisplay)
        assertTrue(status.feedbackCommentHtml.contains("Great proof on Q3!"))
        assertEquals(1, status.feedbackFiles.size)
        assertEquals("annotated.pdf", status.feedbackFiles.first().filename)
    }

    @Test
    fun parseCourseGradeItemsJson_mapsCategoriesAndCourseTotal() {
        val raw = """
            {
              "usergrades": [
                {
                  "courseid": 68800,
                  "userid": 12345,
                  "gradeitems": [
                    {
                      "id": 1001,
                      "itemname": "HW 1",
                      "itemtype": "mod",
                      "itemmodule": "assign",
                      "cmid": 9101,
                      "categoryid": 50,
                      "graderaw": 95,
                      "grademin": 0,
                      "grademax": 100,
                      "gradeformatted": "95.00",
                      "rangeformatted": "0&ndash;100",
                      "percentageformatted": "95.00 %",
                      "weightformatted": "20.00 %",
                      "averageformatted": "84.50",
                      "feedback": "<p>Well done</p>",
                      "gradeishidden": false,
                      "locked": false
                    },
                    {
                      "id": 1002,
                      "itemname": "Homework total",
                      "itemtype": "category",
                      "iteminstance": 50,
                      "gradeformatted": "95.00",
                      "weightformatted": "40.00 %",
                      "gradeishidden": false
                    },
                    {
                      "id": 1003,
                      "itemname": "Course total",
                      "itemtype": "course",
                      "graderaw": 91.5,
                      "grademin": 0,
                      "grademax": 100,
                      "gradeformatted": "91.50",
                      "percentageformatted": "91.50 %",
                      "gradeishidden": false
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val items = MoodleAssignmentsGradesParsers.parseCourseGradeItemsJson(
            rawJson = raw,
            courseId = 68800L,
            courseName = "Algorithms",
        )

        assertEquals(3, items.size)
        val hw1 = items[0]
        assertEquals("mod", hw1.itemType)
        assertEquals(50L, hw1.categoryId)
        assertEquals("Homework total", hw1.categoryName)
        assertEquals("95.00", hw1.gradeFormatted)
        assertEquals("0–100", hw1.rangeFormatted)
        assertEquals("84.50", hw1.averageFormatted)

        val courseTotal = items[2]
        assertEquals("course", courseTotal.itemType)
        assertEquals(91.5, courseTotal.gradeRaw!!, 0.001)
    }

    @Test
    fun parseOverviewCourseGradesJson_parsesAllCourses() {
        val raw = """
            {
              "grades": [
                {"courseid": 68800, "grade": "91.50", "rawgrade": "91.50000", "rank": 3},
                {"courseid": 68801, "grade": "-", "rawgrade": null}
              ],
              "warnings": []
            }
        """.trimIndent()

        val overview = MoodleAssignmentsGradesParsers.parseOverviewCourseGradesJson(raw)
        assertEquals(2, overview.size)
        assertEquals(68800L, overview[0].courseId)
        assertEquals("91.50", overview[0].gradeFormatted)
        assertEquals(3, overview[0].rank)
        assertEquals("-", overview[1].gradeFormatted)
        assertNull(overview[1].rank)
    }

    @Test
    fun parseCourseAssignmentsFromHtml_extractsBoostModtypeAssign() {
        val html = """
            <html><body>
              <li class="activity activity-wrapper modtype_assign" id="module-9101" data-id="9101">
                <a href="https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=9101">
                  <span class="instancename">Homework 2<span class="accesshide"> Assignment</span></span>
                </a>
              </li>
            </body></html>
        """.trimIndent()

        val parsed = MoodleAssignmentsGradesParsers.parseCourseAssignmentsFromHtml(
            html = html,
            courseId = 68800L,
            courseName = "Algorithms",
            baseUrl = "https://moodle.bgu.ac.il/moodle",
        )

        assertEquals(1, parsed.size)
        assertEquals(9101L, parsed.first().cmId)
        assertEquals("Homework 2", parsed.first().name)
    }

    @Test
    fun parseCourseGradesFromHtml_extractsUserGradeTableRows() {
        val html = """
            <html><body>
              <table class="user-grade generaltable">
                <tbody>
                  <tr>
                    <th class="column-itemname level1 category">Homework</th>
                    <td class="column-grade"></td>
                  </tr>
                  <tr>
                    <th class="column-itemname level2 item"><a href="/mod/assign/view.php?id=9101">HW 1</a></th>
                    <td class="column-weight">20 %</td>
                    <td class="column-grade">92.00</td>
                    <td class="column-range">0–100</td>
                    <td class="column-percentage">92.00 %</td>
                    <td class="column-feedback"><p>Nice work</p></td>
                  </tr>
                  <tr>
                    <th class="column-itemname level1 baggt">Course total</th>
                    <td class="column-grade">92.00</td>
                    <td class="column-percentage">92.00 %</td>
                  </tr>
                </tbody>
              </table>
            </body></html>
        """.trimIndent()

        val items = MoodleAssignmentsGradesParsers.parseCourseGradesFromHtml(
            html = html,
            courseId = 68800L,
            courseName = "Algorithms",
        )

        assertTrue(items.any { it.itemType == "mod" && it.itemName == "HW 1" && it.gradeFormatted == "92.00" })
        assertTrue(items.any { it.itemType == "course" && it.gradeFormatted == "92.00" })
    }

    @Test
    fun classifyAssignmentState_respectsExtensionAndStatusPriority() {
        val now = 1_765_000_000_000L
        val pastDue = now - 3_600_000L
        val futureExtension = now + 12L * 3_600_000L

        assertEquals(
            AssignmentDisplayState.OVERDUE,
            MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = "new",
                isGraded = false,
                gradeForDisplay = "",
                dueDateMs = pastDue,
                extensionDueDateMs = 0L,
                nowMs = now,
            ),
        )

        // Extension moves an overdue assignment into DUE_SOON
        assertEquals(
            AssignmentDisplayState.DUE_SOON,
            MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = "new",
                isGraded = false,
                gradeForDisplay = "",
                dueDateMs = pastDue,
                extensionDueDateMs = futureExtension,
                nowMs = now,
            ),
        )

        assertEquals(
            AssignmentDisplayState.GRADED,
            MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = "submitted",
                isGraded = true,
                gradeForDisplay = "95 / 100",
                dueDateMs = pastDue,
                extensionDueDateMs = 0L,
                nowMs = now,
            ),
        )
    }

    @Test
    fun extractNumericPercentage_parsesFormattedOrRawScore() {
        assertEquals(
            91.5f,
            MoodleAssignmentsGradesParsers.extractNumericPercentage("91.50 %", null, null, null)!!,
            0.01f,
        )
        assertEquals(
            80.0f,
            MoodleAssignmentsGradesParsers.extractNumericPercentage("-", 40.0, 0.0, 50.0)!!,
            0.01f,
        )
        assertNull(
            MoodleAssignmentsGradesParsers.extractNumericPercentage("-", null, 0.0, 100.0),
        )
    }
}
