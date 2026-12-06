package com.betterbgu.app.feature.assignments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.network.AssignmentDisplayState
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AssignmentFilter(val label: String) {
    ALL("All"),
    UPCOMING("Upcoming"),
    SUBMITTED("Submitted"),
    GRADED("Graded"),
    OVERDUE("Overdue"),
    MUTED("Muted"),
}

data class AssignmentRowUi(
    val entity: AssignmentEntity,
    val state: AssignmentDisplayState,
    val dueText: String,
    val countdownText: String,
    val extensionText: String?,
    val hasIntroAttachments: Boolean,
    val courseAccentColorHex: String? = null,
)

data class CourseAssignmentsUiState(
    val items: List<AssignmentRowUi> = emptyList(),
    val counts: Map<AssignmentFilter, Int> = emptyMap(),
    val filter: AssignmentFilter = AssignmentFilter.ALL,
    val isRefreshing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
)

class CourseAssignmentsViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: AssignmentReminderScheduler,
) : ViewModel() {

    private data class MutableUi(
        val filter: AssignmentFilter = AssignmentFilter.ALL,
        val isRefreshing: Boolean = false,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())
    private var lastAutoRefreshAttemptMs: Long = 0L

    val uiState: StateFlow<CourseAssignmentsUiState> = combine(
        repository.observeAssignmentsForCourse(courseId),
        repository.observeCourse(courseId),
        _ui,
    ) { entities, course, ui ->
        val now = System.currentTimeMillis()
        val mapped = entities.map { entity ->
            val displayState = MoodleAssignmentsGradesParsers.classifyAssignmentState(
                submissionStatus = entity.submissionStatus,
                isGraded = entity.isGraded,
                gradeForDisplay = entity.gradeForDisplay,
                dueDateMs = entity.dueDateMs,
                extensionDueDateMs = entity.extensionDueDateMs,
                nowMs = now,
            )
            val effectiveDue = entity.effectiveDueDateMs
            AssignmentRowUi(
                entity = entity,
                state = displayState,
                dueText = MoodleAssignmentsGradesParsers.formatDueDate(effectiveDue),
                countdownText = MoodleAssignmentsGradesParsers.formatDueCountdown(
                    dueDateMs = entity.dueDateMs,
                    extensionDueDateMs = entity.extensionDueDateMs,
                    nowMs = now,
                ),
                extensionText = if (entity.extensionDueDateMs > 0L) {
                    "Extended: ${MoodleAssignmentsGradesParsers.formatDueDate(entity.extensionDueDateMs)}"
                } else {
                    null
                },
                hasIntroAttachments = !entity.introAttachmentsJson.isNullOrBlank() &&
                    entity.introAttachmentsJson != "[]",
                courseAccentColorHex = course?.accentColorHex,
            )
        }

        val active = mapped.filterNot { it.entity.isMuted }
        val muted = mapped.filter { it.entity.isMuted }

        val counts = mapOf(
            AssignmentFilter.ALL to active.size,
            AssignmentFilter.UPCOMING to active.count {
                it.state == AssignmentDisplayState.DUE_SOON ||
                    it.state == AssignmentDisplayState.UPCOMING ||
                    it.state == AssignmentDisplayState.DRAFT
            },
            AssignmentFilter.SUBMITTED to active.count { it.state == AssignmentDisplayState.SUBMITTED },
            AssignmentFilter.GRADED to active.count { it.state == AssignmentDisplayState.GRADED },
            AssignmentFilter.OVERDUE to active.count { it.state == AssignmentDisplayState.OVERDUE },
            AssignmentFilter.MUTED to muted.size,
        )

        val filtered = when (ui.filter) {
            AssignmentFilter.ALL -> active
            AssignmentFilter.UPCOMING -> active.filter {
                it.state == AssignmentDisplayState.DUE_SOON ||
                    it.state == AssignmentDisplayState.UPCOMING ||
                    it.state == AssignmentDisplayState.DRAFT
            }
            AssignmentFilter.SUBMITTED -> active.filter { it.state == AssignmentDisplayState.SUBMITTED }
            AssignmentFilter.GRADED -> active.filter { it.state == AssignmentDisplayState.GRADED }
            AssignmentFilter.OVERDUE -> active.filter { it.state == AssignmentDisplayState.OVERDUE }
            AssignmentFilter.MUTED -> muted
        }

        CourseAssignmentsUiState(
            items = filtered,
            counts = counts,
            filter = ui.filter,
            isRefreshing = ui.isRefreshing,
            lastSyncedAtMs = entities.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseAssignmentsUiState(),
    )

    fun setFilter(filter: AssignmentFilter) {
        _ui.update { it.copy(filter = filter) }
    }

    fun toggleMute(entity: AssignmentEntity) {
        val nextMuted = !entity.isMuted
        viewModelScope.launch {
            repository.setAssignmentMuted(entity.assignId, nextMuted)
            _ui.update {
                it.copy(
                    snackbarMessage = if (nextMuted) {
                        "Muted \"${entity.name}\" — hidden from deadlines & reminders"
                    } else {
                        "Unmuted \"${entity.name}\""
                    },
                )
            }
        }
    }

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "assignments")
            if (com.betterbgu.app.core.repository.CourseSectionSyncRules.isStale(lastSynced, System.currentTimeMillis())) {
                performRefresh(silent = true)
            }
        }
    }

    fun refresh() {
        performRefresh(silent = false)
    }

    private fun performRefresh(silent: Boolean) {
        if (_ui.value.isRefreshing) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true, errorMessage = null) }
            val result = repository.refreshCourseAssignments(
                courseId = courseId,
                refreshStatuses = true,
                forceAllStatuses = !silent,
            )
            result.onSuccess { summary ->
                if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                    reminderScheduler.triggerLocalCheckNow()
                }
                val suffix = if (summary.usedHtmlFallback) " (HTML fallback)" else ""
                _ui.update {
                    it.copy(
                        isRefreshing = false,
                        snackbarMessage = if (silent) it.snackbarMessage else "Synced ${summary.totalCount} assignment(s)$suffix",
                    )
                }
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        isRefreshing = false,
                        errorMessage = err.message ?: "Failed to refresh assignments",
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
        private val courseId: Long,
        private val repository: MoodleRepository,
        private val settingsRepository: SettingsRepository,
        private val reminderScheduler: AssignmentReminderScheduler,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseAssignmentsViewModel(courseId, repository, settingsRepository, reminderScheduler) as T
        }
    }
}
