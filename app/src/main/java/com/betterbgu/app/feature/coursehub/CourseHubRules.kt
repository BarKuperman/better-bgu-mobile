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

    /**
     * Resolves what Back from a CourseSection should do based on the CURRENT layout
     * (sidebar visible vs no sidebar) rather than the orientation when the course was entered:
     * - Sidebar visible (`useWorkspace == true`): always exit the course (popping past CourseHub if present).
     * - No sidebar (`useWorkspace == false`): always return to CourseHub (popping if below, or navigating to it).
     */
    fun resolveCourseSectionBackAction(
        useWorkspace: Boolean,
        hasCourseHubBelow: Boolean,
    ): CourseSectionBackAction = when {
        useWorkspace && hasCourseHubBelow -> CourseSectionBackAction.EXIT_PAST_COURSE_HUB
        !useWorkspace && !hasCourseHubBelow -> CourseSectionBackAction.NAVIGATE_TO_COURSE_HUB
        else -> CourseSectionBackAction.POP_BACK_STACK
    }

    /**
     * When the user drilled into another section directly from an activity link on Course Page
     * (e.g. Announcements, Zoom, Videos), pressing Back should return to that originating section
     * in-place before popping the whole CourseSection route back to Course Hub / Courses.
     */
    fun resolveInPlaceSectionBackTarget(
        activeSection: CourseSection,
        returnSectionAfterJump: CourseSection?,
    ): CourseSection? = returnSectionAfterJump?.takeIf { it != activeSection }

    private val DECIMAL_GRADE_REGEX = Regex("""^(\d+)\.(\d+)(?:\s*(%))?$""")

    /**
     * Compacts numeric grade strings for tight pill badges (e.g. `"92.00"` -> `"92"`,
     * `"85.50 %"` -> `"85.5%"`) while leaving non-numeric labels intact.
     */
    fun formatCompactGradeBadge(rawGrade: String?): String? {
        val trimmed = rawGrade?.trim()?.takeIf { it.isNotEmpty() && it != "-" && it != "–" } ?: return null
        val match = DECIMAL_GRADE_REGEX.matchEntire(trimmed) ?: return trimmed
        val intPart = match.groupValues[1]
        val fracPart = match.groupValues[2].trimEnd('0')
        val pct = match.groupValues[3]
        return if (fracPart.isEmpty()) "$intPart$pct" else "$intPart.$fracPart$pct"
    }
}

enum class CourseSectionBackAction {
    POP_BACK_STACK,
    EXIT_PAST_COURSE_HUB,
    NAVIGATE_TO_COURSE_HUB,
}
