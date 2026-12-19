package com.betterbgu.app.feature.overview

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.QuizEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class DeadlineUrgencyRulesTest {

    private val nowMs = 1_765_000_000_000L
    private val hourMs = 60L * 60L * 1000L
    private val dayMs = 24L * hourMs

    private fun assign(
        id: Long,
        dueDateMs: Long,
        extensionDueDateMs: Long = 0L,
        submissionStatus: String = "new",
        isGraded: Boolean = false,
        isMuted: Boolean = false,
    ) = AssignmentEntity(
        assignId = id,
        cmId = id + 100,
        courseId = 1L,
        courseName = "Course",
        name = "A$id",
        introHtml = "",
        activityHtml = "",
        dueDateMs = dueDateMs,
        allowSubmissionsFromMs = 0L,
        cutoffDateMs = 0L,
        extensionDueDateMs = extensionDueDateMs,
        maxGrade = 100,
        isTeamSubmission = false,
        noSubmissions = false,
        introAttachmentsJson = null,
        submissionStatus = submissionStatus,
        gradingStatus = if (isGraded) "graded" else "notgraded",
        isGraded = isGraded,
        isLocked = false,
        submittedAtMs = 0L,
        submittedFilesJson = null,
        submittedTextHtml = "",
        gradeForDisplay = "",
        gradedAtMs = 0L,
        feedbackCommentHtml = "",
        feedbackFilesJson = null,
        assignUrl = "",
        statusSyncedAt = nowMs,
        lastSyncedAt = nowMs,
        lastRemindedDueMs = 0L,
        isMuted = isMuted,
    )

    private fun quiz(
        id: Long,
        timeCloseMs: Long,
        hasInProgressAttempt: Boolean = false,
        attemptCount: Int = 0,
        maxAttempts: Int = 1,
        latestAttemptState: String = "",
        isMuted: Boolean = false,
    ) = QuizEntity(
        quizId = id,
        cmId = id + 500,
        courseId = 1L,
        courseName = "Course",
        name = "Q$id",
        introHtml = "",
        introAttachmentsJson = null,
        timeOpenMs = nowMs - dayMs,
        timeCloseMs = timeCloseMs,
        timeLimitSec = 3600,
        overdueHandling = "",
        gracePeriodSec = 0,
        maxAttempts = maxAttempts,
        gradeMethod = 1,
        maxGrade = 100.0,
        sumGrades = 100.0,
        hasQuestions = true,
        hasPassword = false,
        attemptCount = attemptCount,
        hasInProgressAttempt = hasInProgressAttempt,
        inProgressAttemptId = if (hasInProgressAttempt) 99L else 0L,
        inProgressTimeStartMs = 0L,
        bestGradeRaw = null,
        bestGradeFormatted = "",
        latestAttemptState = latestAttemptState,
        latestFinishedAtMs = 0L,
        attemptsJson = null,
        accessRulesJson = null,
        preventAccessReasonsJson = null,
        canReviewMyAttempts = false,
        quizUrl = "",
        statusSyncedAt = nowMs,
        lastSyncedAt = nowMs,
        lastRemindedCloseMs = 0L,
        isMuted = isMuted,
    )

    @Test
    fun countsOnlyActionableUnmutedUrgentItems() {
        val assignments = listOf(
            assign(1L, dueDateMs = nowMs - 2 * hourMs), // OVERDUE -> counted
            assign(2L, dueDateMs = nowMs + 12 * hourMs), // DUE_SOON -> counted
            assign(3L, dueDateMs = nowMs + 12 * hourMs, isMuted = true), // muted -> excluded
            assign(4L, dueDateMs = nowMs + 10 * dayMs), // UPCOMING -> excluded
            assign(5L, dueDateMs = nowMs - 2 * hourMs, submissionStatus = "submitted"), // SUBMITTED -> excluded
            assign(6L, dueDateMs = nowMs - 2 * hourMs, extensionDueDateMs = nowMs + 5 * dayMs), // extended to upcoming -> excluded
        )
        val quizzes = listOf(
            quiz(10L, timeCloseMs = nowMs + 10 * hourMs), // DUE_SOON -> counted
            quiz(11L, timeCloseMs = nowMs + 10 * dayMs, hasInProgressAttempt = true, attemptCount = 1, latestAttemptState = "inprogress"), // IN_PROGRESS -> counted
            quiz(12L, timeCloseMs = nowMs - 2 * hourMs), // CLOSED -> excluded (non-actionable)
            quiz(13L, timeCloseMs = nowMs + 10 * hourMs, isMuted = true), // muted -> excluded
            quiz(14L, timeCloseMs = nowMs + 10 * hourMs, attemptCount = 1, latestAttemptState = "finished"), // COMPLETED -> excluded
        )

        assertEquals(4, DeadlineUrgencyRules.countUrgentDeadlines(assignments, quizzes, nowMs))
    }

    @Test
    fun isUrgentItemExcludesClosedQuizzesAndMutedItems() {
        val closedQuiz = DeadlineItemUi.QuizItem(
            com.betterbgu.app.feature.quizzes.QuizRowUi(
                entity = quiz(12L, timeCloseMs = nowMs - 2 * hourMs),
                state = com.betterbgu.app.core.network.QuizDisplayState.CLOSED,
                closeText = "",
                countdownText = "",
                timeLimitText = "",
                attemptsText = "",
                courseAccentColorHex = null,
            ),
        )
        val dueSoonQuiz = DeadlineItemUi.QuizItem(
            com.betterbgu.app.feature.quizzes.QuizRowUi(
                entity = quiz(10L, timeCloseMs = nowMs + 10 * hourMs),
                state = com.betterbgu.app.core.network.QuizDisplayState.DUE_SOON,
                closeText = "",
                countdownText = "",
                timeLimitText = "",
                attemptsText = "",
                courseAccentColorHex = null,
            ),
        )
        val overdueAssignment = DeadlineItemUi.AssignmentItem(
            com.betterbgu.app.feature.assignments.AssignmentRowUi(
                entity = assign(1L, dueDateMs = nowMs - 2 * hourMs),
                state = com.betterbgu.app.core.network.AssignmentDisplayState.OVERDUE,
                dueText = "",
                extensionText = null,
                countdownText = "",
                hasIntroAttachments = false,
                courseAccentColorHex = null,
            ),
        )
        val mutedOverdueAssignment = DeadlineItemUi.AssignmentItem(
            com.betterbgu.app.feature.assignments.AssignmentRowUi(
                entity = assign(3L, dueDateMs = nowMs - 2 * hourMs, isMuted = true),
                state = com.betterbgu.app.core.network.AssignmentDisplayState.OVERDUE,
                dueText = "",
                extensionText = null,
                countdownText = "",
                hasIntroAttachments = false,
                courseAccentColorHex = null,
            ),
        )

        org.junit.Assert.assertFalse(DeadlineUrgencyRules.isUrgentItem(closedQuiz))
        org.junit.Assert.assertTrue(DeadlineUrgencyRules.isUrgentItem(dueSoonQuiz))
        org.junit.Assert.assertTrue(DeadlineUrgencyRules.isUrgentItem(overdueAssignment))
        org.junit.Assert.assertFalse(DeadlineUrgencyRules.isUrgentItem(mutedOverdueAssignment))
    }
}
