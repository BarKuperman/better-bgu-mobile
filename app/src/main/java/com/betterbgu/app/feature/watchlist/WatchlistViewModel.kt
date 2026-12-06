package com.betterbgu.app.feature.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.WatchlistVideoItem
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WatchlistCourseFilter(
    val courseId: Long,
    val courseName: String,
    val count: Int,
)

data class WatchlistUiState(
    val isInitialLoading: Boolean = true,
    val items: List<WatchlistVideoItem> = emptyList(),
    val courseFilters: List<WatchlistCourseFilter> = emptyList(),
    val selectedCourseId: Long? = null,
    val totalCount: Int = 0,
    val snackbarEvent: AppSnackbarEvent? = null,
)

class WatchlistViewModel(
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class MutableUi(
        val selectedCourseId: Long? = null,
        val snackbarEvent: AppSnackbarEvent? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())

    val uiState: StateFlow<WatchlistUiState> = combine(
        repository.observeWatchlistItems(),
        _ui,
    ) { allItems, ui ->
        val courseFilters = allItems
            .groupBy { it.courseId }
            .map { (cid, list) ->
                WatchlistCourseFilter(
                    courseId = cid,
                    courseName = list.firstOrNull()?.courseName?.ifBlank { "Course #$cid" } ?: "Course #$cid",
                    count = list.size,
                )
            }
            .sortedBy { it.courseName.lowercase() }

        val activeCourseId = ui.selectedCourseId?.takeIf { id -> courseFilters.any { it.courseId == id } }
        val filtered = if (activeCourseId == null) {
            allItems
        } else {
            allItems.filter { it.courseId == activeCourseId }
        }

        WatchlistUiState(
            isInitialLoading = false,
            items = filtered,
            courseFilters = courseFilters,
            selectedCourseId = activeCourseId,
            totalCount = allItems.size,
            snackbarEvent = ui.snackbarEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WatchlistUiState(),
    )

    fun selectCourse(courseId: Long?) {
        _ui.update { it.copy(selectedCourseId = courseId) }
    }

    fun removeFromWatchlist(item: WatchlistVideoItem) {
        viewModelScope.launch {
            repository.removeFromWatchlist(item.lectureId)
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        message = "Removed from Watchlist",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                repository.addToWatchlist(item.lectureId, item.courseId)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun markWatched(item: WatchlistVideoItem) {
        viewModelScope.launch {
            repository.setLectureWatched(
                lectureId = item.lectureId,
                courseId = item.courseId,
                watched = true,
            )
            _ui.update {
                it.copy(
                    snackbarEvent = AppSnackbarEvent(
                        message = "Marked watched",
                        actionLabel = "Undo",
                        onAction = {
                            viewModelScope.launch {
                                repository.setLectureWatched(
                                    lectureId = item.lectureId,
                                    courseId = item.courseId,
                                    watched = false,
                                )
                                repository.addToWatchlist(item.lectureId, item.courseId)
                            }
                        },
                    ),
                )
            }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarEvent = null) }
    }

    class Factory(
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WatchlistViewModel(repository) as T
        }
    }
}
