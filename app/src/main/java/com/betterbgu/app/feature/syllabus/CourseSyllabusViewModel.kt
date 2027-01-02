package com.betterbgu.app.feature.syllabus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.CourseSyllabusEntity
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.network.ParsedCourseSyllabus
import com.betterbgu.app.core.network.SyllabusLanguageOption
import com.betterbgu.app.core.network.SyllabusLanguageState
import com.betterbgu.app.core.network.SyllabusStatus
import com.betterbgu.app.core.repository.MoodleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseSyllabusUiState(
    val isInitialLoading: Boolean = true,
    val courseId: Long = -1L,
    val courseName: String = "",
    val courseAccentColorHex: String? = null,
    val status: String? = null,
    val syllabus: ParsedCourseSyllabus? = null,
    val syllabusUrl: String? = null,
    val activeLanguageState: Int = SyllabusLanguageState.UNKNOWN,
    val availableLanguages: List<SyllabusLanguageOption> = emptyList(),
    val selectedStaffGroup: String = SyllabusRules.ALL_GROUPS_VALUE,
    val lastUpdatedMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val isSwitchingLanguage: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val isNotPublished: Boolean
        get() = status == SyllabusStatus.NOT_AVAILABLE && syllabus == null
}

class CourseSyllabusViewModel(
    private val courseId: Long,
    private val repository: MoodleRepository,
) : ViewModel() {

    private data class LocalUi(
        val selectedStaffGroup: String = SyllabusRules.ALL_GROUPS_VALUE,
        val isRefreshing: Boolean = false,
        val isSwitchingLanguage: Boolean = false,
        val errorMessage: String? = null,
        val snackbarMessage: String? = null,
    )

    private val localUi = MutableStateFlow(LocalUi())
    private var hasAttemptedInitialLoad: Boolean = false

    val uiState: StateFlow<CourseSyllabusUiState> = combine(
        repository.observeCourse(courseId),
        repository.observeCourseSyllabus(courseId),
        localUi,
    ) { course, entity, ui ->
        val payload = SyllabusRules.resolveActivePayload(entity) { raw ->
            repository.parseCachedSyllabusPayload(raw)
        }
        val availableLanguages = payload?.availableLanguages?.takeIf { it.isNotEmpty() }
            ?: repository.parseCachedSyllabusLanguages(entity?.availableLanguagesJson)

        val staffBlock = payload?.blocks?.firstOrNull { it.type == "course_staff" }
        val groupOptions = staffBlock?.let {
            SyllabusRules.resolveStaffGroupOptions(it.staffGroupOptions, it.staffSessions)
        }.orEmpty()
        val validGroup = if (ui.selectedStaffGroup == SyllabusRules.ALL_GROUPS_VALUE ||
            groupOptions.any { it.value == ui.selectedStaffGroup }
        ) {
            ui.selectedStaffGroup
        } else {
            SyllabusRules.ALL_GROUPS_VALUE
        }

        val activeLang = payload?.languageState
            ?: entity?.activeLanguageState
            ?: SyllabusLanguageState.UNKNOWN

        val activeUrl = payload?.pageUrl?.takeIf { it.isNotBlank() }
            ?: availableLanguages.firstOrNull { it.state == activeLang }?.url
            ?: entity?.syllabusUrl

        CourseSyllabusUiState(
            isInitialLoading = false,
            courseId = courseId,
            courseName = course?.fullname.orEmpty(),
            courseAccentColorHex = course?.accentColorHex,
            status = entity?.status,
            syllabus = payload,
            syllabusUrl = activeUrl,
            activeLanguageState = activeLang,
            availableLanguages = availableLanguages,
            selectedStaffGroup = validGroup,
            lastUpdatedMs = entity?.lastSyncedAt ?: 0L,
            isRefreshing = ui.isRefreshing,
            isSwitchingLanguage = ui.isSwitchingLanguage,
            errorMessage = ui.errorMessage,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CourseSyllabusUiState(
            isInitialLoading = true,
            courseId = courseId,
            courseName = repository.getCachedCourseSnapshot(courseId)?.fullname.orEmpty(),
            courseAccentColorHex = repository.getCachedCourseSnapshot(courseId)?.accentColorHex,
        ),
    )

    /**
     * Loads the syllabus once if this course has never been synced before.
     * Once synced, subsequent opens never auto-refresh (manual refresh only).
     */
    fun loadIfNeverSynced() {
        if (hasAttemptedInitialLoad) return
        viewModelScope.launch {
            val cached: CourseSyllabusEntity? = repository.observeCourseSyllabus(courseId).first()
            if (!SyllabusRules.shouldAutoLoadInitial(cached, hasAttemptedInitialLoad)) {
                hasAttemptedInitialLoad = true
                return@launch
            }
            hasAttemptedInitialLoad = true
            executeRefresh(
                preferredLanguageState = null,
                forceRediscoverLink = true,
                isLanguageSwitch = false,
            )
        }
    }

    /**
     * Explicit user-triggered refresh (pull-to-refresh or TopAppBar refresh button).
     */
    fun refresh() {
        if (localUi.value.isRefreshing || localUi.value.isSwitchingLanguage) return
        hasAttemptedInitialLoad = true
        val currentState = uiState.value
        val keepLang = currentState.activeLanguageState
            .takeIf { it == SyllabusLanguageState.HEBREW || it == SyllabusLanguageState.ENGLISH }
        viewModelScope.launch {
            executeRefresh(
                preferredLanguageState = keepLang,
                forceRediscoverLink = true,
                isLanguageSwitch = false,
            )
        }
    }

    fun selectLanguage(languageState: Int) {
        if (languageState != SyllabusLanguageState.HEBREW && languageState != SyllabusLanguageState.ENGLISH) return
        if (uiState.value.activeLanguageState == languageState && uiState.value.syllabus != null) return
        if (localUi.value.isRefreshing || localUi.value.isSwitchingLanguage) return

        viewModelScope.launch {
            val switchedFromCache = repository.selectCachedSyllabusLanguage(courseId, languageState)
            if (switchedFromCache) {
                localUi.update { it.copy(errorMessage = null) }
                return@launch
            }
            executeRefresh(
                preferredLanguageState = languageState,
                forceRediscoverLink = false,
                isLanguageSwitch = true,
            )
        }
    }

    fun selectStaffGroup(groupValue: String) {
        localUi.update { it.copy(selectedStaffGroup = groupValue) }
    }

    fun showSnackbar(message: String) {
        localUi.update { it.copy(snackbarMessage = message) }
    }

    fun consumeSnackbar() {
        localUi.update { it.copy(snackbarMessage = null) }
    }

    fun dismissError() {
        localUi.update { it.copy(errorMessage = null) }
    }

    private suspend fun executeRefresh(
        preferredLanguageState: Int?,
        forceRediscoverLink: Boolean,
        isLanguageSwitch: Boolean,
    ) {
        localUi.update {
            it.copy(
                isRefreshing = !isLanguageSwitch,
                isSwitchingLanguage = isLanguageSwitch,
                errorMessage = null,
            )
        }
        val result = repository.refreshCourseSyllabus(
            courseId = courseId,
            preferredLanguageState = preferredLanguageState,
            forceRediscoverLink = forceRediscoverLink,
        )
        result.fold(
            onSuccess = { outcome ->
                localUi.update {
                    it.copy(
                        isRefreshing = false,
                        isSwitchingLanguage = false,
                        errorMessage = null,
                        snackbarMessage = outcome.fallbackNotice ?: it.snackbarMessage,
                    )
                }
            },
            onFailure = { err ->
                val hasCache = uiState.value.syllabus != null || uiState.value.isNotPublished
                localUi.update {
                    it.copy(
                        isRefreshing = false,
                        isSwitchingLanguage = false,
                        errorMessage = AppErrorMapper.message(
                            throwable = err,
                            fallback = "Couldn't load the course syllabus. Please try again.",
                            hasCachedData = hasCache,
                        ),
                    )
                }
            },
        )
    }

    class Factory(
        private val courseId: Long,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CourseSyllabusViewModel(
                courseId = courseId,
                repository = repository,
            ) as T
        }
    }
}
