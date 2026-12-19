package com.betterbgu.app.feature.overview

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.QuizDisplayState
import com.betterbgu.app.feature.assignments.AssignmentRowUi
import com.betterbgu.app.feature.quizzes.QuizRowUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class DeadlineCalendarRulesTest {

    private val zone = DeadlineCalendarRules.ISRAEL_ZONE

    private fun israelMs(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun assignItem(
        id: Long,
        dueDateMs: Long,
        extensionDueDateMs: Long = 0L,
        state: AssignmentDisplayState = AssignmentDisplayState.UPCOMING,
    ): DeadlineItemUi.AssignmentItem = DeadlineItemUi.AssignmentItem(
        AssignmentRowUi(
            entity = AssignmentEntity(
                assignId = id,
                cmId = id + 100,
                courseId = 1L,
                courseName = "Course",
                name = "Assign $id",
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
                submissionStatus = "new",
                gradingStatus = "notgraded",
                isGraded = false,
                isLocked = false,
                submittedAtMs = 0L,
                submittedFilesJson = null,
                submittedTextHtml = "",
                gradeForDisplay = "",
                gradedAtMs = 0L,
                feedbackCommentHtml = "",
                feedbackFilesJson = null,
                assignUrl = "",
                statusSyncedAt = 0L,
                lastSyncedAt = 0L,
                lastRemindedDueMs = 0L,
                isMuted = false,
            ),
            state = state,
            dueText = "",
            countdownText = "",
            extensionText = null,
            hasIntroAttachments = false,
        ),
    )

    private fun quizItem(
        id: Long,
        timeCloseMs: Long,
        state: QuizDisplayState = QuizDisplayState.UPCOMING,
    ): DeadlineItemUi.QuizItem = DeadlineItemUi.QuizItem(
        QuizRowUi(
            entity = QuizEntity(
                quizId = id,
                cmId = id + 500,
                courseId = 1L,
                courseName = "Course",
                name = "Quiz $id",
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
                sumGrades = 100.0,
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
                canReviewMyAttempts = false,
                quizUrl = "",
                statusSyncedAt = 0L,
                lastSyncedAt = 0L,
                lastRemindedCloseMs = 0L,
                isMuted = false,
            ),
            state = state,
            closeText = "",
            countdownText = "",
            timeLimitText = "",
            attemptsText = "",
        ),
    )

    @Test
    fun extensionCrossingMidnightMovesAssignmentToNextDayInIsraelTime() {
        val original = israelMs(2026, 12, 14, 23, 55)
        val extended = israelMs(2026, 12, 15, 0, 15)
        val item = assignItem(1L, dueDateMs = original, extensionDueDateMs = extended)

        val agenda = DeadlineCalendarRules.groupAgenda(
            overdue = emptyList(),
            dueSoon = listOf(item),
            upcoming = emptyList(),
            completed = emptyList(),
            today = LocalDate.of(2026, 12, 14),
            selectedDate = null,
        )

        assertEquals(1, agenda.datedDayGroups.size)
        assertEquals(LocalDate.of(2026, 12, 15), agenda.datedDayGroups[0].date)
        assertTrue(agenda.datedDayGroups[0].label.startsWith("Tomorrow"))
    }

    @Test
    fun handlesIsraelDstTransitionsAndMonthYearBoundaries() {
        // Israel DST spring-forward is last Friday before April 2 (2026-03-27 02:00 -> 03:00).
        val beforeDst = israelMs(2026, 3, 27, 1, 30)
        val afterDst = israelMs(2026, 3, 27, 3, 30)
        assertEquals(LocalDate.of(2026, 3, 27), DeadlineCalendarRules.localDateFor(beforeDst))
        assertEquals(LocalDate.of(2026, 3, 27), DeadlineCalendarRules.localDateFor(afterDst))

        // Cross-year week header: Sunday Dec 27, 2026 .. Saturday Jan 2, 2027
        val crossYearWeekStart = DeadlineCalendarRules.weekStartFor(LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2026, 12, 27), crossYearWeekStart)
        assertEquals("Dec 2026 – Jan 2027", DeadlineCalendarRules.formatWeekHeader(crossYearWeekStart))

        // Cross-month same-year week header: Sunday Nov 29, 2026 .. Saturday Dec 5, 2026
        val crossMonthWeekStart = DeadlineCalendarRules.weekStartFor(LocalDate.of(2026, 12, 1))
        assertEquals(LocalDate.of(2026, 11, 29), crossMonthWeekStart)
        assertEquals("Nov – Dec 2026", DeadlineCalendarRules.formatWeekHeader(crossMonthWeekStart))
    }

    @Test
    fun identicalNumericIdsAndEqualTimestampsNeverCollideAndSortDeterministically() {
        val due = israelMs(2026, 12, 16, 18, 0)
        val a = assignItem(id = 42L, dueDateMs = due)
        val q = quizItem(id = 42L, timeCloseMs = due)
        val noDate = assignItem(id = 99L, dueDateMs = 0L, state = AssignmentDisplayState.NO_DUE_DATE)

        val agenda = DeadlineCalendarRules.groupAgenda(
            overdue = emptyList(),
            dueSoon = listOf(q),
            upcoming = listOf(a, noDate),
            completed = emptyList(),
            today = LocalDate.of(2026, 12, 14),
            selectedDate = null,
        )

        assertEquals(1, agenda.datedDayGroups.size)
        assertEquals(listOf("assign_42", "quiz_42"), agenda.datedDayGroups[0].items.map { it.stableKey })
        assertEquals(listOf("assign_99"), agenda.noDueDate.map { it.stableKey })
    }

    @Test
    fun localDayFilterAndWeekStripDotsReflectFilteredItems() {
        val today = LocalDate.of(2026, 12, 14) // Monday
        val weekStart = DeadlineCalendarRules.weekStartFor(today)
        assertEquals(LocalDate.of(2026, 12, 13), weekStart) // Sunday

        val overdueOnSun = assignItem(1L, dueDateMs = israelMs(2026, 12, 13, 20, 0), state = AssignmentDisplayState.OVERDUE)
        val dueOnMon = quizItem(2L, timeCloseMs = israelMs(2026, 12, 14, 15, 0), state = QuizDisplayState.DUE_SOON)
        val doneOnMon = assignItem(3L, dueDateMs = israelMs(2026, 12, 14, 12, 0), state = AssignmentDisplayState.SUBMITTED)

        val strip = DeadlineCalendarRules.buildWeekStrip(
            weekStart = weekStart,
            today = today,
            selectedDate = today,
            openItems = listOf(overdueOnSun, dueOnMon),
            completedItems = listOf(doneOnMon),
            urgentKeys = setOf(overdueOnSun.stableKey, dueOnMon.stableKey),
        )

        assertEquals(7, strip.size)
        assertTrue(strip[0].hasUrgent)
        assertEquals(1, strip[0].openCount)
        assertTrue(strip[1].isToday)
        assertTrue(strip[1].isSelected)
        assertTrue(strip[1].hasUrgent)
        assertEquals(1, strip[1].openCount)
        assertEquals(1, strip[1].completedCount)
        assertFalse(strip[2].hasUrgent)

        val dayFiltered = DeadlineCalendarRules.groupAgenda(
            overdue = listOf(overdueOnSun),
            dueSoon = listOf(dueOnMon),
            upcoming = emptyList(),
            completed = listOf(doneOnMon),
            today = today,
            selectedDate = today,
        )
        assertEquals(listOf("quiz_2"), dayFiltered.selectedDayOpen.map { it.stableKey })
        assertEquals(listOf("assign_3"), dayFiltered.selectedDayCompleted.map { it.stableKey })
    }

    @Test
    fun reconcileSelectionClearsHiddenItemsAndKeepsVisibleItems() {
        val visible = setOf("assign_1", "quiz_1")
        assertEquals("assign_1", DeadlineCalendarRules.reconcileSelection("assign_1", visible))
        assertEquals("quiz_1", DeadlineCalendarRules.reconcileSelection("quiz_1", visible))
        assertNull(DeadlineCalendarRules.reconcileSelection("assign_99", visible))
        assertNull(DeadlineCalendarRules.reconcileSelection(null, visible))
        // Restored selection must survive frame-0 empty keys while Room is still loading
        assertEquals(
            "assign_1",
            DeadlineCalendarRules.reconcileSelection("assign_1", emptySet(), isInitialLoading = true),
        )
        assertNull(
            DeadlineCalendarRules.reconcileSelection("assign_1", emptySet(), isInitialLoading = false),
        )
    }

    @Test
    fun nextMidnightDelayMsTargetsNextIsraelMidnight() {
        val beforeMidnight = israelMs(2026, 12, 14, 23, 59)
        // 60 seconds until 00:00:00 + 1 second buffer = 61_000 ms
        assertEquals(61_000L, DeadlineCalendarRules.nextMidnightDelayMs(beforeMidnight))
    }
}
