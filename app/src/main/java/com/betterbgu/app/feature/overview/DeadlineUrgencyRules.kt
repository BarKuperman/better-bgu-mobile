package com.betterbgu.app.feature.overview

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.QuizDisplayState

/**
 * Shared pure-JVM urgency counting rules over cached assignments and quizzes.
 *
 * Used by the top-level Deadlines navigation badge so urgency semantics are never duplicated
 * across screens and remain completely independent of local day/course/type filters.
 *
 * Actionable urgency definition:
 * - Muted items are excluded.
 * - Assignments: [AssignmentDisplayState.OVERDUE] or [AssignmentDisplayState.DUE_SOON].
 * - Quizzes: [QuizDisplayState.IN_PROGRESS] or [QuizDisplayState.DUE_SOON]
 *   ([QuizDisplayState.CLOSED] is intentionally excluded because closed quizzes can no longer
 *   be submitted, though they remain visible in the Deadlines Overdue & Closed section).
 */
object DeadlineUrgencyRules {

    fun isUrgentAssignment(entity: AssignmentEntity, nowMs: Long): Boolean {
        if (entity.isMuted) return false
        val state = MoodleAssignmentsGradesParsers.classifyAssignmentState(
            submissionStatus = entity.submissionStatus,
            isGraded = entity.isGraded,
            gradeForDisplay = entity.gradeForDisplay,
            dueDateMs = entity.dueDateMs,
            extensionDueDateMs = entity.extensionDueDateMs,
            nowMs = nowMs,
        )
        return state == AssignmentDisplayState.OVERDUE || state == AssignmentDisplayState.DUE_SOON
    }

    fun isUrgentQuiz(entity: QuizEntity, nowMs: Long): Boolean {
        if (entity.isMuted) return false
        val state = MoodleQuizParsers.classifyQuizState(
            hasInProgressAttempt = entity.hasInProgressAttempt,
            attemptCount = entity.attemptCount,
            maxAttempts = entity.maxAttempts,
            latestAttemptState = entity.latestAttemptState,
            bestGradeRaw = entity.bestGradeRaw,
            bestGradeFormatted = entity.bestGradeFormatted,
            timeOpenMs = entity.timeOpenMs,
            timeCloseMs = entity.timeCloseMs,
            nowMs = nowMs,
        )
        return state == QuizDisplayState.IN_PROGRESS || state == QuizDisplayState.DUE_SOON
    }

    fun isUrgentItem(item: DeadlineItemUi): Boolean = when (item) {
        is DeadlineItemUi.AssignmentItem ->
            !item.row.entity.isMuted &&
                (item.row.state == AssignmentDisplayState.OVERDUE ||
                    item.row.state == AssignmentDisplayState.DUE_SOON)
        is DeadlineItemUi.QuizItem ->
            !item.row.entity.isMuted &&
                (item.row.state == QuizDisplayState.IN_PROGRESS ||
                    item.row.state == QuizDisplayState.DUE_SOON)
        is DeadlineItemUi.ExamItem -> false
    }

    fun countUrgentDeadlines(
        assignments: List<AssignmentEntity>,
        quizzes: List<QuizEntity>,
        nowMs: Long,
    ): Int {
        val urgentAssignments = assignments.count { isUrgentAssignment(it, nowMs) }
        val urgentQuizzes = quizzes.count { isUrgentQuiz(it, nowMs) }
        return urgentAssignments + urgentQuizzes
    }
}
