package com.betterbgu.app.feature.quizzes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.QuizAttemptDetailEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorKind
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.MoodleRestException
import com.betterbgu.app.core.network.ParsedQuizQuestion
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class QuizQuestionFilter(val label: String) {
    ALL("All"),
    INCORRECT_ONLY("Needs review"),
}

data class QuizAttemptQuestionsUiState(
    val quiz: QuizEntity? = null,
    val detail: QuizAttemptDetailEntity? = null,
    val allQuestions: List<ParsedQuizQuestion> = emptyList(),
    val visibleQuestions: List<ParsedQuizQuestion> = emptyList(),
    val filter: QuizQuestionFilter = QuizQuestionFilter.ALL,
    val isReview: Boolean = true,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val reviewRestricted: Boolean = false,
    val error: AppError? = null,
)

class QuizAttemptQuestionsViewModel(
    private val quizId: Long,
    private val attemptId: Long,
    private val isReview: Boolean,
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class MutableUi(
        val filter: QuizQuestionFilter = QuizQuestionFilter.ALL,
        val isLoading: Boolean = true,
        val isRefreshing: Boolean = false,
        val reviewRestricted: Boolean = false,
        val error: AppError? = null,
    )

    private val _ui = MutableStateFlow(MutableUi())

    val uiState: StateFlow<QuizAttemptQuestionsUiState> = combine(
        repository.observeQuiz(quizId),
        repository.observeQuizAttemptDetail(attemptId),
        _ui,
    ) { quiz, detail, ui ->
        val questions = rememberDecodedQuestions(detail?.questionsJson)
        val filtered = when (ui.filter) {
            QuizQuestionFilter.ALL -> questions
            QuizQuestionFilter.INCORRECT_ONLY -> questions.filter { q ->
                val s = q.stateClass.lowercase()
                s.contains("incorrect") || s.contains("wrong") || s.contains("partial") || s.contains("notanswered")
            }
        }
        QuizAttemptQuestionsUiState(
            quiz = quiz,
            detail = detail,
            allQuestions = questions,
            visibleQuestions = filtered,
            filter = ui.filter,
            isReview = detail?.isReview ?: isReview,
            isLoading = ui.isLoading && detail == null,
            isRefreshing = ui.isRefreshing,
            reviewRestricted = ui.reviewRestricted,
            error = ui.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QuizAttemptQuestionsUiState(isReview = isReview),
    )

    init {
        load(forceRefresh = !isReview)
    }

    fun setFilter(filter: QuizQuestionFilter) {
        _ui.update { it.copy(filter = filter) }
    }

    fun refresh() {
        load(forceRefresh = true)
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    private fun load(forceRefresh: Boolean) {
        if (_ui.value.isRefreshing) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true, error = null, reviewRestricted = false) }
            repository.loadQuizAttemptQuestions(
                quizId = quizId,
                attemptId = attemptId,
                isReview = isReview,
                forceRefresh = forceRefresh,
            ).onSuccess {
                _ui.update { it.copy(isLoading = false, isRefreshing = false, error = null) }
            }.onFailure { err ->
                val restCode = (err as? MoodleRestException)?.errorCode.orEmpty().lowercase()
                val restricted = restCode.contains("noreview") ||
                    restCode.contains("cannotreview") ||
                    err.message.orEmpty().contains("not permitted to review", ignoreCase = true)
                val hasCached = uiState.value.allQuestions.isNotEmpty()
                _ui.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        reviewRestricted = restricted,
                        error = if (restricted) {
                            AppError(
                                kind = AppErrorKind.AUTH_EXPIRED,
                                message = "Review is not currently permitted by your instructor for this attempt.",
                                isRetryable = false,
                            )
                        } else {
                            AppErrorMapper.from(
                                throwable = err,
                                fallback = "Could not load quiz questions.",
                                hasCachedData = hasCached,
                            )
                        },
                    )
                }
            }
        }
    }

    private fun rememberDecodedQuestions(raw: String?): List<ParsedQuizQuestion> {
        if (raw.isNullOrBlank()) return emptyList()
        return MoodleQuizParsers.decodeQuestions(raw)
    }

    class Factory(
        private val quizId: Long,
        private val attemptId: Long,
        private val isReview: Boolean,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return QuizAttemptQuestionsViewModel(
                quizId = quizId,
                attemptId = attemptId,
                isReview = isReview,
                repository = repository,
            ) as T
        }
    }
}
