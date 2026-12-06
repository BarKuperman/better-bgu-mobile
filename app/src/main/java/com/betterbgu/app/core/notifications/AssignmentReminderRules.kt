package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.database.AssignmentEntity

/**
 * Pure JVM rules for local assignment due-date reminders (zero Moodle network calls).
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
}
