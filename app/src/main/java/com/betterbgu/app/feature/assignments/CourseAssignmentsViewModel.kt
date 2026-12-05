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
}

data class AssignmentRowUi(
    val entity: AssignmentEntity,
    val state: AssignmentDisplayState,
    val dueText: String,
    val countdownText: String,
    val extensionText: String?,
    val hasIntroAttachments: Boolean,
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

    val uiState: StateFlow<CourseAssignmentsUiState> = combine(
        repository.observeAssignmentsForCourse(courseId),
        _ui,
    ) { entities, ui ->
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
            )
        }

        val counts = mapOf(
            AssignmentFilter.ALL to mapped.size,
            AssignmentFilter.UPCOMING to mapped.count {
                it.state == AssignmentDisplayState.DUE_SOON ||
                    it.state == AssignmentDisplayState.UPCOMING ||
                    it.state == AssignmentDisplayState.DRAFT
            },
            AssignmentFilter.SUBMITTED to mapped.count { it.state == AssignmentDisplayState.SUBMITTED },
            AssignmentFilter.GRADED to mapped.count { it.state == AssignmentDisplayState.GRADED },
            AssignmentFilter.OVERDUE to mapped.count { it.state == AssignmentDisplayState.OVERDUE },
        )

        val filtered = when (ui.filter) {
            AssignmentFilter.ALL -> mapped
            AssignmentFilter.UPCOMING -> mapped.filter {
                it.state == AssignmentDisplayState.DUE_SOON ||
                    it.state == AssignmentDisplayState.UPCOMING ||
                    it.state == AssignmentDisplayState.DRAFT
            }
            AssignmentFilter.SUBMITTED -> mapped.filter { it.state == AssignmentDisplayState.SUBMITTED }
            AssignmentFilter.GRADED -> mapped.filter { it.state == AssignmentDisplayState.GRADED }
            AssignmentFilter.OVERDUE -> mapped.filter { it.state == AssignmentDisplayState.OVERDUE }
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

    fun refresh() {
        if (_ui.value.isRefreshing) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true, errorMessage = null) }
            val result = repository.refreshCourseAssignments(
                courseId = courseId,
                refreshStatuses = true,
                forceAllStatuses = true,
            )
            result.onSuccess { summary ->
                if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                    reminderScheduler.triggerLocalCheckNow()
                }
                val suffix = if (summary.usedHtmlFallback) " (HTML fallback)" else ""
                _ui.update {
                    it.copy(
                        isRefreshing = false,
                        snackbarMessage = "Synced ${summary.totalCount} assignment(s)$suffix",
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
