package com.betterbgu.app.feature.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.WatchlistVideoItem
import com.betterbgu.app.core.repository.MoodleRepository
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
    val items: List<WatchlistVideoItem> = emptyList(),
    val courseFilters: List<WatchlistCourseFilter> = emptyList(),
    val selectedCourseId: Long? = null,
    val totalCount: Int = 0,
    val snackbarMessage: String? = null,
)

class WatchlistViewModel(
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class MutableUi(
        val selectedCourseId: Long? = null,
        val snackbarMessage: String? = null,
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
            items = filtered,
            courseFilters = courseFilters,
            selectedCourseId = activeCourseId,
            totalCount = allItems.size,
            snackbarMessage = ui.snackbarMessage,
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
            _ui.update { it.copy(snackbarMessage = "Removed from Watchlist") }
        }
    }

    fun markWatched(item: WatchlistVideoItem) {
        viewModelScope.launch {
            repository.setLectureWatched(
                lectureId = item.lectureId,
                courseId = item.courseId,
                watched = true,
            )
            _ui.update { it.copy(snackbarMessage = "Marked watched and removed from Watchlist") }
        }
    }

    fun consumeSnackbar() {
        _ui.update { it.copy(snackbarMessage = null) }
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
