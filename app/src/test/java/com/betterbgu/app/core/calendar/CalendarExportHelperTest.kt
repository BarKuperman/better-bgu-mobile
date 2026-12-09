package com.betterbgu.app.core.calendar

import com.betterbgu.app.core.database.AssignmentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarExportHelperTest {

    private fun sampleAssignment(
        id: Long = 101L,
        courseId: Long = 1L,
        courseName: String = "Data Structures",
        name: String = "HW 3: Trees, Heaps; Hashing",
        dueDateMs: Long = 1_770_000_000_000L,
        extensionDueDateMs: Long = 0L,
        submissionStatus: String = "new",
        isGraded: Boolean = false,
        isMuted: Boolean = false,
        assignUrl: String = "https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=999",
    ): AssignmentEntity = AssignmentEntity(
        assignId = id,
        cmId = 999L,
        courseId = courseId,
        courseName = courseName,
        name = name,
        introHtml = "",
        activityHtml = "",
        dueDateMs = dueDateMs,
        cutoffDateMs = 0L,
        allowSubmissionsFromMs = 0L,
        extensionDueDateMs = extensionDueDateMs,
        maxGrade = 100,
        isTeamSubmission = false,
        noSubmissions = false,
        submissionStatus = submissionStatus,
        gradingStatus = "",
        gradeForDisplay = "",
        isGraded = isGraded,
        isLocked = false,
        submittedAtMs = 0L,
        gradedAtMs = 0L,
        feedbackCommentHtml = "",
        introAttachmentsJson = "[]",
        submittedFilesJson = "[]",
        submittedTextHtml = "",
        feedbackFilesJson = "[]",
        assignUrl = assignUrl,
        lastSyncedAt = 1L,
        statusSyncedAt = 1L,
        lastRemindedDueMs = 0L,
        isMuted = isMuted,
    )

    @Test
    fun buildEventSpecSchedules30MinutesEndingAtEffectiveDueDate() {
        val due = 1_770_000_000_000L
        val ext = due + 86_400_000L
        val spec = IcsCalendarBuilder.buildEventSpec(
            sampleAssignment(id = 42L, dueDateMs = due, extensionDueDateMs = ext),
        )
        assertNotNull(spec)
        assertEquals("betterbgu-assign-42@moodle.bgu.ac.il", spec!!.uid)
        assertEquals("HW 3: Trees, Heaps; Hashing — Data Structures", spec.title)
        assertEquals(ext - IcsCalendarBuilder.EVENT_DURATION_MS, spec.startMs)
        assertEquals(ext, spec.endMs)
        assertTrue(spec.description.contains("Extended due date:"))
        assertTrue(spec.description.contains("https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=999"))
    }

    @Test
    fun buildEventSpecReturnsNullWhenNoDueDate() {
        assertNull(IcsCalendarBuilder.buildEventSpec(sampleAssignment(dueDateMs = 0L)))
    }

    @Test
    fun selectExportableUpcomingFiltersMutedSubmittedGradedPastAndUndated() {
        val now = 1_770_000_000_000L
        val list = listOf(
            sampleAssignment(id = 1L, dueDateMs = now + 7_200_000L), // valid (later)
            sampleAssignment(id = 2L, dueDateMs = now + 3_600_000L), // valid (earlier)
            sampleAssignment(id = 3L, dueDateMs = now + 3_600_000L, isMuted = true), // muted
            sampleAssignment(id = 4L, dueDateMs = now + 3_600_000L, submissionStatus = "submitted"), // submitted
            sampleAssignment(id = 5L, dueDateMs = now + 3_600_000L, isGraded = true), // graded
            sampleAssignment(id = 6L, dueDateMs = now - 3_600_000L), // past
            sampleAssignment(id = 7L, dueDateMs = 0L), // undated
        )

        val selected = IcsCalendarBuilder.selectExportableUpcoming(list, nowMs = now)
        assertEquals(listOf(2L, 1L), selected.map { it.assignId })
    }

    @Test
    fun buildIcsContentProducesValidEscapedFoldedRfc5545Document() {
        val hebrewName = "תרגיל בית 4 — אלגוריתמים בגרפים עם שם ארוך מאוד שמחייב קיפול שורות תקני לפי RFC 5545"
        val ics = IcsCalendarBuilder.buildIcsContent(
            assignments = listOf(
                sampleAssignment(
                    id = 77L,
                    name = hebrewName,
                    courseName = "Algorithms, Part 1; Spring\\2026",
                    dueDateMs = 1_770_000_000_000L,
                ),
            ),
            reminderHoursBefore = 24,
            generatedAtMs = 1_769_900_000_000L,
        )

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertTrue(ics.contains("UID:betterbgu-assign-77@moodle.bgu.ac.il\r\n"))
        assertTrue(ics.contains("TRIGGER:-PT24H\r\n"))
        assertTrue(ics.contains("TRIGGER:-PT1H\r\n"))

        // Unfold and verify RFC 5545 escaping preserved Hebrew & special characters intact
        val unfolded = ics.replace("\r\n ", "")
        assertTrue(unfolded.contains("Algorithms\\, Part 1\\; Spring\\\\2026"))
        assertTrue(unfolded.contains(hebrewName))

        // Every folded line must be <= 75 UTF-8 bytes
        val rawLines = ics.split("\r\n").filter { it.isNotEmpty() }
        for (line in rawLines) {
            assertTrue("Line exceeded 75 UTF-8 bytes: ${line.toByteArray(Charsets.UTF_8).size}", line.toByteArray(Charsets.UTF_8).size <= 75)
        }
    }

    @Test
    fun buildIcsContentOmitsDuplicate1HourAlarmWhenReminderIs1Hour() {
        val ics = IcsCalendarBuilder.buildIcsContent(
            assignments = listOf(sampleAssignment(id = 88L)),
            reminderHoursBefore = 1,
        )
        val alarmCount = Regex("BEGIN:VALARM").findAll(ics).count()
        assertEquals(1, alarmCount)
        assertFalse(ics.contains("TRIGGER:-PT24H"))
        assertTrue(ics.contains("TRIGGER:-PT1H"))
    }

    @Test
    fun buildQuizEventSpecAndMixedIcsExportIncludeActiveQuizzes() {
        val now = 1_770_000_000_000L
        val quiz = com.betterbgu.app.core.database.QuizEntity(
            quizId = 301L,
            cmId = 9301L,
            courseId = 1L,
            courseName = "Data Structures",
            name = "Weekly Quiz 2",
            introHtml = "",
            introAttachmentsJson = null,
            timeOpenMs = 0L,
            timeCloseMs = now + 10_800_000L,
            timeLimitSec = 1800,
            overdueHandling = "autosubmit",
            gracePeriodSec = 0,
            maxAttempts = 1,
            gradeMethod = 1,
            maxGrade = 100.0,
            sumGrades = 10.0,
            hasQuestions = true,
            hasPassword = false,
            attemptCount = 0,
            hasInProgressAttempt = false,
            inProgressAttemptId = 0L,
            inProgressTimeStartMs = 0L,
            bestGradeRaw = null,
            bestGradeFormatted = "",
            latestAttemptState = "",
            latestFinishedAtMs = 0L,
            attemptsJson = null,
            accessRulesJson = null,
            preventAccessReasonsJson = null,
            canReviewMyAttempts = true,
            quizUrl = "https://moodle.bgu.ac.il/moodle/mod/quiz/view.php?id=9301",
            statusSyncedAt = now,
            lastSyncedAt = now,
            lastRemindedCloseMs = 0L,
            isMuted = false,
        )
        val mutedQuiz = quiz.copy(quizId = 302L, isMuted = true)
        val finishedQuiz = quiz.copy(quizId = 303L, latestAttemptState = "finished", attemptCount = 1)

        val selected = IcsCalendarBuilder.selectExportableUpcomingQuizzes(
            quizzes = listOf(quiz, mutedQuiz, finishedQuiz),
            nowMs = now,
        )
        assertEquals(listOf(301L), selected.map { it.quizId })

        val ics = IcsCalendarBuilder.buildIcsContent(
            assignments = listOf(sampleAssignment(id = 10L, dueDateMs = now + 7_200_000L)),
            quizzes = selected,
            reminderHoursBefore = 24,
        )
        assertTrue(ics.contains("UID:betterbgu-assign-10@moodle.bgu.ac.il\r\n"))
        assertTrue(ics.contains("UID:betterbgu-quiz-301@moodle.bgu.ac.il\r\n"))
    }
}
