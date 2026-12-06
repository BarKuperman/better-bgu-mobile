package com.betterbgu.app.feature.coursehub

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers

/**
 * Pure JVM rules for Course Hub At-a-Glance selection (excludes muted assignments and overdue > 7 days).
 */
object CourseHubRules {
    const val STALE_OVERDUE_CUTOFF_MS: Long = 7L * 24L * 60L * 60L * 1000L

    fun selectAtAGlanceNextDue(
        assignments: List<AssignmentEntity>,
        nowMs: Long,
    ): Pair<AssignmentEntity, AssignmentDisplayState>? {
        val active = assignments.filterNot { it.isMuted }
        val classified = active.map { entity ->
            entity to MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = entity.submissionStatus,
                isGraded = entity.isGraded,
                gradeForDisplay = entity.gradeForDisplay,
                dueDateMs = entity.dueDateMs,
                extensionDueDateMs = entity.extensionDueDateMs,
                nowMs = nowMs,
            )
        }

        val nextUpcoming = classified
            .filter { (entity, state) ->
                entity.effectiveDueDateMs > 0L && (
                    state == AssignmentDisplayState.DUE_SOON ||
                        state == AssignmentDisplayState.UPCOMING ||
                        state == AssignmentDisplayState.DRAFT
                    )
            }
            .minByOrNull { it.first.effectiveDueDateMs }

        if (nextUpcoming != null) return nextUpcoming

        return classified
            .filter { (entity, state) ->
                entity.effectiveDueDateMs > 0L &&
                    state == AssignmentDisplayState.OVERDUE &&
                    (nowMs - entity.effectiveDueDateMs) <= STALE_OVERDUE_CUTOFF_MS
            }
            .maxByOrNull { it.first.effectiveDueDateMs }
    }
}
