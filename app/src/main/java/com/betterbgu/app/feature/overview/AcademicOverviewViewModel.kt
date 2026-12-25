package com.betterbgu.app.feature.overview

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorKind
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.AppErrorTone
import com.betterbgu.app.core.error.ErrorSource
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

enum class DeadlineTypeFilter(val label: String) {
    ALL("All"),
    ASSIGNMENTS("Assignments"),
    QUIZZES("Quizzes"),
}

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
}

data class AcademicOverviewUiState(
    val isInitialLoading: Boolean = true,
    val overdue: List<DeadlineItemUi> = emptyList(),
    val dueSoon: List<DeadlineItemUi> = emptyList(),
    val upcoming: List<DeadlineItemUi> = emptyList(),
    val completed: List<DeadlineItemUi> = emptyList(),
    val agenda: DeadlineAgendaSections = DeadlineAgendaSections(),
    val today: LocalDate = DeadlineCalendarRules.todayFor(System.currentTimeMillis()),
    val selectedDate: LocalDate? = null,
    val weekOffset: Int = 0,
    val weekHeaderLabel: String = "",
    val weekDays: List<CalendarDayCell> = emptyList(),
    val typeFilter: DeadlineTypeFilter = DeadlineTypeFilter.ALL,
    val showCompleted: Boolean = false,
    val onlyActiveCourses: Boolean = false,
    val deadlinesLastSyncedMs: Long = 0L,
    val isRefreshingDeadlines: Boolean = false,
    val error: AppError? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
) {
    val totalDeadlinesCount: Int get() = overdue.size + dueSoon.size + upcoming.size + completed.size
}

/**
 * ViewModel for the cross-course Deadlines overview screen (Assignments + Quizzes).
 */
class AcademicOverviewViewModel(
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
) : ViewModel() {

    private data class MutableUi(
        val typeFilter: DeadlineTypeFilter = DeadlineTypeFilter.ALL,
        val showCompleted: Boolean = false,
        val onlyActiveCourses: Boolean = false,
        val selectedDate: LocalDate? = null,
        val weekOffset: Int = 0,
        val isRefreshingDeadlines: Boolean = false,
        val error: AppError? = null,
        val snackbarEvent: AppSnackbarEvent? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())
    private val _clockMs = MutableStateFlow(System.currentTimeMillis())

    val uiState: StateFlow<AcademicOverviewUiState> = combine(
        repository.observeAllAssignments(),
        repository.observeAllQuizzes(),
        repository.observeCourses(CourseClassification.ALL),
        _ui,
        _clockMs,
    ) { assignments, quizzes, courses, ui, now ->
        val today = DeadlineCalendarRules.todayFor(now)
        val coursesById = courses.associateBy { it.id }
        val activeCourseIds = courses
            .filter { it.isInProgress || it.isFavourite }
            .map { it.id }
            .toSet()

        val includeAssignments = ui.typeFilter == DeadlineTypeFilter.ALL || ui.typeFilter == DeadlineTypeFilter.ASSIGNMENTS
        val includeQuizzes = ui.typeFilter == DeadlineTypeFilter.ALL || ui.typeFilter == DeadlineTypeFilter.QUIZZES

        val filteredAssignments = if (!includeAssignments) {
            emptyList()
        } else {
            val unmuted = assignments.filterNot { it.isMuted }
            if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
                unmuted.filter { it.courseId in activeCourseIds }
            } else {
                unmuted
            }
        }

        val filteredQuizzes = if (!includeQuizzes) {
            emptyList()
        } else {
            val unmuted = quizzes.filterNot { it.isMuted }
            if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
                unmuted.filter { it.courseId in activeCourseIds }
            } else {
                unmuted
            }
        }

        val overdue = mutableListOf<DeadlineItemUi>()
        val dueSoon = mutableListOf<DeadlineItemUi>()
        val upcoming = mutableListOf<DeadlineItemUi>()
        val completed = mutableListOf<DeadlineItemUi>()

        for (entity in filteredAssignments) {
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
                AssignmentDisplayState.OVERDUE -> overdue += item
                AssignmentDisplayState.DUE_SOON -> dueSoon += item
                AssignmentDisplayState.UPCOMING,
                AssignmentDisplayState.DRAFT,
                AssignmentDisplayState.NO_DUE_DATE,
                -> upcoming += item
                AssignmentDisplayState.SUBMITTED,
                AssignmentDisplayState.GRADED,
                -> completed += item
            }
        }

        for (entity in filteredQuizzes) {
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
            // Skip quizzes without any close date unless currently in progress or completed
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
                QuizDisplayState.CLOSED -> overdue += item
                QuizDisplayState.IN_PROGRESS,
                QuizDisplayState.DUE_SOON,
                -> dueSoon += item
                QuizDisplayState.UPCOMING,
                QuizDisplayState.OPEN,
                QuizDisplayState.NOT_YET_OPEN,
                -> upcoming += item
                QuizDisplayState.COMPLETED,
                QuizDisplayState.GRADED,
                -> completed += item
            }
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
            }
        }

        val weekStart = DeadlineCalendarRules.weekStartFor(today).plusWeeks(ui.weekOffset.toLong())
        val urgentKeys = (sortedOverdue + sortedDueSoon)
            .filter(DeadlineUrgencyRules::isUrgentItem)
            .map { it.stableKey }
            .toSet()
        val weekDays = DeadlineCalendarRules.buildWeekStrip(
            weekStart = weekStart,
            today = today,
            selectedDate = ui.selectedDate,
            openItems = sortedOverdue + sortedDueSoon + sortedUpcoming,
            completedItems = sortedCompleted,
            urgentKeys = urgentKeys,
        )
        val agenda = DeadlineCalendarRules.groupAgenda(
            overdue = sortedOverdue,
            dueSoon = sortedDueSoon,
            upcoming = sortedUpcoming,
            completed = sortedCompleted,
            today = today,
            selectedDate = ui.selectedDate,
        )

        val lastSynced = maxOf(
            assignments.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            quizzes.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )

        AcademicOverviewUiState(
            isInitialLoading = false,
            overdue = sortedOverdue,
            dueSoon = sortedDueSoon,
            upcoming = sortedUpcoming,
            completed = sortedCompleted,
            agenda = agenda,
            today = today,
            selectedDate = ui.selectedDate,
            weekOffset = ui.weekOffset,
            weekHeaderLabel = DeadlineCalendarRules.formatWeekHeader(weekStart),
            weekDays = weekDays,
            typeFilter = ui.typeFilter,
            showCompleted = ui.showCompleted,
            onlyActiveCourses = ui.onlyActiveCourses,
            deadlinesLastSyncedMs = lastSynced,
            isRefreshingDeadlines = ui.isRefreshingDeadlines,
            error = ui.error,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AcademicOverviewUiState(),
    )

    fun refreshClock(nowMs: Long = System.currentTimeMillis()) {
        _clockMs.value = nowMs
    }

    fun selectDate(date: LocalDate) {
        _ui.update { current ->
            val next = if (current.selectedDate == date) null else date
            current.copy(selectedDate = next)
        }
    }

    fun clearSelectedDate() {
        _ui.update { it.copy(selectedDate = null) }
    }

    fun shiftWeek(deltaWeeks: Int) {
        _ui.update { it.copy(weekOffset = (it.weekOffset + deltaWeeks).coerceIn(-52, 52)) }
    }

    fun jumpToCurrentWeek() {
        _ui.update { it.copy(weekOffset = 0) }
    }

    fun setTypeFilter(filter: DeadlineTypeFilter) {
        _ui.update { it.copy(typeFilter = filter) }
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
                    _ui.update {
                        it.copy(
                            isRefreshingDeadlines = false,
                            error = AppErrorMapper.from(
                                throwable = courseRefresh.exceptionOrNull(),
                                fallback = "Could not load your courses to check deadlines.",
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
            if (targetIds.isEmpty()) {
                _ui.update {
                    it.copy(
                        isRefreshingDeadlines = false,
                        error = AppError(
                            kind = AppErrorKind.UNKNOWN,
                            message = "No courses found to check for deadlines.",
                            tone = AppErrorTone.WARNING,
                        ),
                    )
                }
                return@launch
            }
            val (assignRes, quizRes) = coroutineScope {
                val a = async { repository.refreshAllAssignmentsBatch(courseIds = targetIds, refreshOpenStatuses = true) }
                val q = async { repository.refreshAllQuizzesBatch(courseIds = targetIds, refreshOpenStatuses = true) }
                a.await() to q.await()
            }
            if (assignRes.isFailure && quizRes.isFailure) {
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
            val assignments = assignRes.getOrNull()
            val quizzes = quizRes.getOrNull()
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
            _ui.update {
                it.copy(
                    isRefreshingDeadlines = false,
                    snackbarEvent = AppSnackbarEvent(
                        "Synced ${assignments.itemCount} assignment(s) & ${quizzes.itemCount} quiz(zes) across ${targetIds.size} course(s)",
                    ),
                )
            }
        }
    }

    fun exportUpcomingToCalendar(activityContext: Context) {
        val state = uiState.value
        val activeItems = state.dueSoon + state.upcoming
        val assignmentCandidates = activeItems.filterIsInstance<DeadlineItemUi.AssignmentItem>().map { it.row.entity }
        val quizCandidates = activeItems.filterIsInstance<DeadlineItemUi.QuizItem>().map { it.row.entity }
        viewModelScope.launch {
            val reminderHours = settingsRepository.currentSettings().assignmentReminderHoursBefore
            CalendarExportHelper.exportAndShareIcs(
                activityContext = activityContext,
                assignments = assignmentCandidates,
                quizzes = quizCandidates,
                reminderHoursBefore = reminderHours,
            ).fold(
                onSuccess = { count ->
                    _ui.update {
                        it.copy(
                            snackbarEvent = AppSnackbarEvent(
                                if (count == 0) {
                                    "No upcoming deadlines with due dates to export"
                                } else {
                                    "Exported $count upcoming deadline(s)"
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
                                    fallback = "Could not export deadlines to calendar.",
                                    source = ErrorSource.CALENDAR,
                                ),
                            ),
                        )
                    }
                },
            )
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
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AcademicOverviewViewModel(
                repository = repository,
                settingsRepository = settingsRepository,
                reminderScheduler = reminderScheduler,
            ) as T
        }
    }
}
