package com.betterbgu.app.feature.coursehub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseDetailsUiState(
    val isInitialLoading: Boolean = true,
    val course: CourseEntity? = null,
    val snackbarMessage: String? = null,
)

class CourseDetailsViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
) : ViewModel() {

    private val snackbar = MutableStateFlow<String?>(null)

    private val initialCourse = repository.getCachedCourseSnapshot(courseId)

    val uiState: StateFlow<CourseDetailsUiState> = combine(
        repository.observeCourse(courseId),
        snackbar,
    ) { course, msg ->
        CourseDetailsUiState(
            isInitialLoading = false,
            course = course,
            snackbarMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CourseDetailsUiState(
            isInitialLoading = initialCourse == null,
            course = initialCourse,
        ),
    )

    fun setAccentColor(hex: String?) {
        viewModelScope.launch {
            repository.setCourseAccentColor(courseId, hex)
            snackbar.update {
                if (hex == null) "Course color reset to default" else "Course color updated"
            }
        }
    }

    fun setIconKey(iconKey: String?) {
        viewModelScope.launch {
            repository.setCourseIconKey(courseId, iconKey)
            snackbar.update {
                if (iconKey == null) "Course logo set to Auto" else "Course logo updated"
            }
        }
    }

    fun showMessage(message: String) {
        snackbar.update { message }
    }

    fun consumeSnackbar() {
        snackbar.update { null }
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseDetailsViewModel(courseId, repository) as T
        }
    }
}
