package com.betterbgu.app.feature.coursehub

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CourseHubRulesTest {

    private val nowMs = 1_765_000_000_000L
    private val dayMs = 24L * 60L * 60L * 1000L

    private fun makeAssignment(
        assignId: Long,
        dueDateMs: Long,
        extensionDueDateMs: Long = 0L,
        submissionStatus: String = "new",
        isGraded: Boolean = false,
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

    @Test
    fun excludesStaleOverdueMoreThanSevenDaysOld() {
        val stale = makeAssignment(assignId = 1, dueDateMs = nowMs - (8 * dayMs))
        val selected = CourseHubRules.selectAtAGlanceNextDue(listOf(stale), nowMs)
        assertNull(selected)
    }

    @Test
    fun includesRecentOverdueWithinSevenDays() {
        val recent = makeAssignment(assignId = 2, dueDateMs = nowMs - (3 * dayMs))
        val stale = makeAssignment(assignId = 1, dueDateMs = nowMs - (10 * dayMs))
        val selected = CourseHubRules.selectAtAGlanceNextDue(listOf(stale, recent), nowMs)
        assertNotNull(selected)
        assertEquals(2L, selected!!.first.assignId)
        assertEquals(AssignmentDisplayState.OVERDUE, selected.second)
    }

    @Test
    fun prefersUpcomingOverOverdueAndSkipsMuted() {
        val mutedSoon = makeAssignment(assignId = 1, dueDateMs = nowMs + dayMs, isMuted = true)
        val upcoming = makeAssignment(assignId = 2, dueDateMs = nowMs + (3 * dayMs))
        val recentOverdue = makeAssignment(assignId = 3, dueDateMs = nowMs - (2 * dayMs))
        val selected = CourseHubRules.selectAtAGlanceNextDue(
            listOf(mutedSoon, upcoming, recentOverdue),
            nowMs,
        )
        assertNotNull(selected)
        assertEquals(2L, selected!!.first.assignId)
        assertEquals(AssignmentDisplayState.UPCOMING, selected.second)
    }

    @Test
    fun resolvesCourseSectionBackActionBasedOnCurrentWorkspaceState() {
        // Entered Landscape (no CourseHub below), still Landscape -> standard pop straight to Courses
        assertEquals(
            CourseSectionBackAction.POP_BACK_STACK,
            CourseHubRules.resolveCourseSectionBackAction(useWorkspace = true, hasCourseHubBelow = false),
        )
        // Entered Landscape (no CourseHub below), rotated to Portrait -> navigate to CourseHub
        assertEquals(
            CourseSectionBackAction.NAVIGATE_TO_COURSE_HUB,
            CourseHubRules.resolveCourseSectionBackAction(useWorkspace = false, hasCourseHubBelow = false),
        )
        // Entered Portrait (CourseHub below), still Portrait -> standard pop back to CourseHub
        assertEquals(
            CourseSectionBackAction.POP_BACK_STACK,
            CourseHubRules.resolveCourseSectionBackAction(useWorkspace = false, hasCourseHubBelow = true),
        )
        // Entered Portrait (CourseHub below), rotated to Landscape -> pop past CourseHub straight to Courses
        assertEquals(
            CourseSectionBackAction.EXIT_PAST_COURSE_HUB,
            CourseHubRules.resolveCourseSectionBackAction(useWorkspace = true, hasCourseHubBelow = true),
        )
    }

    @Test
    fun resolvesInPlaceSectionBackTargetForCoursePageJumps() {
        assertEquals(
            CourseSection.COURSE_PAGE,
            CourseHubRules.resolveInPlaceSectionBackTarget(
                activeSection = CourseSection.ZOOM,
                returnSectionAfterJump = CourseSection.COURSE_PAGE,
            ),
        )
        assertEquals(
            CourseSection.COURSE_PAGE,
            CourseHubRules.resolveInPlaceSectionBackTarget(
                activeSection = CourseSection.ANNOUNCEMENTS,
                returnSectionAfterJump = CourseSection.COURSE_PAGE,
            ),
        )
        // Already on Course Page -> no in-place back target (pop to Course Hub / Courses)
        assertNull(
            CourseHubRules.resolveInPlaceSectionBackTarget(
                activeSection = CourseSection.COURSE_PAGE,
                returnSectionAfterJump = CourseSection.COURSE_PAGE,
            ),
        )
        // Direct section entry or switcher/sidebar switch -> no in-place back target
        assertNull(
            CourseHubRules.resolveInPlaceSectionBackTarget(
                activeSection = CourseSection.ZOOM,
                returnSectionAfterJump = null,
            ),
        )
    }

    @Test
    fun formatCompactGradeBadgeStripsRedundantTrailingZeros() {
        assertEquals("92", CourseHubRules.formatCompactGradeBadge("92.00"))
        assertEquals("85.5", CourseHubRules.formatCompactGradeBadge("85.50"))
        assertEquals("92%", CourseHubRules.formatCompactGradeBadge("92.00 %"))
        assertEquals("85.5%", CourseHubRules.formatCompactGradeBadge("85.50%"))
        assertEquals("עובר", CourseHubRules.formatCompactGradeBadge("עובר"))
        assertNull(CourseHubRules.formatCompactGradeBadge("-"))
        assertNull(CourseHubRules.formatCompactGradeBadge("   "))
    }
}
