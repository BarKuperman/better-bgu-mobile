package com.betterbgu.app.feature.overview

import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.ExamGradeStatus
import com.betterbgu.app.core.database.ExamNotebookStatus
import com.betterbgu.app.core.database.ExamRecordEntity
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
import java.time.YearMonth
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

    private fun examItem(
        id: String,
        date: LocalDate,
        moed: String = "א'",
        startTime: String? = "09:00",
        isPast: Boolean = false,
        accentHex: String? = "#2563EB",
    ): DeadlineItemUi.ExamItem {
        val moedKind = DeadlineCalendarRules.classifyExamMoedKind(moed)
        return DeadlineItemUi.ExamItem(
            CalendarExamRowUi(
                exam = ExamRecordEntity(
                    id = id,
                    semesterOrder = 0,
                    semesterTitle = "תשפ\"ז סמסטר א'",
                    courseNumber = "20211031",
                    courseName = "מבני נתונים",
                    groupNumber = "1",
                    examPeriod = "תום לימודים",
                    moed = moed,
                    examDateText = "04.02.2027",
                    examDateEpochDay = date.toEpochDay(),
                    notebookStatus = ExamNotebookStatus.UPCOMING,
                    notebookStatusText = "",
                    scanInputName = null,
                    scanInputValue = null,
                    examGradeText = null,
                    examGradeValue = null,
                    finalGradeText = null,
                    finalGradeValue = null,
                    gradeStatus = ExamGradeStatus.PENDING,
                    gradeStatusText = "",
                    publishedAtText = "",
                    publishedAtEpochMs = 0L,
                    localPdfPath = null,
                    rowOrder = 0,
                    lastSyncedAt = 1L,
                ),
                scheduleDetails = null,
                matchedCourse = null,
                moedKind = moedKind,
                moedDisplay = "מועד $moed",
                examDate = date,
                sortTimeEpochMs = DeadlineCalendarRules.examSortEpochMs(date, startTime),
                timeDisplay = startTime,
                locationDisplay = null,
                isLocationUnassigned = false,
                campusDisplay = null,
                countdownText = "In 2d",
                gapLabel = null,
                gradeDisplay = null,
                gradeValue = null,
                isPast = isPast,
                isScheduleOnly = false,
                courseAccentColorHex = accentHex,
                courseIdForAccent = 1L,
            ),
        )
    }

    @Test
    fun classifyExamMoedKindDistinguishesPrimarySecondaryAndMidterms() {
        assertEquals(CalendarExamMoedKind.MOED_A, DeadlineCalendarRules.classifyExamMoedKind("א'"))
        assertEquals(CalendarExamMoedKind.MOED_A, DeadlineCalendarRules.classifyExamMoedKind("מועד א'"))
        assertEquals(CalendarExamMoedKind.MOED_B_OR_SPECIAL, DeadlineCalendarRules.classifyExamMoedKind("ב'"))
        assertEquals(CalendarExamMoedKind.MOED_B_OR_SPECIAL, DeadlineCalendarRules.classifyExamMoedKind("מיוחד"))
        assertEquals(CalendarExamMoedKind.MIDTERM, DeadlineCalendarRules.classifyExamMoedKind("בוחן 1"))
    }

    @Test
    fun buildMonthGridCreatesSunToSatRowsWithSolidAndDashedExamMarkers() {
        val feb2027 = YearMonth.of(2027, 2)
        val today = LocalDate.of(2027, 2, 2)
        val examA = examItem("ex_a", LocalDate.of(2027, 2, 4), moed = "א'")
        val examB = examItem("ex_b", LocalDate.of(2027, 2, 22), moed = "ב'")
        val taskOnFeb4 = assignItem(7L, dueDateMs = israelMs(2027, 2, 4, 23, 55))

        val grid = DeadlineCalendarRules.buildMonthGrid(
            yearMonth = feb2027,
            today = today,
            selectedDate = LocalDate.of(2027, 2, 4),
            openItems = listOf(examA, examB, taskOnFeb4),
            completedItems = emptyList(),
            urgentKeys = emptySet(),
        )

        // Feb 2027 starts on Monday (1 leading Sunday Jan 31) and ends on Sunday Feb 28 (6 trailing days) -> 35 cells
        assertEquals(35, grid.size)
        assertEquals(LocalDate.of(2027, 1, 31), grid.first().date)
        assertFalse(grid.first().isInCurrentMonth)
        assertEquals(LocalDate.of(2027, 3, 6), grid.last().date)
        assertFalse(grid.last().isInCurrentMonth)

        val feb4Cell = grid.first { it.date == LocalDate.of(2027, 2, 4) }
        assertTrue(feb4Cell.isSelected)
        assertEquals(1, feb4Cell.openCount)
        assertEquals(1, feb4Cell.examMarkers.size)
        assertFalse(feb4Cell.examMarkers[0].isDashed)

        val feb22Cell = grid.first { it.date == LocalDate.of(2027, 2, 22) }
        assertEquals(1, feb22Cell.examMarkers.size)
        assertTrue(feb22Cell.examMarkers[0].isDashed)
    }

    @Test
    fun computePrimaryExamGapLabelsAndNextExamDateWorkChronologically() {
        val gaps = DeadlineCalendarRules.computePrimaryExamGapLabels(
            listOf(
                "e2" to LocalDate.of(2027, 2, 8),
                "e1" to LocalDate.of(2027, 2, 4),
                "e3" to LocalDate.of(2027, 2, 8),
                "e4" to LocalDate.of(2027, 2, 9),
            ),
        )
        assertEquals("First exam", gaps["e1"])
        assertEquals("+4d gap", gaps["e2"])
        assertEquals("Same day", gaps["e3"])
        assertEquals("+1d gap", gaps["e4"])

        val next = DeadlineCalendarRules.findNextUpcomingExamDate(
            openItems = listOf(
                examItem("past", LocalDate.of(2027, 2, 1)),
                examItem("later", LocalDate.of(2027, 2, 11)),
                examItem("soonest", LocalDate.of(2027, 2, 4)),
            ),
            today = LocalDate.of(2027, 2, 2),
        )
        assertEquals(LocalDate.of(2027, 2, 4), next)
    }

    @Test
    fun resolveSelectionForDayChangeAutoSelectsFirstItemOfNewlySelectedDay() {
        val feb4 = LocalDate.of(2027, 2, 4)
        val feb8 = LocalDate.of(2027, 2, 8)
        val feb10 = LocalDate.of(2027, 2, 10)
        val examOnFeb4 = examItem("ex_4", feb4, startTime = "09:00")
        val assignOnFeb4 = assignItem(10L, dueDateMs = israelMs(2027, 2, 4, 23, 55))
        val doneOnFeb8 = assignItem(11L, dueDateMs = israelMs(2027, 2, 8, 18, 0), state = AssignmentDisplayState.SUBMITTED)

        val feb4Agenda = DeadlineCalendarRules.groupAgenda(
            overdue = emptyList(),
            dueSoon = listOf(assignOnFeb4),
            upcoming = listOf(examOnFeb4),
            completed = listOf(doneOnFeb8),
            today = LocalDate.of(2027, 2, 2),
            selectedDate = feb4,
        )
        // Switching to Feb 4 auto-selects the morning exam first (before 23:55 assignment)
        assertEquals(
            "exam_ex_4",
            DeadlineCalendarRules.resolveSelectionForDayChange(
                previousSelectedDate = null,
                selectedDate = feb4,
                agenda = feb4Agenda,
                currentSelectedKey = "assign_999",
                visibleKeys = setOf("exam_ex_4", "assign_10"),
            ),
        )
        // Staying on Feb 4 keeps manual user selection of the second item
        assertEquals(
            "assign_10",
            DeadlineCalendarRules.resolveSelectionForDayChange(
                previousSelectedDate = feb4,
                selectedDate = feb4,
                agenda = feb4Agenda,
                currentSelectedKey = "assign_10",
                visibleKeys = setOf("exam_ex_4", "assign_10"),
            ),
        )

        // Switching to Feb 8 (only completed item) selects that completed item
        val feb8Agenda = DeadlineCalendarRules.groupAgenda(
            overdue = emptyList(),
            dueSoon = emptyList(),
            upcoming = emptyList(),
            completed = listOf(doneOnFeb8),
            today = LocalDate.of(2027, 2, 2),
            selectedDate = feb8,
        )
        assertEquals(
            "assign_11",
            DeadlineCalendarRules.resolveSelectionForDayChange(
                previousSelectedDate = feb4,
                selectedDate = feb8,
                agenda = feb8Agenda,
                currentSelectedKey = "assign_10",
                visibleKeys = setOf("assign_11"),
            ),
        )

        // Switching to empty Feb 10 clears detail selection
        val emptyAgenda = DeadlineCalendarRules.groupAgenda(
            overdue = emptyList(),
            dueSoon = emptyList(),
            upcoming = emptyList(),
            completed = emptyList(),
            today = LocalDate.of(2027, 2, 2),
            selectedDate = feb10,
        )
        assertNull(
            DeadlineCalendarRules.resolveSelectionForDayChange(
                previousSelectedDate = feb8,
                selectedDate = feb10,
                agenda = emptyAgenda,
                currentSelectedKey = "assign_11",
                visibleKeys = emptySet(),
            ),
        )
    }
}
