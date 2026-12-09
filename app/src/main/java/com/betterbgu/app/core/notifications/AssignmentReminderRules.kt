package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.QuizEntity

/**
 * Pure JVM rules for local assignment & quiz due-date reminders (zero Moodle network calls).
 */
object AssignmentReminderRules {

    /**
     * Selects cached assignments that are:
     * - Not submitted and not graded (`submissionStatus != "submitted"` and `!isGraded`)
     * - Have an effective due date (`extensionDueDateMs` if > 0, else `dueDateMs`) strictly in the future
     * - Due within [leadHours] of [nowMs]
     * - Not already reminded for that exact effective due timestamp (`lastRemindedDueMs != effectiveDue`)
     */
    fun selectDueSoonToRemind(
        assignments: List<AssignmentEntity>,
        nowMs: Long,
        leadHours: Int,
    ): List<AssignmentEntity> {
        val windowMs = leadHours.coerceIn(1, 168) * 60L * 60L * 1000L
        return assignments.filter { item ->
            if (item.isMuted) return@filter false
            if (item.noSubmissions) return@filter false
            if (item.isGraded) return@filter false
            if (item.submissionStatus.equals("submitted", ignoreCase = true)) return@filter false
            val effectiveDue = item.effectiveDueDateMs
            if (effectiveDue <= nowMs) return@filter false
            val remaining = effectiveDue - nowMs
            remaining <= windowMs && item.lastRemindedDueMs != effectiveDue
        }.sortedBy { it.effectiveDueDateMs }
    }

    /**
     * Selects cached quizzes that are unmuted, not yet completed/graded, closing within [leadHours]
     * of [nowMs], and not already reminded for that exact close timestamp.
     */
    fun selectQuizzesDueSoonToRemind(
        quizzes: List<QuizEntity>,
        nowMs: Long,
        leadHours: Int,
    ): List<QuizEntity> {
        val windowMs = leadHours.coerceIn(1, 168) * 60L * 60L * 1000L
        return quizzes.filter { item ->
            if (item.isMuted) return@filter false
            val isCompleted = item.latestAttemptState.equals("finished", ignoreCase = true) ||
                item.bestGradeRaw != null ||
                item.bestGradeFormatted.isNotBlank()
            if (isCompleted && !item.hasInProgressAttempt) return@filter false
            val closeMs = item.timeCloseMs
            if (closeMs <= nowMs) return@filter false
            val remaining = closeMs - nowMs
            remaining <= windowMs && item.lastRemindedCloseMs != closeMs
        }.sortedBy { it.timeCloseMs }
    }
}
