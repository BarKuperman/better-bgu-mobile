package com.betterbgu.app.feature.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.feature.assignments.AssignmentRowUi
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AcademicOverviewUiState(
    val isInitialLoading: Boolean = true,
    val overdue: List<AssignmentRowUi> = emptyList(),
    val dueSoon: List<AssignmentRowUi> = emptyList(),
    val upcoming: List<AssignmentRowUi> = emptyList(),
    val completed: List<AssignmentRowUi> = emptyList(),
    val showCompleted: Boolean = false,
    val onlyActiveCourses: Boolean = false,
    val deadlinesLastSyncedMs: Long = 0L,
    val isRefreshingDeadlines: Boolean = false,
    val errorMessage: String? = null,
    val snackbarEvent: AppSnackbarEvent? = null,
) {
    val urgentDeadlinesCount: Int get() = overdue.size + dueSoon.size
    val totalDeadlinesCount: Int get() = overdue.size + dueSoon.size + upcoming.size + completed.size
}

/**
 * ViewModel for the cross-course Deadlines overview screen launched from the Courses top bar.
 */
class AcademicOverviewViewModel(
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
) : ViewModel() {

    private data class MutableUi(
        val showCompleted: Boolean = false,
        val onlyActiveCourses: Boolean = false,
        val isRefreshingDeadlines: Boolean = false,
        val errorMessage: String? = null,
        val snackbarEvent: AppSnackbarEvent? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())

    val uiState: StateFlow<AcademicOverviewUiState> = combine(
        repository.observeAllAssignments(),
        repository.observeCourses(CourseClassification.ALL),
        _ui,
    ) { assignments, courses, ui ->
        val now = System.currentTimeMillis()
        val coursesById = courses.associateBy { it.id }
        val activeCourseIds = courses
            .filter { it.isInProgress || it.isFavourite || it.isPinned }
            .map { it.id }
            .toSet()

        val unmuted = assignments.filterNot { it.isMuted }
        val filteredAssignments = if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
            unmuted.filter { it.courseId in activeCourseIds }
        } else {
            unmuted
        }

        val mapped = filteredAssignments.map { entity ->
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
            )
        }

        val overdue = mapped
            .filter { it.state == AssignmentDisplayState.OVERDUE }
            .sortedByDescending { it.entity.effectiveDueDateMs }
        val dueSoon = mapped
            .filter { it.state == AssignmentDisplayState.DUE_SOON }
            .sortedBy { it.entity.effectiveDueDateMs }
        val upcoming = mapped
            .filter {
                it.state == AssignmentDisplayState.UPCOMING ||
                    it.state == AssignmentDisplayState.DRAFT ||
                    it.state == AssignmentDisplayState.NO_DUE_DATE
            }
            .sortedWith(
                compareBy<AssignmentRowUi> { if (it.entity.effectiveDueDateMs > 0L) 0 else 1 }
                    .thenBy { it.entity.effectiveDueDateMs },
            )
        val completed = mapped
            .filter { it.state == AssignmentDisplayState.SUBMITTED || it.state == AssignmentDisplayState.GRADED }
            .sortedByDescending {
                maxOf(it.entity.effectiveDueDateMs, it.entity.submittedAtMs, it.entity.gradedAtMs)
            }

        AcademicOverviewUiState(
            isInitialLoading = false,
            overdue = overdue,
            dueSoon = dueSoon,
            upcoming = upcoming,
            completed = completed,
            showCompleted = ui.showCompleted,
            onlyActiveCourses = ui.onlyActiveCourses,
            deadlinesLastSyncedMs = assignments.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            isRefreshingDeadlines = ui.isRefreshingDeadlines,
            errorMessage = ui.errorMessage,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AcademicOverviewUiState(),
    )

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

    fun refreshDeadlines() {
        if (_ui.value.isRefreshingDeadlines) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshingDeadlines = true, errorMessage = null) }
            var allCourses = repository.observeCourses(CourseClassification.ALL).first()
            if (allCourses.isEmpty()) {
                repository.refreshCourses(CourseClassification.IN_PROGRESS)
                allCourses = repository.observeCourses(CourseClassification.ALL).first()
            }
            val activeIds = allCourses
                .filter { it.isInProgress || it.isFavourite || it.isPinned }
                .map { it.id }
            val targetIds = if (activeIds.isNotEmpty()) activeIds else allCourses.map { it.id }
            if (targetIds.isEmpty()) {
                _ui.update {
                    it.copy(
                        isRefreshingDeadlines = false,
                        errorMessage = "No courses found to check for assignments.",
                    )
                }
                return@launch
            }
            repository.refreshAllAssignmentsBatch(courseIds = targetIds, refreshOpenStatuses = true)
                .onSuccess { count ->
                    if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                        reminderScheduler.triggerLocalCheckNow()
                    }
                    _ui.update {
                        it.copy(
                            isRefreshingDeadlines = false,
                            snackbarEvent = AppSnackbarEvent("Synced $count assignment(s) across ${targetIds.size} course(s)"),
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update {
                        it.copy(
                            isRefreshingDeadlines = false,
                            errorMessage = err.message ?: "Failed to refresh deadlines",
                        )
                    }
                }
        }
    }

    fun exportUpcomingToCalendar(activityContext: android.content.Context) {
        val state = uiState.value
        val candidates = (state.dueSoon + state.upcoming).map { it.entity }
        viewModelScope.launch {
            val reminderHours = settingsRepository.currentSettings().assignmentReminderHoursBefore
            com.betterbgu.app.core.calendar.CalendarExportHelper.exportAndShareIcs(
                activityContext = activityContext,
                assignments = candidates,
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
                            snackbarEvent = AppSnackbarEvent(err.message ?: "Failed to export deadlines"),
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
        _ui.update { it.copy(errorMessage = null) }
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
