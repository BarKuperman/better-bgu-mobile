package com.betterbgu.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleQuizParsersTest {

    private val baseUrl = "https://moodle.bgu.ac.il/moodle"

    @Test
    fun parseQuizzesByCoursesJsonExtractsMetadataAndFiltersHidden() {
        val raw = """
            {
              "quizzes": [
                {
                  "id": 501,
                  "coursemodule": 9901,
                  "course": 68800,
                  "name": "שאלון 1 &amp; חזרה",
                  "intro": "<p>Answer carefully.</p>",
                  "introfiles": [
                    {
                      "filename": "formula_sheet.pdf",
                      "filesize": 12345,
                      "fileurl": "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/10/mod_quiz/intro/formula_sheet.pdf",
                      "mimetype": "application/pdf"
                    }
                  ],
                  "timeopen": 1770000000,
                  "timeclose": 1770086400,
                  "timelimit": 2700,
                  "overduehandling": "autosubmit",
                  "graceperiod": 0,
                  "attempts": 2,
                  "grademethod": 1,
                  "grade": 100.0,
                  "sumgrades": 10.0,
                  "hasquestions": 1,
                  "password": "",
                  "visible": 1
                },
                {
                  "id": 502,
                  "coursemodule": 9902,
                  "course": 68800,
                  "name": "Hidden Quiz",
                  "visible": 0
                }
              ],
              "warnings": []
            }
        """.trimIndent()

        val parsed = MoodleQuizParsers.parseQuizzesByCoursesJson(
            rawJson = raw,
            baseUrl = baseUrl,
            courseNamesById = mapOf(68800L to "Algorithms"),
            requestedCourseIds = listOf(68800L),
        ).getValue(68800L)

        assertEquals(1, parsed.size)
        val q = parsed.first()
        assertEquals(501L, q.quizId)
        assertEquals(9901L, q.cmId)
        assertEquals(68800L, q.courseId)
        assertEquals("Algorithms", q.courseName)
        assertEquals("שאלון 1 & חזרה", q.name)
        assertEquals(1_770_000_000_000L, q.timeOpenMs)
        assertEquals(1_770_086_400_000L, q.timeCloseMs)
        assertEquals(2700, q.timeLimitSec)
        assertEquals(2, q.maxAttempts)
        assertEquals(100.0, q.maxGrade, 0.001)
        assertEquals(1, q.introAttachments.size)
        assertEquals("formula_sheet.pdf", q.introAttachments.first().filename)
        assertEquals("$baseUrl/mod/quiz/view.php?id=9901", q.quizUrl)
        assertFalse(q.hasPassword)
    }

    @Test
    fun parseUserAttemptsAndBestGradeComputesScaledScoreAndSkipsPreviews() {
        val attemptsJson = """
            {
              "attempts": [
                {
                  "id": 8001,
                  "quiz": 501,
                  "attempt": 1,
                  "preview": 0,
                  "state": "finished",
                  "timestart": 1770010000,
                  "timefinish": 1770011800,
                  "timemodified": 1770011800,
                  "sumgrades": 8.5
                },
                {
                  "id": 8002,
                  "quiz": 501,
                  "attempt": 2,
                  "preview": 1,
                  "state": "inprogress",
                  "timestart": 1770012000,
                  "timefinish": 0,
                  "timemodified": 1770012000,
                  "sumgrades": null
                },
                {
                  "id": 8003,
                  "quiz": 501,
                  "attempt": 2,
                  "preview": 0,
                  "state": "inprogress",
                  "timestart": 1770020000,
                  "timefinish": 0,
                  "timemodified": 1770020100,
                  "sumgrades": null
                }
              ]
            }
        """.trimIndent()

        val attempts = MoodleQuizParsers.parseUserAttemptsJson(
            rawJson = attemptsJson,
            maxGrade = 100.0,
            sumGradesMax = 10.0,
        )
        assertEquals(2, attempts.size)
        assertEquals(8001L, attempts[0].attemptId)
        assertEquals("finished", attempts[0].state)
        assertEquals("85 / 100", attempts[0].scaledGradeFormatted)
        assertEquals(8003L, attempts[1].attemptId)
        assertEquals("inprogress", attempts[1].state)
        assertEquals("", attempts[1].scaledGradeFormatted)

        val bestGrade = MoodleQuizParsers.parseUserBestGradeJson(
            rawJson = """{"hasgrade": true, "grade": 85.0}""",
            maxGrade = 100.0,
        )
        assertTrue(bestGrade.hasGrade)
        assertEquals(85.0, bestGrade.grade!!, 0.001)
        assertEquals("85 / 100", bestGrade.gradeFormatted)
    }

    @Test
    fun parseQuizAccessInfoJsonExtractsRulesAndPreventReasons() {
        val raw = """
            {
              "canattempt": false,
              "canreviewmyattempts": true,
              "accessrules": ["Time limit: 45 mins", "<p>Grading method: Highest grade</p>"],
              "preventaccessreasons": ["You have already completed all allowed attempts."]
            }
        """.trimIndent()

        val info = MoodleQuizParsers.parseQuizAccessInfoJson(raw)
        assertFalse(info.canAttempt)
        assertTrue(info.canReviewMyAttempts)
        assertEquals(listOf("Time limit: 45 mins", "Grading method: Highest grade"), info.accessRules)
        assertEquals(listOf("You have already completed all allowed attempts."), info.preventAccessReasons)
    }

    @Test
    fun parseAttemptReviewJsonExtractsMultiChoiceShortAnswerEssayMatchAndFeedback() {
        val mcqHtml = """
            <div class="que multichoice deferredfeedback correct">
              <div class="info"><h3 class="no">Question <span class="qno">1</span></h3><div class="state">Correct</div></div>
              <div class="content">
                <div class="formulation clearfix">
                  <h4 class="accesshide">Question text</h4>
                  <div class="qtext"><p>What is the runtime of binary search?</p></div>
                  <div class="ablock">
                    <div class="answer">
                      <div class="r0 correct">
                        <input type="radio" checked="checked" disabled="disabled" />
                        <div class="d-flex">O(log n)</div>
                      </div>
                      <div class="r1">
                        <input type="radio" disabled="disabled" />
                        <div class="d-flex">O(n)</div>
                      </div>
                    </div>
                  </div>
                </div>
                <div class="outcome clearfix">
                  <div class="feedback">
                    <div class="generalfeedback"><p>Binary search halves the search space each step.</p></div>
                    <div class="rightanswer">The correct answer is: O(log n)</div>
                  </div>
                </div>
              </div>
            </div>
        """.trimIndent()

        val shortHtml = """
            <div class="que shortanswer deferredfeedback incorrect">
              <div class="content">
                <div class="formulation">
                  <div class="qtext"><p>Base of binary logarithm?</p></div>
                  <div class="ablock"><input type="text" value="10" readonly="readonly" /></div>
                </div>
                <div class="outcome">
                  <div class="feedback"><div class="rightanswer">The correct answer is: 2</div></div>
                </div>
              </div>
            </div>
        """.trimIndent()

        val matchHtml = """
            <div class="que match deferredfeedback partiallycorrect">
              <div class="content">
                <div class="formulation">
                  <div class="qtext"><p>Match structures to operations:</p></div>
                  <table class="answer">
                    <tr class="r0"><td class="text">Stack</td><td class="control correct"><select><option value="1" selected="selected">LIFO</option></select></td></tr>
                    <tr class="r1"><td class="text">Queue</td><td class="control incorrect"><select><option value="2" selected="selected">LIFO</option></select></td></tr>
                  </table>
                </div>
              </div>
            </div>
        """.trimIndent()

        val essayHtml = """
            <div class="que essay manualgraded complete">
              <div class="content">
                <div class="formulation">
                  <div class="qtext"><p>Explain Master Theorem.</p></div>
                  <div class="qtype_essay_response"><p>T(n) = aT(n/b) + f(n)</p></div>
                </div>
                <div class="comment"><p>Clear proof!</p></div>
              </div>
            </div>
        """.trimIndent()

        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        val reviewJson = """
            {
              "grade": "75.00",
              "attempt": {"id": 8001, "attempt": 1, "state": "finished"},
              "additionaldata": [
                {"id": "feedback", "title": "Feedback", "content": "<p>Good job!</p>"}
              ],
              "questions": [
                {"slot": 1, "number": "1", "type": "multichoice", "state": "gradedright", "status": "Correct", "mark": "1.00", "maxmark": 1.0, "html": "${esc(mcqHtml)}"},
                {"slot": 2, "number": "2", "type": "shortanswer", "state": "gradedwrong", "status": "Incorrect", "mark": "0.00", "maxmark": 1.0, "html": "${esc(shortHtml)}"},
                {"slot": 3, "number": "3", "type": "match", "state": "gradedpartial", "status": "Partially correct", "mark": "0.50", "maxmark": 1.0, "html": "${esc(matchHtml)}"},
                {"slot": 4, "number": "4", "type": "essay", "state": "needsgrading", "status": "Not yet graded", "mark": "", "maxmark": 2.0, "html": "${esc(essayHtml)}"}
              ]
            }
        """.trimIndent()

        val payload = MoodleQuizParsers.parseAttemptReviewJson(reviewJson, baseUrl, maxGrade = 100.0)
        assertNotNull(payload)
        assertEquals("75.00 / 100", payload!!.gradeFormatted)
        assertEquals("<p>Good job!</p>", payload.overallFeedbackHtml)
        assertEquals(4, payload.questions.size)

        val q1 = payload.questions[0]
        assertEquals("1.00 / 1", q1.markText)
        assertEquals(2, q1.choices.size)
        assertTrue(q1.choices[0].isSelected)
        assertEquals(true, q1.choices[0].isCorrect)
        assertFalse(q1.choices[1].isSelected)
        assertNull(q1.choices[1].isCorrect)
        assertTrue(q1.generalFeedbackHtml.contains("halves the search space"))
        assertTrue(q1.rightAnswerHtml.contains("O(log n)"))

        val q2 = payload.questions[1]
        assertEquals("10", q2.textResponse)
        assertTrue(q2.rightAnswerHtml.contains("2"))

        val q3 = payload.questions[2]
        assertEquals(2, q3.matchPairs.size)
        assertEquals("LIFO", q3.matchPairs[0].selectedAnswer)
        assertEquals(true, q3.matchPairs[0].isCorrect)
        assertEquals(false, q3.matchPairs[1].isCorrect)

        val q4 = payload.questions[3]
        assertTrue(q4.essayResponseHtml.contains("aT(n/b)"))
        assertTrue(q4.graderCommentHtml.contains("Clear proof!"))
    }

    @Test
    fun parseBoostHtmlFallbacksExtractQuizzesAndReviewQuestions() {
        val courseHtml = """
            <ul>
              <li class="activity modtype_quiz" data-id="7701">
                <a href="/moodle/mod/quiz/view.php?id=7701">
                  <span class="instancename">Weekly Quiz 3<span class="accesshide"> Quiz</span></span>
                </a>
              </li>
            </ul>
        """.trimIndent()
        val quizzes = MoodleQuizParsers.parseQuizzesFromCourseHtml(courseHtml, 68800L, "OS", baseUrl)
        assertEquals(1, quizzes.size)
        assertEquals(7701L, quizzes.first().cmId)
        assertEquals("Weekly Quiz 3", quizzes.first().name)

        val reviewHtml = """
            <table class="quizreviewsummary">
              <tr><th>Grade</th><td>90.00 out of 100.00</td></tr>
            </table>
            <div class="que truefalse correct">
              <div class="info"><h3 class="no">Question <span class="qno">1</span></h3><div class="state">Correct</div></div>
              <div class="content">
                <div class="formulation">
                  <div class="qtext"><p>Deadlock requires 4 Coffman conditions.</p></div>
                  <div class="answer">
                    <div class="r0 correct"><input type="radio" checked="checked" />True</div>
                    <div class="r1"><input type="radio" />False</div>
                  </div>
                </div>
              </div>
            </div>
        """.trimIndent()
        val parsedReview = MoodleQuizParsers.parseAttemptQuestionsFromHtml(reviewHtml, 9001L, true, baseUrl)
        assertEquals("90.00 out of 100.00", parsedReview.gradeFormatted)
        assertEquals(1, parsedReview.questions.size)
        assertEquals("truefalse", parsedReview.questions.first().type)
        assertEquals(2, parsedReview.questions.first().choices.size)
    }

    @Test
    fun classifyQuizStateCoversAllDisplayStates() {
        val now = 1_770_000_000_000L
        val hour = 3_600_000L

        assertEquals(
            QuizDisplayState.IN_PROGRESS,
            MoodleQuizParsers.classifyQuizState(true, 1, 2, "inprogress", null, "", 0L, now + 5 * hour, now),
        )
        assertEquals(
            QuizDisplayState.GRADED,
            MoodleQuizParsers.classifyQuizState(false, 1, 1, "finished", 92.0, "92 / 100", 0L, now + 5 * hour, now),
        )
        assertEquals(
            QuizDisplayState.COMPLETED,
            MoodleQuizParsers.classifyQuizState(false, 1, 1, "finished", null, "", 0L, now + 5 * hour, now),
        )
        assertEquals(
            QuizDisplayState.NOT_YET_OPEN,
            MoodleQuizParsers.classifyQuizState(false, 0, 1, "", null, "", now + 24 * hour, now + 72 * hour, now),
        )
        assertEquals(
            QuizDisplayState.CLOSED,
            MoodleQuizParsers.classifyQuizState(false, 0, 1, "", null, "", 0L, now - 2 * hour, now),
        )
        assertEquals(
            QuizDisplayState.DUE_SOON,
            MoodleQuizParsers.classifyQuizState(false, 0, 1, "", null, "", 0L, now + 12 * hour, now),
        )
        assertEquals(
            QuizDisplayState.UPCOMING,
            MoodleQuizParsers.classifyQuizState(false, 0, 1, "", null, "", 0L, now + 96 * hour, now),
        )
        assertEquals(
            QuizDisplayState.OPEN,
            MoodleQuizParsers.classifyQuizState(false, 0, 0, "", null, "", 0L, 0L, now),
        )
    }
}
