package com.betterbgu.app.feature.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseGradeSummaryEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.feature.assignments.AssignmentRowUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AcademicOverviewTab(val index: Int, val label: String) {
    DEADLINES(0, "Deadlines"),
    GRADES(1, "Grades"),
}

data class CourseGradeOverviewCardUi(
    val courseId: Long,
    val courseName: String,
    val shortname: String,
    val gradeFormatted: String,
    val hasNumericGrade: Boolean,
    val rank: Int?,
    val isPinnedOrStarred: Boolean,
    val lastSyncedAt: Long,
)

data class AcademicOverviewUiState(
    val selectedTab: AcademicOverviewTab = AcademicOverviewTab.DEADLINES,
    val overdue: List<AssignmentRowUi> = emptyList(),
    val dueSoon: List<AssignmentRowUi> = emptyList(),
    val upcoming: List<AssignmentRowUi> = emptyList(),
    val completed: List<AssignmentRowUi> = emptyList(),
    val showCompleted: Boolean = false,
    val onlyActiveCourses: Boolean = false,
    val deadlinesLastSyncedMs: Long = 0L,
    val isRefreshingDeadlines: Boolean = false,
    val gradeCards: List<CourseGradeOverviewCardUi> = emptyList(),
    val gradedCoursesCount: Int = 0,
    val gradesLastSyncedMs: Long = 0L,
    val isRefreshingGrades: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val urgentDeadlinesCount: Int get() = overdue.size + dueSoon.size
    val totalDeadlinesCount: Int get() = overdue.size + dueSoon.size + upcoming.size + completed.size
}

class AcademicOverviewViewModel(
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
    initialTab: AcademicOverviewTab = AcademicOverviewTab.DEADLINES,
) : ViewModel() {

    private data class MutableUi(
        val selectedTab: AcademicOverviewTab,
        val showCompleted: Boolean = false,
        val onlyActiveCourses: Boolean = false,
        val isRefreshingDeadlines: Boolean = false,
        val isRefreshingGrades: Boolean = false,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private val _ui = MutableStateFlow(MutableUi(selectedTab = initialTab))

    val uiState: StateFlow<AcademicOverviewUiState> = combine(
        repository.observeAllAssignments(),
        repository.observeAllGradeSummaries(),
        repository.observeCourses(CourseClassification.ALL),
        _ui,
    ) { assignments, summaries, courses, ui ->
        val now = System.currentTimeMillis()
        val coursesById = courses.associateBy { it.id }
        val activeCourseIds = courses
            .filter { it.isInProgress || it.isFavourite || it.isPinned }
            .map { it.id }
            .toSet()

        val filteredAssignments = if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
            assignments.filter { it.courseId in activeCourseIds }
        } else {
            assignments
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
            val resolvedEntity = if (entity.courseName.isBlank()) {
                val courseName = coursesById[entity.courseId]?.fullname.orEmpty()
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

        val filteredSummaries = if (ui.onlyActiveCourses && activeCourseIds.isNotEmpty()) {
            summaries.filter { it.courseId in activeCourseIds }
        } else {
            summaries
        }

        val gradeCards = buildGradeCards(filteredSummaries, coursesById)
        val gradedCount = gradeCards.count { it.hasNumericGrade }

        AcademicOverviewUiState(
            selectedTab = ui.selectedTab,
            overdue = overdue,
            dueSoon = dueSoon,
            upcoming = upcoming,
            completed = completed,
            showCompleted = ui.showCompleted,
            onlyActiveCourses = ui.onlyActiveCourses,
            deadlinesLastSyncedMs = assignments.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            isRefreshingDeadlines = ui.isRefreshingDeadlines,
            gradeCards = gradeCards,
            gradedCoursesCount = gradedCount,
            gradesLastSyncedMs = summaries.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            isRefreshingGrades = ui.isRefreshingGrades,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AcademicOverviewUiState(selectedTab = initialTab),
    )

    private fun buildGradeCards(
        summaries: List<CourseGradeSummaryEntity>,
        coursesById: Map<Long, CourseEntity>,
    ): List<CourseGradeOverviewCardUi> {
        return summaries.map { summary ->
            val course = coursesById[summary.courseId]
            val formatted = summary.gradeFormatted.ifBlank { "-" }
            val hasGrade = summary.rawGrade.toDoubleOrNull() != null ||
                (formatted.isNotBlank() && formatted != "-" && formatted != "–")
            CourseGradeOverviewCardUi(
                courseId = summary.courseId,
                courseName = course?.fullname?.takeIf { it.isNotBlank() } ?: summary.courseName,
                shortname = course?.shortname.orEmpty(),
                gradeFormatted = formatted,
                hasNumericGrade = hasGrade,
                rank = summary.rank,
                isPinnedOrStarred = course?.let { it.isPinned || it.isFavourite } ?: false,
                lastSyncedAt = summary.lastSyncedAt,
            )
        }.sortedWith(
            compareByDescending<CourseGradeOverviewCardUi> { it.isPinnedOrStarred }
                .thenByDescending { it.hasNumericGrade }
                .thenBy { it.courseName.lowercase() },
        )
    }

    fun selectTab(tab: AcademicOverviewTab) {
        _ui.update { it.copy(selectedTab = tab) }
    }

    fun toggleShowCompleted() {
        _ui.update { it.copy(showCompleted = !it.showCompleted) }
    }

    fun toggleOnlyActiveCourses() {
        _ui.update { it.copy(onlyActiveCourses = !it.onlyActiveCourses) }
    }

    fun refreshActiveTab() {
        when (_ui.value.selectedTab) {
            AcademicOverviewTab.DEADLINES -> refreshDeadlines()
            AcademicOverviewTab.GRADES -> refreshGrades()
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
                            snackbarMessage = "Synced $count assignment(s) across ${targetIds.size} course(s)",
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

    fun refreshGrades() {
        if (_ui.value.isRefreshingGrades) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshingGrades = true, errorMessage = null) }
            repository.refreshOverviewGrades()
                .onSuccess { count ->
                    _ui.update {
                        it.copy(
                            isRefreshingGrades = false,
                            snackbarMessage = "Synced grades for $count course(s)",
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update {
                        it.copy(
                            isRefreshingGrades = false,
                            errorMessage = err.message ?: "Failed to refresh course grades",
                        )
                    }
                }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    fun dismissError() {
        _ui.update { it.copy(errorMessage = null) }
    }

    class Factory(
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val reminderScheduler: AssignmentReminderScheduler,
        private val initialTab: AcademicOverviewTab = AcademicOverviewTab.DEADLINES,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AcademicOverviewViewModel(
                repository = repository,
                settingsRepository = settingsRepository,
                reminderScheduler = reminderScheduler,
                initialTab = initialTab,
            ) as T
        }
    }
}
