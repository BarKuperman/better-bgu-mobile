package com.betterbgu.app.feature.grades

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseTotalHeroUi(
    val gradeFormatted: String,
    val rangeFormatted: String,
    val percentageFormatted: String,
    val letterGradeFormatted: String,
    val progressFraction: Float?,
    val gradedItemCount: Int,
    val totalItemCount: Int,
    val averageFormatted: String,
)

data class GradeCategoryGroupUi(
    val key: String,
    val title: String,
    val summaryRow: CourseGradeItemEntity?,
    val items: List<CourseGradeItemEntity>,
    val isExpanded: Boolean,
)

data class CourseGradesUiState(
    val isInitialLoading: Boolean = true,
    val courseTotal: CourseTotalHeroUi? = null,
    val categories: List<GradeCategoryGroupUi> = emptyList(),
    val expandedFeedbackIds: Set<String> = emptySet(),
    val hasAnyData: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val error: AppError? = null,
    val snackbarMessage: String? = null,
)

class CourseGradesViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class MutableUi(
        val collapsedCategoryKeys: Set<String> = emptySet(),
        val expandedFeedbackIds: Set<String> = emptySet(),
        val isRefreshing: Boolean = false,
        val error: AppError? = null,
        val snackbarMessage: String? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())

    val uiState: StateFlow<CourseGradesUiState> = combine(
        repository.observeGradeItemsForCourse(courseId),
        repository.observeGradeSummaryForCourse(courseId),
        repository.observeSectionLastSyncedAt(courseId, "grades"),
        _ui,
    ) { items, summary, sectionSyncedAt, ui ->
        val visibleItems = items.filterNot { it.isHidden }
        val courseTotalRow = visibleItems.firstOrNull { it.itemType == "course" }
        val categoryRows = visibleItems.filter { it.itemType == "category" }
        val leafItems = visibleItems.filter { it.itemType != "course" && it.itemType != "category" }

        val gradedCount = leafItems.count { item ->
            item.gradeRaw != null ||
                (item.gradeFormatted.isNotBlank() && item.gradeFormatted != "-" && item.gradeFormatted != "–")
        }

        val hero = when {
            courseTotalRow != null -> {
                val pct = MoodleAssignmentsGradesParsers.extractNumericPercentage(
                    percentageFormatted = courseTotalRow.percentageFormatted,
                    gradeRaw = courseTotalRow.gradeRaw,
                    gradeMin = courseTotalRow.gradeMin,
                    gradeMax = courseTotalRow.gradeMax,
                )
                CourseTotalHeroUi(
                    gradeFormatted = courseTotalRow.gradeFormatted.ifBlank { "-" },
                    rangeFormatted = courseTotalRow.rangeFormatted,
                    percentageFormatted = courseTotalRow.percentageFormatted,
                    letterGradeFormatted = courseTotalRow.letterGradeFormatted,
                    progressFraction = pct?.div(100f),
                    gradedItemCount = gradedCount,
                    totalItemCount = leafItems.size,
                    averageFormatted = courseTotalRow.averageFormatted,
                )
            }
            summary != null && summary.gradeFormatted.isNotBlank() -> {
                val pct = MoodleAssignmentsGradesParsers.extractNumericPercentage(
                    percentageFormatted = summary.gradeFormatted,
                    gradeRaw = summary.rawGrade.toDoubleOrNull(),
                    gradeMin = 0.0,
                    gradeMax = 100.0,
                )
                CourseTotalHeroUi(
                    gradeFormatted = summary.gradeFormatted,
                    rangeFormatted = "",
                    percentageFormatted = "",
                    letterGradeFormatted = "",
                    progressFraction = pct?.div(100f),
                    gradedItemCount = gradedCount,
                    totalItemCount = leafItems.size,
                    averageFormatted = "",
                )
            }
            leafItems.isNotEmpty() -> {
                CourseTotalHeroUi(
                    gradeFormatted = "-",
                    rangeFormatted = "",
                    percentageFormatted = "",
                    letterGradeFormatted = "",
                    progressFraction = null,
                    gradedItemCount = gradedCount,
                    totalItemCount = leafItems.size,
                    averageFormatted = "",
                )
            }
            else -> null
        }

        val categoryById = categoryRows.filter { it.categoryId > 0L }.associateBy { it.categoryId }
        val categoryByName = categoryRows
            .filter { it.categoryName.isNotBlank() }
            .associateBy { it.categoryName }

        // Group leaf items preserving Moodle sortOrder
        val grouped = LinkedHashMap<String, MutableList<CourseGradeItemEntity>>()
        val groupTitles = LinkedHashMap<String, String>()
        val groupSummaries = LinkedHashMap<String, CourseGradeItemEntity?>()

        for (item in leafItems) {
            val matchedCatRow = when {
                item.categoryId > 0L && categoryById.containsKey(item.categoryId) -> categoryById[item.categoryId]
                item.categoryName.isNotBlank() && categoryByName.containsKey(item.categoryName) -> categoryByName[item.categoryName]
                else -> null
            }
            val groupKey = when {
                matchedCatRow != null && matchedCatRow.categoryId > 0L -> "cat_${matchedCatRow.categoryId}"
                item.categoryName.isNotBlank() -> "name_${item.categoryName}"
                else -> "course_items"
            }
            val groupTitle = matchedCatRow?.itemName?.takeIf { it.isNotBlank() }
                ?: item.categoryName.takeIf { it.isNotBlank() }
                ?: "Course Items"

            grouped.getOrPut(groupKey) { mutableListOf() }.add(item)
            groupTitles.putIfAbsent(groupKey, groupTitle)
            if (matchedCatRow != null) {
                groupSummaries.putIfAbsent(groupKey, matchedCatRow)
            }
        }

        // Also surface any category summary row that has a grade even if it has 0 visible child items
        for (catRow in categoryRows) {
            val key = if (catRow.categoryId > 0L) "cat_${catRow.categoryId}" else "name_${catRow.itemName}"
            if (!grouped.containsKey(key) && catRow.gradeFormatted.isNotBlank() && catRow.gradeFormatted != "-") {
                grouped[key] = mutableListOf()
                groupTitles[key] = catRow.itemName.ifBlank { "Category" }
                groupSummaries[key] = catRow
            }
        }

        val categories = grouped.entries.map { (key, list) ->
            GradeCategoryGroupUi(
                key = key,
                title = groupTitles[key] ?: "Course Items",
                summaryRow = groupSummaries[key],
                items = list,
                isExpanded = key !in ui.collapsedCategoryKeys,
            )
        }

        val lastSynced = maxOf(
            items.maxOfOrNull { it.lastSyncedAt } ?: 0L,
            summary?.lastSyncedAt ?: 0L,
            sectionSyncedAt,
        )

        CourseGradesUiState(
            isInitialLoading = false,
            courseTotal = hero,
            categories = categories,
            expandedFeedbackIds = ui.expandedFeedbackIds,
            hasAnyData = hero != null || categories.isNotEmpty(),
            isRefreshing = ui.isRefreshing,
            lastSyncedAtMs = lastSynced,
            error = ui.error,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseGradesUiState(),
    )

    fun toggleCategory(key: String) {
        _ui.update { state ->
            val next = if (key in state.collapsedCategoryKeys) {
                state.collapsedCategoryKeys - key
            } else {
                state.collapsedCategoryKeys + key
            }
            state.copy(collapsedCategoryKeys = next)
        }
    }

    fun toggleFeedback(itemId: String) {
        _ui.update { state ->
            val next = if (itemId in state.expandedFeedbackIds) {
                state.expandedFeedbackIds - itemId
            } else {
                state.expandedFeedbackIds + itemId
            }
            state.copy(expandedFeedbackIds = next)
        }
    }

    private var lastAutoRefreshAttemptMs: Long = 0L

    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefreshAttemptMs < 30_000L) return
        lastAutoRefreshAttemptMs = now
        viewModelScope.launch {
            val lastSynced = repository.getSectionLastSyncedAt(courseId, "grades")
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
            _ui.update { it.copy(isRefreshing = true, error = null) }
            repository.refreshCourseGrades(courseId)
                .onSuccess { summary ->
                    val suffix = if (summary.usedHtmlFallback) " (HTML fallback)" else ""
                    _ui.update {
                        it.copy(
                            isRefreshing = false,
                            snackbarMessage = if (silent) it.snackbarMessage else "Synced ${summary.itemCount} grade item(s)$suffix",
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update {
                        it.copy(
                            isRefreshing = false,
                            error = AppErrorMapper.from(
                                throwable = err,
                                fallback = "Could not refresh grades.",
                                hasCachedData = uiState.value.hasAnyData,
                            ),
                        )
                    }
                }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseGradesViewModel(courseId, repository) as T
        }
    }
}
