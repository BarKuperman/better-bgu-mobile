package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.database.AssignmentEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class AssignmentReminderRulesTest {

    private val nowMs = 1_765_000_000_000L
    private val hourMs = 3_600_000L

    private fun sampleAssignment(
        assignId: Long,
        dueDateMs: Long,
        extensionDueDateMs: Long = 0L,
        submissionStatus: String = "new",
        isGraded: Boolean = false,
        noSubmissions: Boolean = false,
        lastRemindedDueMs: Long = 0L,
        isMuted: Boolean = false,
    ) = AssignmentEntity(
        assignId = assignId,
        cmId = assignId + 1000,
        courseId = 68800L,
        courseName = "Algorithms",
        name = "HW #$assignId",
        introHtml = "",
        activityHtml = "",
        dueDateMs = dueDateMs,
        allowSubmissionsFromMs = 0L,
        cutoffDateMs = 0L,
        extensionDueDateMs = extensionDueDateMs,
        maxGrade = 100,
        isTeamSubmission = false,
        noSubmissions = noSubmissions,
        introAttachmentsJson = null,
        submissionStatus = submissionStatus,
        gradingStatus = if (isGraded) "graded" else "notgraded",
        isGraded = isGraded,
        isLocked = false,
        submittedAtMs = 0L,
        submittedFilesJson = null,
        submittedTextHtml = "",
        gradeForDisplay = if (isGraded) "90" else "",
        gradedAtMs = 0L,
        feedbackCommentHtml = "",
        feedbackFilesJson = null,
        assignUrl = "https://moodle.bgu.ac.il/moodle/mod/assign/view.php?id=${assignId + 1000}",
        statusSyncedAt = nowMs,
        lastSyncedAt = nowMs,
        lastRemindedDueMs = lastRemindedDueMs,
        isMuted = isMuted,
    )

    @Test
    fun selectsOnlyUnsubmittedUpcomingWithinLeadWindowAndNotYetReminded() {
        val items = listOf(
            // Eligible: due in 5h (within 24h)
            sampleAssignment(assignId = 1, dueDateMs = nowMs + 5 * hourMs),
            // Eligible: due in 20h, sorted after #1
            sampleAssignment(assignId = 2, dueDateMs = nowMs + 20 * hourMs),
            // Skipped: due in 30h (outside 24h)
            sampleAssignment(assignId = 3, dueDateMs = nowMs + 30 * hourMs),
            // Skipped: already overdue
            sampleAssignment(assignId = 4, dueDateMs = nowMs - 2 * hourMs),
            // Skipped: already submitted
            sampleAssignment(assignId = 5, dueDateMs = nowMs + 4 * hourMs, submissionStatus = "submitted"),
            // Skipped: already graded
            sampleAssignment(assignId = 6, dueDateMs = nowMs + 4 * hourMs, isGraded = true),
            // Skipped: already reminded for this exact due date
            sampleAssignment(assignId = 7, dueDateMs = nowMs + 6 * hourMs, lastRemindedDueMs = nowMs + 6 * hourMs),
            // Skipped: no submissions required
            sampleAssignment(assignId = 8, dueDateMs = nowMs + 6 * hourMs, noSubmissions = true),
            // Skipped: no due date
            sampleAssignment(assignId = 9, dueDateMs = 0L),
            // Skipped: muted assignment
            sampleAssignment(assignId = 10, dueDateMs = nowMs + 3 * hourMs, isMuted = true),
        )

        val selected = AssignmentReminderRules.selectDueSoonToRemind(
            assignments = items,
            nowMs = nowMs,
            leadHours = 24,
        )

        assertEquals(listOf(1L, 2L), selected.map { it.assignId })
    }

    @Test
    fun reRemindsWhenExtensionChangesEffectiveDueDate() {
        val originalDue = nowMs - 2 * hourMs
        val extendedDue = nowMs + 10 * hourMs
        val item = sampleAssignment(
            assignId = 42,
            dueDateMs = originalDue,
            extensionDueDateMs = extendedDue,
            lastRemindedDueMs = originalDue,
        )

        val selected = AssignmentReminderRules.selectDueSoonToRemind(
            assignments = listOf(item),
            nowMs = nowMs,
            leadHours = 24,
        )

        assertEquals(listOf(42L), selected.map { it.assignId })
    }

    @Test
    fun selectsOnlyUnfinishedUnmutedQuizzesClosingWithinLeadWindow() {
        fun sampleQuiz(
            quizId: Long,
            timeCloseMs: Long,
            latestState: String = "",
            hasInProgress: Boolean = false,
            bestGradeRaw: Double? = null,
            lastRemindedCloseMs: Long = 0L,
            isMuted: Boolean = false,
        ) = com.betterbgu.app.core.database.QuizEntity(
            quizId = quizId,
            cmId = quizId + 5000,
            courseId = 68800L,
            courseName = "Algorithms",
            name = "Quiz #$quizId",
            introHtml = "",
            introAttachmentsJson = null,
            timeOpenMs = 0L,
            timeCloseMs = timeCloseMs,
            timeLimitSec = 0,
            overdueHandling = "",
            gracePeriodSec = 0,
            maxAttempts = 1,
            gradeMethod = 1,
            maxGrade = 100.0,
            sumGrades = 10.0,
            hasQuestions = true,
            hasPassword = false,
            attemptCount = if (latestState.isNotBlank()) 1 else 0,
            hasInProgressAttempt = hasInProgress,
            inProgressAttemptId = if (hasInProgress) 99L else 0L,
            inProgressTimeStartMs = 0L,
            bestGradeRaw = bestGradeRaw,
            bestGradeFormatted = if (bestGradeRaw != null) "$bestGradeRaw" else "",
            latestAttemptState = latestState,
            latestFinishedAtMs = 0L,
            attemptsJson = null,
            accessRulesJson = null,
            preventAccessReasonsJson = null,
            canReviewMyAttempts = true,
            quizUrl = "https://moodle.bgu.ac.il/moodle/mod/quiz/view.php?id=${quizId + 5000}",
            statusSyncedAt = nowMs,
            lastSyncedAt = nowMs,
            lastRemindedCloseMs = lastRemindedCloseMs,
            isMuted = isMuted,
        )

        val quizzes = listOf(
            sampleQuiz(quizId = 1, timeCloseMs = nowMs + 6 * hourMs), // eligible
            sampleQuiz(quizId = 2, timeCloseMs = nowMs + 3 * hourMs, latestState = "inprogress", hasInProgress = true), // eligible (in progress!)
            sampleQuiz(quizId = 3, timeCloseMs = nowMs + 30 * hourMs), // too far
            sampleQuiz(quizId = 4, timeCloseMs = nowMs - hourMs), // already closed
            sampleQuiz(quizId = 5, timeCloseMs = nowMs + 4 * hourMs, latestState = "finished"), // finished
            sampleQuiz(quizId = 6, timeCloseMs = nowMs + 4 * hourMs, bestGradeRaw = 95.0), // graded
            sampleQuiz(quizId = 7, timeCloseMs = nowMs + 5 * hourMs, lastRemindedCloseMs = nowMs + 5 * hourMs), // reminded
            sampleQuiz(quizId = 8, timeCloseMs = nowMs + 5 * hourMs, isMuted = true), // muted
        )

        val selected = AssignmentReminderRules.selectQuizzesDueSoonToRemind(
            quizzes = quizzes,
            nowMs = nowMs,
            leadHours = 24,
        )
        assertEquals(listOf(2L, 1L), selected.map { it.quizId })
    }
}
