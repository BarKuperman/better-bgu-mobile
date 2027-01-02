package com.betterbgu.app.feature.overview

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.calendar.IcsCalendarBuilder
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.ExamRecordEntity
import com.betterbgu.app.core.database.MobittiExamEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorKind
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.AppErrorTone
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.ExamMoedOption
import com.betterbgu.app.core.exams.ExamScheduleDetails
import com.betterbgu.app.core.exams.ExamSyncCoordinator
import com.betterbgu.app.core.exams.GezerExamRules
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.exams.MobittiExamMatchRules
import com.betterbgu.app.core.mobitti.MobittiRepository
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.QuizDisplayState
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.feature.assignments.AssignmentRowUi
import com.betterbgu.app.feature.quizzes.QuizRowUi
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class DeadlineTypeFilter(val label: String) {
    ALL("All"),
    EXAMS("Exams"),
    ASSIGNMENTS("Tasks"),
    QUIZZES("Quizzes"),
}

data class CalendarExamRowUi(
    val exam: ExamRecordEntity,
    val scheduleDetails: ExamScheduleDetails?,
    val matchedCourse: CourseEntity?,
    val moedKind: CalendarExamMoedKind,
    val moedDisplay: String,
    val examDate: LocalDate,
    val sortTimeEpochMs: Long,
    val timeDisplay: String?,
    val locationDisplay: String?,
    val isLocationUnassigned: Boolean,
    val campusDisplay: String?,
    val countdownText: String,
    val gapLabel: String?,
    val gradeDisplay: String?,
    val gradeValue: Double?,
    val isPast: Boolean,
    val isScheduleOnly: Boolean,
    val courseAccentColorHex: String?,
    val courseIdForAccent: Long?,
)

sealed interface DeadlineItemUi {
    val stableKey: String
    val effectiveDueMs: Long

    data class AssignmentItem(val row: AssignmentRowUi) : DeadlineItemUi {
        override val stableKey: String get() = "assign_${row.entity.assignId}"
        override val effectiveDueMs: Long get() = row.entity.effectiveDueDateMs
    }

    data class QuizItem(val row: QuizRowUi) : DeadlineItemUi {
        override val stableKey: String get() = "quiz_${row.entity.quizId}"
        override val effectiveDueMs: Long get() = row.entity.timeCloseMs
    }

    data class ExamItem(val row: CalendarExamRowUi) : DeadlineItemUi {
        override val stableKey: String get() = "exam_${row.exam.id}"
        override val effectiveDueMs: Long get() = row.sortTimeEpochMs
    }
}

data class AcademicOverviewUiState(
    val isInitialLoading: Boolean = true,
    val overdue: List<DeadlineItemUi> = emptyList(),
    val dueSoon: List<DeadlineItemUi> = emptyList(),
    val upcoming: List<DeadlineItemUi> = emptyList(),
    val completed: List<DeadlineItemUi> = emptyList(),
    val agenda: DeadlineAgendaSections = DeadlineAgendaSections(),
    val examsByKey: Map<String, CalendarExamRowUi> = emptyMap(),
    val today: LocalDate = DeadlineCalendarRules.todayFor(System.currentTimeMillis()),
    val selectedDate: LocalDate? = null,
    val calendarViewMode: CalendarViewMode = CalendarViewMode.MONTH,
    val viewedMonth: YearMonth = YearMonth.from(DeadlineCalendarRules.todayFor(System.currentTimeMillis())),
    val monthOffset: Int = 0,
    val weekOffset: Int = 0,
    val calendarHeaderLabel: String = "",
    val weekHeaderLabel: String = "",
    val calendarDays: List<CalendarDayCell> = emptyList(),
    val weekDays: List<CalendarDayCell> = emptyList(),
    val calendarOpenItems: List<DeadlineItemUi> = emptyList(),
    val calendarCompletedItems: List<DeadlineItemUi> = emptyList(),
    val calendarUrgentKeys: Set<String> = emptySet(),
    val nextUpcomingExamDate: LocalDate? = null,
    val hasUpcomingExamInViewedPeriod: Boolean = false,
    val typeFilter: DeadlineTypeFilter = DeadlineTypeFilter.ALL,
    val showMoedB: Boolean = true,
    val hasMoedBExams: Boolean = false,
    val upcomingExamsCount: Int = 0,
    val openAssignmentsCount: Int = 0,
    val openQuizzesCount: Int = 0,
    val exportableDeadlinesCount: Int = 0,
    val exportableExamMoedOptions: List<ExamMoedOption> = emptyList(),
    val exportableUpcomingExams: List<Pair<ExamRecordEntity, ExamScheduleDetails?>> = emptyList(),
    val showCompleted: Boolean = false,
    val onlyActiveCourses: Boolean = false,
    val deadlinesLastSyncedMs: Long = 0L,
    val examsLastSyncedMs: Long = 0L,
    val isRefreshingDeadlines: Boolean = false,
    val error: AppError? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
) {
    val totalDeadlinesCount: Int get() = overdue.size + dueSoon.size + upcoming.size + completed.size
    val lastUpdatedMs: Long get() = maxOf(deadlinesLastSyncedMs, examsLastSyncedMs)
    val isShiftedFromCurrent: Boolean
        get() = when (calendarViewMode) {
            CalendarViewMode.MONTH -> monthOffset != 0
            CalendarViewMode.WEEK -> weekOffset != 0
        }
    val hasExportableItems: Boolean
        get() = exportableDeadlinesCount > 0 || exportableUpcomingExams.isNotEmpty()
}

private data class CalendarSourcesSnapshot(
    val assignments: List<AssignmentEntity>,
    val quizzes: List<QuizEntity>,
    val courses: List<CourseEntity>,
    val gezerExams: List<ExamRecordEntity>,
    val mobittiExams: List<MobittiExamEntity>,
)

/**
 * ViewModel for the unified Calendar tab (Exams + Moodle Assignments + Quizzes).
 */
class AcademicOverviewViewModel(
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
    private val gezerRepository: GezerRepository,
    private val mobittiRepository: MobittiRepository,
    private val examSyncCoordinator: ExamSyncCoordinator,
) : ViewModel() {

    private data class MutableUi(
        val typeFilter: DeadlineTypeFilter = DeadlineTypeFilter.ALL,
        val calendarViewMode: CalendarViewMode = CalendarViewMode.MONTH,
        val showMoedB: Boolean = true,
        val showCompleted: Boolean = false,
        val onlyActiveCourses: Boolean = false,
        val selectedDate: LocalDate? = null,
        val monthOffset: Int = 0,
        val weekOffset: Int = 0,
        val isRefreshingDeadlines: Boolean = false,
        val error: AppError? = null,
        val snackbarEvent: AppSnackbarEvent? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())
    private val _clockMs = MutableStateFlow(System.currentTimeMillis())
    private var hasAutoSyncedExamsOnEnter = false

    private val sourcesFlow = combine(
        repository.observeAllAssignments(),
        repository.observeAllQuizzes(),
        repository.observeCourses(CourseClassification.ALL),
        gezerRepository.observeExams(),
        mobittiRepository.observeExams(),
    ) { assignments, quizzes, courses, gezerExams, mobittiExams ->
        CalendarSourcesSnapshot(
            assignments = assignments,
            quizzes = quizzes,
            courses = courses,
            gezerExams = gezerExams,
            mobittiExams = mobittiExams,
        )
    }

    val uiState: StateFlow<AcademicOverviewUiState> = combine(
        sourcesFlow,
        _ui,
        _clockMs,
        examSyncCoordinator.lastSessionSyncedAtMs,
    ) { sources, ui, now, coordinatorExamSyncMs ->
        val assignments = sources.assignments
        val quizzes = sources.quizzes
        val courses = sources.courses
        val gezerExams = sources.gezerExams
        val mobittiExams = sources.mobittiExams

        val today = DeadlineCalendarRules.todayFor(now)
        val todayEpochDay = today.toEpochDay()
        val coursesById = courses.associateBy { it.id }
        val activeCourseIds = courses
            .filter { it.isInProgress || it.isFavourite }
            .map { it.id }
            .toSet()

        // Course matcher cache for exams
        val matchedCourseCache = HashMap<String, CourseEntity?>()
        fun resolveExamCourse(courseNumber: String, courseName: String): CourseEntity? {
            val cacheKey = "$courseNumber|$courseName"
            return matchedCourseCache.getOrPut(cacheKey) {
                GezerExamRules.matchMoodleCourse(
                    courseNumber = courseNumber,
                    courseName = courseName,
                    moodleCourses = courses,
                )
            }
        }

        // 1. Build all unmuted assignments (respecting Active courses toggle)
        val allActiveAssignments = assignments
            .filterNot { it.isMuted }
            .let { list ->
                if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
                    list.filter { it.courseId in activeCourseIds }
                } else {
                    list
                }
            }

        val allActiveQuizzes = quizzes
            .filterNot { it.isMuted }
            .let { list ->
                if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
                    list.filter { it.courseId in activeCourseIds }
                } else {
                    list
                }
            }

        // 2. Build merged upcoming exams + past dated exams
        val gezerUpcomingRaw = GezerExamRules.selectUpcomingScheduled(
            exams = gezerExams,
            todayEpochDay = todayEpochDay,
        )
        val mergedUpcomingRaw = MobittiExamMatchRules.mergeUpcomingExams(
            gezerUpcoming = gezerUpcomingRaw,
            mobittiExams = mobittiExams,
            todayEpochDay = todayEpochDay,
        ).filter { item ->
            val matched = resolveExamCourse(item.exam.courseNumber, item.exam.courseName)
            !ui.onlyActiveCourses || activeCourseIds.isEmpty() || matched == null || matched.id in activeCourseIds
        }

        val hasMoedBExams = mergedUpcomingRaw.any {
            DeadlineCalendarRules.classifyExamMoedKind(it.exam.moed) == CalendarExamMoedKind.MOED_B_OR_SPECIAL
        }

        val visibleUpcomingRaw = if (ui.showMoedB) {
            mergedUpcomingRaw
        } else {
            mergedUpcomingRaw.filter {
                DeadlineCalendarRules.classifyExamMoedKind(it.exam.moed) != CalendarExamMoedKind.MOED_B_OR_SPECIAL
            }
        }

        val primaryGapLabels = DeadlineCalendarRules.computePrimaryExamGapLabels(
            visibleUpcomingRaw
                .filter {
                    DeadlineCalendarRules.classifyExamMoedKind(it.exam.moed) != CalendarExamMoedKind.MOED_B_OR_SPECIAL
                }
                .mapNotNull { item ->
                    val epochDay = item.exam.examDateEpochDay ?: return@mapNotNull null
                    item.exam.id to LocalDate.ofEpochDay(epochDay)
                },
        )

        val upcomingExamItems = visibleUpcomingRaw.mapNotNull { merged ->
            val epochDay = merged.exam.examDateEpochDay ?: return@mapNotNull null
            val examDate = LocalDate.ofEpochDay(epochDay)
            val matched = resolveExamCourse(merged.exam.courseNumber, merged.exam.courseName)
            val moedKind = DeadlineCalendarRules.classifyExamMoedKind(merged.exam.moed)
            val details = merged.scheduleDetails
            val gradeDisplay = merged.exam.finalGradeText?.takeIf { it.isNotBlank() }
                ?: merged.exam.examGradeText?.takeIf { it.isNotBlank() }
            val gradeValue = merged.exam.finalGradeValue ?: merged.exam.examGradeValue
            DeadlineItemUi.ExamItem(
                CalendarExamRowUi(
                    exam = merged.exam,
                    scheduleDetails = details,
                    matchedCourse = matched,
                    moedKind = moedKind,
                    moedDisplay = GezerExamRules.formatMoedDisplay(merged.exam.moed),
                    examDate = examDate,
                    sortTimeEpochMs = DeadlineCalendarRules.examSortEpochMs(examDate, details?.startTime),
                    timeDisplay = MobittiExamMatchRules.formatTimeRange(details),
                    locationDisplay = MobittiExamMatchRules.formatLocationDisplay(details),
                    isLocationUnassigned = details?.isExplicitlyUnassigned == true,
                    campusDisplay = details?.campus?.trim()?.takeIf { it.isNotEmpty() },
                    countdownText = GezerExamRules.formatCountdownLabel(epochDay, todayEpochDay),
                    gapLabel = primaryGapLabels[merged.exam.id],
                    gradeDisplay = gradeDisplay,
                    gradeValue = gradeValue,
                    isPast = false,
                    isScheduleOnly = merged.isMobittiOnly,
                    courseAccentColorHex = matched?.accentColorHex,
                    courseIdForAccent = matched?.id,
                ),
            )
        }

        // Past exams (dated Gezer sittings before today) for calendar markers & tapping past dates
        val pastExamItems = gezerExams
            .asSequence()
            .filter { exam ->
                val day = exam.examDateEpochDay
                day != null && day < todayEpochDay
            }
            .filter { exam ->
                ui.showMoedB || DeadlineCalendarRules.classifyExamMoedKind(exam.moed) != CalendarExamMoedKind.MOED_B_OR_SPECIAL
            }
            .mapNotNull { exam ->
                val epochDay = exam.examDateEpochDay ?: return@mapNotNull null
                val matched = resolveExamCourse(exam.courseNumber, exam.courseName)
                if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty() && matched != null && matched.id !in activeCourseIds) {
                    return@mapNotNull null
                }
                val examDate = LocalDate.ofEpochDay(epochDay)
                val moedKind = DeadlineCalendarRules.classifyExamMoedKind(exam.moed)
                val gradeDisplay = exam.finalGradeText?.takeIf { it.isNotBlank() }
                    ?: exam.examGradeText?.takeIf { it.isNotBlank() }
                val gradeValue = exam.finalGradeValue ?: exam.examGradeValue
                DeadlineItemUi.ExamItem(
                    CalendarExamRowUi(
                        exam = exam,
                        scheduleDetails = null,
                        matchedCourse = matched,
                        moedKind = moedKind,
                        moedDisplay = GezerExamRules.formatMoedDisplay(exam.moed),
                        examDate = examDate,
                        sortTimeEpochMs = DeadlineCalendarRules.examSortEpochMs(examDate, null),
                        timeDisplay = null,
                        locationDisplay = null,
                        isLocationUnassigned = false,
                        campusDisplay = null,
                        countdownText = GezerExamRules.formatCountdownLabel(epochDay, todayEpochDay),
                        gapLabel = null,
                        gradeDisplay = gradeDisplay,
                        gradeValue = gradeValue,
                        isPast = true,
                        isScheduleOnly = false,
                        courseAccentColorHex = matched?.accentColorHex,
                        courseIdForAccent = matched?.id,
                    ),
                )
            }
            .toList()

        // 3. Classify all assignments & quizzes once for counts and filtered lists
        var openAssignmentsCount = 0
        var openQuizzesCount = 0
        val assignmentOverdue = mutableListOf<DeadlineItemUi.AssignmentItem>()
        val assignmentDueSoon = mutableListOf<DeadlineItemUi.AssignmentItem>()
        val assignmentUpcoming = mutableListOf<DeadlineItemUi.AssignmentItem>()
        val assignmentCompleted = mutableListOf<DeadlineItemUi.AssignmentItem>()

        for (entity in allActiveAssignments) {
            val state = MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = entity.submissionStatus,
                isGraded = entity.isGraded,
                gradeForDisplay = entity.gradeForDisplay,
                dueDateMs = entity.dueDateMs,
                extensionDueDateMs = entity.extensionDueDateMs,
                nowMs = now,
            )
            val course = coursesById[entity.courseId]
            val resolvedEntity = if (entity.courseName.isBlank()) {
                val courseName = course?.fullname.orEmpty()
                if (courseName.isNotBlank()) entity.copy(courseName = courseName) else entity
            } else {
                entity
            }
            val item = DeadlineItemUi.AssignmentItem(
                AssignmentRowUi(
                    entity = resolvedEntity,
                    state = state,
                    dueText = MoodleAssignmentsGradesParsers.formatDueDate(resolvedEntity.effectiveDueDateMs),
                    countdownText = MoodleAssignmentsGradesParsers.formatDueCountdown(
                        dueDateMs = resolvedEntity.dueDateMs,
                        extensionDueDateMs = resolvedEntity.extensionDueDateMs,
                        nowMs = now,
                    ),
                    extensionText = if (resolvedEntity.extensionDueDateMs > 0L) {
                        "Extended: ${MoodleAssignmentsGradesParsers.formatDueDate(resolvedEntity.extensionDueDateMs)}"
                    } else {
                        null
                    },
                    hasIntroAttachments = !resolvedEntity.introAttachmentsJson.isNullOrBlank() &&
                        resolvedEntity.introAttachmentsJson != "[]",
                    courseAccentColorHex = course?.accentColorHex,
                ),
            )
            when (state) {
                AssignmentDisplayState.OVERDUE -> {
                    openAssignmentsCount++
                    assignmentOverdue += item
                }
                AssignmentDisplayState.DUE_SOON -> {
                    openAssignmentsCount++
                    assignmentDueSoon += item
                }
                AssignmentDisplayState.UPCOMING,
                AssignmentDisplayState.DRAFT,
                AssignmentDisplayState.NO_DUE_DATE,
                -> {
                    openAssignmentsCount++
                    assignmentUpcoming += item
                }
                AssignmentDisplayState.SUBMITTED,
                AssignmentDisplayState.GRADED,
                -> assignmentCompleted += item
            }
        }

        val quizOverdue = mutableListOf<DeadlineItemUi.QuizItem>()
        val quizDueSoon = mutableListOf<DeadlineItemUi.QuizItem>()
        val quizUpcoming = mutableListOf<DeadlineItemUi.QuizItem>()
        val quizCompleted = mutableListOf<DeadlineItemUi.QuizItem>()

        for (entity in allActiveQuizzes) {
            val state = MoodleQuizParsers.classifyQuizState(
                hasInProgressAttempt = entity.hasInProgressAttempt,
                attemptCount = entity.attemptCount,
                maxAttempts = entity.maxAttempts,
                latestAttemptState = entity.latestAttemptState,
                bestGradeRaw = entity.bestGradeRaw,
                bestGradeFormatted = entity.bestGradeFormatted,
                timeOpenMs = entity.timeOpenMs,
                timeCloseMs = entity.timeCloseMs,
                nowMs = now,
            )
            if (entity.timeCloseMs <= 0L && state != QuizDisplayState.IN_PROGRESS &&
                state != QuizDisplayState.COMPLETED && state != QuizDisplayState.GRADED
            ) {
                continue
            }
            val course = coursesById[entity.courseId]
            val resolvedEntity = if (entity.courseName.isBlank()) {
                val courseName = course?.fullname.orEmpty()
                if (courseName.isNotBlank()) entity.copy(courseName = courseName) else entity
            } else {
                entity
            }
            val item = DeadlineItemUi.QuizItem(
                QuizRowUi(
                    entity = resolvedEntity,
                    state = state,
                    closeText = MoodleAssignmentsGradesParsers.formatDueDate(resolvedEntity.timeCloseMs),
                    countdownText = MoodleQuizParsers.formatCloseCountdown(resolvedEntity.timeCloseMs, now),
                    timeLimitText = MoodleQuizParsers.formatTimeLimit(resolvedEntity.timeLimitSec),
                    attemptsText = MoodleQuizParsers.formatAttemptsSummary(resolvedEntity.attemptCount, resolvedEntity.maxAttempts),
                    courseAccentColorHex = course?.accentColorHex,
                ),
            )
            when (state) {
                QuizDisplayState.CLOSED -> {
                    openQuizzesCount++
                    quizOverdue += item
                }
                QuizDisplayState.IN_PROGRESS,
                QuizDisplayState.DUE_SOON,
                -> {
                    openQuizzesCount++
                    quizDueSoon += item
                }
                QuizDisplayState.UPCOMING,
                QuizDisplayState.OPEN,
                QuizDisplayState.NOT_YET_OPEN,
                -> {
                    openQuizzesCount++
                    quizUpcoming += item
                }
                QuizDisplayState.COMPLETED,
                QuizDisplayState.GRADED,
                -> quizCompleted += item
            }
        }

        val includeExams = ui.typeFilter == DeadlineTypeFilter.ALL || ui.typeFilter == DeadlineTypeFilter.EXAMS
        val includeAssignments = ui.typeFilter == DeadlineTypeFilter.ALL || ui.typeFilter == DeadlineTypeFilter.ASSIGNMENTS
        val includeQuizzes = ui.typeFilter == DeadlineTypeFilter.ALL || ui.typeFilter == DeadlineTypeFilter.QUIZZES

        val overdue = buildList<DeadlineItemUi> {
            if (includeAssignments) addAll(assignmentOverdue)
            if (includeQuizzes) addAll(quizOverdue)
        }
        val dueSoon = buildList<DeadlineItemUi> {
            if (includeAssignments) addAll(assignmentDueSoon)
            if (includeQuizzes) addAll(quizDueSoon)
        }
        val upcoming = buildList<DeadlineItemUi> {
            if (includeExams) addAll(upcomingExamItems)
            if (includeAssignments) addAll(assignmentUpcoming)
            if (includeQuizzes) addAll(quizUpcoming)
        }
        val recentPastCutoff = todayEpochDay - RECENT_PAST_EXAM_DAYS
        val recentPastExams = if (includeExams) {
            pastExamItems.filter { it.row.examDate.toEpochDay() >= recentPastCutoff }
        } else {
            emptyList()
        }
        val allPastExamsForCalendar = if (includeExams) pastExamItems else emptyList()

        val completed = buildList<DeadlineItemUi> {
            if (includeAssignments) addAll(assignmentCompleted)
            if (includeQuizzes) addAll(quizCompleted)
            addAll(recentPastExams)
        }

        val sortedOverdue = overdue.sortedWith(
            compareByDescending<DeadlineItemUi> { it.effectiveDueMs }.thenBy { it.stableKey },
        )
        val sortedDueSoon = dueSoon.sortedWith(
            compareBy<DeadlineItemUi> { if (it.effectiveDueMs > 0L) 0 else 1 }
                .thenBy { it.effectiveDueMs }
                .thenBy { it.stableKey },
        )
        val sortedUpcoming = upcoming.sortedWith(
            compareBy<DeadlineItemUi> { if (it.effectiveDueMs > 0L) 0 else 1 }
                .thenBy { it.effectiveDueMs }
                .thenBy { it.stableKey },
        )
        val sortedCompleted = completed.sortedByDescending { item ->
            when (item) {
                is DeadlineItemUi.AssignmentItem -> maxOf(
                    item.row.entity.effectiveDueDateMs,
                    item.row.entity.submittedAtMs,
                    item.row.entity.gradedAtMs,
                )
                is DeadlineItemUi.QuizItem -> maxOf(
                    item.row.entity.timeCloseMs,
                    item.row.entity.latestFinishedAtMs,
                )
                is DeadlineItemUi.ExamItem -> item.row.sortTimeEpochMs
            }
        }

        val allOpenForCalendar = sortedOverdue + sortedDueSoon + sortedUpcoming
        val allCompletedForCalendar = (sortedCompleted + allPastExamsForCalendar).distinctBy { it.stableKey }
        val urgentKeys = (sortedOverdue + sortedDueSoon)
            .filter(DeadlineUrgencyRules::isUrgentItem)
            .map { it.stableKey }
            .toSet()

        val viewedMonth = YearMonth.from(today).plusMonths(ui.monthOffset.toLong())
        val weekStart = DeadlineCalendarRules.weekStartFor(today).plusWeeks(ui.weekOffset.toLong())
        val weekDays = DeadlineCalendarRules.buildWeekStrip(
            weekStart = weekStart,
            today = today,
            selectedDate = ui.selectedDate,
            openItems = allOpenForCalendar,
            completedItems = allCompletedForCalendar,
            urgentKeys = urgentKeys,
        )
        val monthDays = DeadlineCalendarRules.buildMonthGrid(
            yearMonth = viewedMonth,
            today = today,
            selectedDate = ui.selectedDate,
            openItems = allOpenForCalendar,
            completedItems = allCompletedForCalendar,
            urgentKeys = urgentKeys,
        )
        val calendarDays = when (ui.calendarViewMode) {
            CalendarViewMode.MONTH -> monthDays
            CalendarViewMode.WEEK -> weekDays
        }
        val calendarHeaderLabel = when (ui.calendarViewMode) {
            CalendarViewMode.MONTH -> DeadlineCalendarRules.formatMonthHeader(viewedMonth)
            CalendarViewMode.WEEK -> DeadlineCalendarRules.formatWeekHeader(weekStart)
        }

        val nextExamDate = DeadlineCalendarRules.findNextUpcomingExamDate(
            openItems = upcomingExamItems,
            today = today,
        )
        val hasExamInViewedPeriod = when (ui.calendarViewMode) {
            CalendarViewMode.MONTH -> upcomingExamItems.any {
                YearMonth.from(it.row.examDate) == viewedMonth && !it.row.examDate.isBefore(today)
            }
            CalendarViewMode.WEEK -> {
                val weekEnd = weekStart.plusDays(6)
                upcomingExamItems.any {
                    !it.row.examDate.isBefore(weekStart) && !it.row.examDate.isAfter(weekEnd) && !it.row.examDate.isBefore(today)
                }
            }
        }

        val agenda = DeadlineCalendarRules.groupAgenda(
            overdue = sortedOverdue,
            dueSoon = sortedDueSoon,
            upcoming = sortedUpcoming,
            completed = sortedCompleted,
            today = today,
            selectedDate = ui.selectedDate,
            extraDayItems = allPastExamsForCalendar,
        )

        val examsByKey = buildMap<String, CalendarExamRowUi> {
            upcomingExamItems.forEach { put(it.stableKey, it.row) }
            pastExamItems.forEach { put(it.stableKey, it.row) }
        }

        // Export metadata (always computed over all upcoming items independent of day/type filter)
        val exportableAssignCount = IcsCalendarBuilder.selectExportableUpcoming(
            assignments = allActiveAssignments,
            nowMs = now,
        ).size
        val exportableQuizCount = IcsCalendarBuilder.selectExportableUpcomingQuizzes(
            quizzes = allActiveQuizzes,
            nowMs = now,
        ).size
        val exportableUpcomingExams = mergedUpcomingRaw.map { it.exam to it.scheduleDetails }
        val exportableExamMoedOptions = GezerExamRules.extractMoedOptions(mergedUpcomingRaw.map { it.exam })

        val deadlinesLastSynced = maxOf(
            assignments.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            quizzes.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )
        val examsLastSynced = maxOf(
            gezerExams.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            mobittiExams.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            coordinatorExamSyncMs,
        )

        AcademicOverviewUiState(
            isInitialLoading = false,
            overdue = sortedOverdue,
            dueSoon = sortedDueSoon,
            upcoming = sortedUpcoming,
            completed = sortedCompleted,
            agenda = agenda,
            examsByKey = examsByKey,
            today = today,
            selectedDate = ui.selectedDate,
            calendarViewMode = ui.calendarViewMode,
            viewedMonth = viewedMonth,
            monthOffset = ui.monthOffset,
            weekOffset = ui.weekOffset,
            calendarHeaderLabel = calendarHeaderLabel,
            weekHeaderLabel = DeadlineCalendarRules.formatWeekHeader(weekStart),
            calendarDays = calendarDays,
            weekDays = weekDays,
            calendarOpenItems = allOpenForCalendar,
            calendarCompletedItems = allCompletedForCalendar,
            calendarUrgentKeys = urgentKeys,
            nextUpcomingExamDate = nextExamDate,
            hasUpcomingExamInViewedPeriod = hasExamInViewedPeriod,
            typeFilter = ui.typeFilter,
            showMoedB = ui.showMoedB,
            hasMoedBExams = hasMoedBExams,
            upcomingExamsCount = upcomingExamItems.size,
            openAssignmentsCount = openAssignmentsCount,
            openQuizzesCount = openQuizzesCount,
            exportableDeadlinesCount = exportableAssignCount + exportableQuizCount,
            exportableExamMoedOptions = exportableExamMoedOptions,
            exportableUpcomingExams = exportableUpcomingExams,
            showCompleted = ui.showCompleted,
            onlyActiveCourses = ui.onlyActiveCourses,
            deadlinesLastSyncedMs = deadlinesLastSynced,
            examsLastSyncedMs = examsLastSynced,
            isRefreshingDeadlines = ui.isRefreshingDeadlines,
            error = ui.error,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AcademicOverviewUiState(),
    )

    fun onScreenVisible() {
        refreshClock()
        if (hasAutoSyncedExamsOnEnter) return
        val state = uiState.value
        if (state.isInitialLoading) return
        hasAutoSyncedExamsOnEnter = true
        viewModelScope.launch {
            examSyncCoordinator.syncIfStale(
                lastKnownExamSyncMs = state.examsLastSyncedMs,
                lastKnownBgu4uSyncMs = Long.MAX_VALUE,
            )
        }
    }

    fun refreshClock(nowMs: Long = System.currentTimeMillis()) {
        _clockMs.value = nowMs
    }

    fun selectDate(date: LocalDate) {
        val today = DeadlineCalendarRules.todayFor(_clockMs.value)
        _ui.update { current ->
            val next = if (current.selectedDate == date) null else date
            if (next != null) {
                val monthDiff = ChronoUnit.MONTHS.between(
                    YearMonth.from(today),
                    YearMonth.from(next),
                ).toInt().coerceIn(-36, 36)
                val weekDiff = ChronoUnit.WEEKS.between(
                    DeadlineCalendarRules.weekStartFor(today),
                    DeadlineCalendarRules.weekStartFor(next),
                ).toInt().coerceIn(-104, 104)
                current.copy(
                    selectedDate = next,
                    monthOffset = monthDiff,
                    weekOffset = weekDiff,
                )
            } else {
                current.copy(selectedDate = null)
            }
        }
    }

    fun clearSelectedDate() {
        _ui.update { it.copy(selectedDate = null) }
    }

    fun toggleCalendarViewMode() {
        val today = DeadlineCalendarRules.todayFor(_clockMs.value)
        _ui.update { current ->
            when (current.calendarViewMode) {
                CalendarViewMode.MONTH -> {
                    val anchor = current.selectedDate
                        ?: if (current.monthOffset == 0) {
                            today
                        } else {
                            YearMonth.from(today).plusMonths(current.monthOffset.toLong()).atDay(1)
                        }
                    val targetWeekOffset = ChronoUnit.WEEKS.between(
                        DeadlineCalendarRules.weekStartFor(today),
                        DeadlineCalendarRules.weekStartFor(anchor),
                    ).toInt().coerceIn(-104, 104)
                    current.copy(
                        calendarViewMode = CalendarViewMode.WEEK,
                        weekOffset = targetWeekOffset,
                    )
                }
                CalendarViewMode.WEEK -> {
                    val anchor = current.selectedDate
                        ?: DeadlineCalendarRules.weekStartFor(today).plusWeeks(current.weekOffset.toLong())
                    val targetMonthOffset = ChronoUnit.MONTHS.between(
                        YearMonth.from(today),
                        YearMonth.from(anchor),
                    ).toInt().coerceIn(-36, 36)
                    current.copy(
                        calendarViewMode = CalendarViewMode.MONTH,
                        monthOffset = targetMonthOffset,
                    )
                }
            }
        }
    }

    fun shiftPeriod(delta: Int) {
        _ui.update { current ->
            when (current.calendarViewMode) {
                CalendarViewMode.MONTH ->
                    current.copy(monthOffset = (current.monthOffset + delta).coerceIn(-MAX_MONTH_OFFSET, MAX_MONTH_OFFSET))
                CalendarViewMode.WEEK ->
                    current.copy(weekOffset = (current.weekOffset + delta).coerceIn(-MAX_WEEK_OFFSET, MAX_WEEK_OFFSET))
            }
        }
    }

    fun setMonthOffset(offset: Int) {
        val clamped = offset.coerceIn(-MAX_MONTH_OFFSET, MAX_MONTH_OFFSET)
        _ui.update { current ->
            if (current.monthOffset == clamped) current else current.copy(monthOffset = clamped)
        }
    }

    fun setWeekOffset(offset: Int) {
        val clamped = offset.coerceIn(-MAX_WEEK_OFFSET, MAX_WEEK_OFFSET)
        _ui.update { current ->
            if (current.weekOffset == clamped) current else current.copy(weekOffset = clamped)
        }
    }

    fun shiftWeek(deltaWeeks: Int) {
        _ui.update { it.copy(weekOffset = (it.weekOffset + deltaWeeks).coerceIn(-MAX_WEEK_OFFSET, MAX_WEEK_OFFSET)) }
    }

    fun jumpToCurrentPeriod() {
        _ui.update {
            it.copy(
                monthOffset = 0,
                weekOffset = 0,
                selectedDate = null,
            )
        }
    }

    fun jumpToNextExam() {
        val nextDate = uiState.value.nextUpcomingExamDate ?: return
        val today = DeadlineCalendarRules.todayFor(_clockMs.value)
        val monthDiff = ChronoUnit.MONTHS.between(
            YearMonth.from(today),
            YearMonth.from(nextDate),
        ).toInt().coerceIn(-36, 36)
        val weekDiff = ChronoUnit.WEEKS.between(
            DeadlineCalendarRules.weekStartFor(today),
            DeadlineCalendarRules.weekStartFor(nextDate),
        ).toInt().coerceIn(-104, 104)
        _ui.update {
            it.copy(
                monthOffset = monthDiff,
                weekOffset = weekDiff,
                selectedDate = nextDate,
                typeFilter = if (it.typeFilter == DeadlineTypeFilter.ASSIGNMENTS || it.typeFilter == DeadlineTypeFilter.QUIZZES) {
                    DeadlineTypeFilter.ALL
                } else {
                    it.typeFilter
                },
            )
        }
    }

    fun setTypeFilter(filter: DeadlineTypeFilter) {
        _ui.update { it.copy(typeFilter = filter) }
    }

    fun toggleShowMoedB() {
        _ui.update { it.copy(showMoedB = !it.showMoedB) }
    }

    fun toggleShowCompleted() {
        _ui.update { it.copy(showCompleted = !it.showCompleted) }
    }

    fun toggleOnlyActiveCourses() {
        _ui.update { it.copy(onlyActiveCourses = !it.onlyActiveCourses) }
    }

    fun muteAssignment(entity: AssignmentEntity) {
        viewModelScope.launch {
            repository.setAssignmentMuted(entity.assignId, true)
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        message = "Muted \"${entity.name}\"",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                repository.setAssignmentMuted(entity.assignId, false)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun muteQuiz(entity: QuizEntity) {
        viewModelScope.launch {
            repository.setQuizMuted(entity.quizId, true)
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        message = "Muted \"${entity.name}\"",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                repository.setQuizMuted(entity.quizId, false)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun refreshDeadlines() {
        if (_ui.value.isRefreshingDeadlines) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshingDeadlines = true, error = null) }
            var allCourses = repository.observeCourses(CourseClassification.ALL).first()
            if (allCourses.isEmpty()) {
                val courseRefresh = repository.refreshCourses(CourseClassification.IN_PROGRESS)
                if (courseRefresh.isFailure) {
                    // Still attempt exam sync even if Moodle courses failed
                    val examOutcome = examSyncCoordinator.syncNow()
                    _ui.update {
                        it.copy(
                            isRefreshingDeadlines = false,
                            error = AppErrorMapper.from(
                                throwable = courseRefresh.exceptionOrNull(),
                                fallback = if (examOutcome.anyPrimarySucceeded) {
                                    "Exams updated, but Moodle courses could not be loaded."
                                } else {
                                    "Could not load your courses to check deadlines."
                                },
                                hasCachedData = uiState.value.totalDeadlinesCount > 0,
                            ),
                        )
                    }
                    return@launch
                }
                allCourses = repository.observeCourses(CourseClassification.ALL).first()
            }
            val activeIds = allCourses
                .filter { it.isInProgress || it.isFavourite }
                .map { it.id }
            val targetIds = if (activeIds.isNotEmpty()) activeIds else allCourses.map { it.id }

            val (assignRes, quizRes, examOutcome) = coroutineScope {
                val a = async {
                    if (targetIds.isNotEmpty()) {
                        repository.refreshAllAssignmentsBatch(courseIds = targetIds, refreshOpenStatuses = true)
                    } else {
                        null
                    }
                }
                val q = async {
                    if (targetIds.isNotEmpty()) {
                        repository.refreshAllQuizzesBatch(courseIds = targetIds, refreshOpenStatuses = true)
                    } else {
                        null
                    }
                }
                val e = async { examSyncCoordinator.syncNow() }
                Triple(a.await(), q.await(), e.await())
            }

            if (targetIds.isEmpty()) {
                _ui.update {
                    it.copy(
                        isRefreshingDeadlines = false,
                        error = if (examOutcome.anyPrimarySucceeded) {
                            null
                        } else {
                            AppError(
                                kind = AppErrorKind.UNKNOWN,
                                message = "No courses found to check for deadlines.",
                                tone = AppErrorTone.WARNING,
                            )
                        },
                        snackbarEvent = if (examOutcome.anyPrimarySucceeded) {
                            AppSnackbarEvent("Calendar synced")
                        } else {
                            null
                        },
                    )
                }
                return@launch
            }

            if (assignRes != null && quizRes != null && assignRes.isFailure && quizRes.isFailure) {
                val err = assignRes.exceptionOrNull() ?: quizRes.exceptionOrNull()
                _ui.update {
                    it.copy(
                        isRefreshingDeadlines = false,
                        error = AppErrorMapper.from(
                            throwable = err,
                            fallback = "Could not refresh deadlines.",
                            hasCachedData = uiState.value.totalDeadlinesCount > 0,
                        ),
                    )
                }
                return@launch
            }

            if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                reminderScheduler.triggerLocalCheckNow()
            }

            val assignments = assignRes?.getOrNull()
            val quizzes = quizRes?.getOrNull()
            if (assignments == null || quizzes == null || assignments.skippedCourses > 0 || quizzes.skippedCourses > 0) {
                _ui.update {
                    it.copy(
                        isRefreshingDeadlines = false,
                        error = AppError(
                            kind = AppErrorKind.INCOMPLETE_DATA,
                            message = "Some deadlines could not be refreshed. Cached items were kept.",
                            tone = AppErrorTone.WARNING,
                        ),
                    )
                }
                return@launch
            }

            val summaryMsg = if (examOutcome.anyPrimarySucceeded) {
                "Synced ${assignments.itemCount} task(s), ${quizzes.itemCount} quiz(zes) & exams"
            } else {
                "Synced ${assignments.itemCount} task(s) & ${quizzes.itemCount} quiz(zes)"
            }
            _ui.update {
                it.copy(
                    isRefreshingDeadlines = false,
                    snackbarEvent = AppSnackbarEvent(summaryMsg),
                )
            }
        }
    }

    fun exportToCalendar(
        activityContext: Context,
        includeDeadlines: Boolean,
        selectedExamMoeds: Set<String>,
    ) {
        viewModelScope.launch {
            val state = uiState.value
            val assignments = if (includeDeadlines) {
                repository.observeAllAssignments().first().filterNot { it.isMuted }
            } else {
                emptyList()
            }
            val quizzes = if (includeDeadlines) {
                repository.observeAllQuizzes().first().filterNot { it.isMuted }
            } else {
                emptyList()
            }
            val selectedExams = if (selectedExamMoeds.isEmpty()) {
                emptyList()
            } else {
                val normalized = selectedExamMoeds.map { GezerExamRules.normalizeMoedLabel(it) }.toSet()
                state.exportableUpcomingExams.filter { (exam, _) ->
                    GezerExamRules.normalizeMoedLabel(exam.moed) in normalized
                }
            }
            val reminderHours = settingsRepository.currentSettings().assignmentReminderHoursBefore
            CalendarExportHelper.exportAndShareCombinedIcs(
                activityContext = activityContext,
                assignments = assignments,
                quizzes = quizzes,
                exams = selectedExams,
                reminderHoursBefore = reminderHours,
            ).fold(
                onSuccess = { count ->
                    _ui.update {
                        it.copy(
                            snackbarEvent = AppSnackbarEvent(
                                if (count == 0) {
                                    "No upcoming events selected to export"
                                } else {
                                    "Exported $count upcoming event(s)"
                                },
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _ui.update {
                        it.copy(
                            snackbarEvent = AppSnackbarEvent(
                                AppErrorMapper.message(
                                    throwable = err,
                                    fallback = "Could not export events to calendar.",
                                    source = ErrorSource.CALENDAR,
                                ),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun addSingleExamToCalendar(
        activityContext: Context,
        examRow: CalendarExamRowUi,
    ) {
        CalendarExportHelper.openInsertExamEventIntent(
            activityContext = activityContext,
            exam = examRow.exam,
            scheduleDetails = examRow.scheduleDetails,
        ).onFailure { err ->
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        AppErrorMapper.message(
                            throwable = err,
                            fallback = "Could not open calendar app.",
                            source = ErrorSource.CALENDAR,
                        ),
                    ),
                )
            }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarEvent = null) }
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    class Factory(
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val reminderScheduler: AssignmentReminderScheduler,
        private val gezerRepository: GezerRepository,
        private val mobittiRepository: MobittiRepository,
        private val examSyncCoordinator: ExamSyncCoordinator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AcademicOverviewViewModel(
                repository = repository,
                settingsRepository = settingsRepository,
                reminderScheduler = reminderScheduler,
                gezerRepository = gezerRepository,
                mobittiRepository = mobittiRepository,
                examSyncCoordinator = examSyncCoordinator,
            ) as T
        }
    }

    companion object {
        const val MAX_MONTH_OFFSET = 36
        const val MAX_WEEK_OFFSET = 104
        private const val RECENT_PAST_EXAM_DAYS = 30L
    }
}
