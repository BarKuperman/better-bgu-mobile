package com.betterbgu.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.bgu4u.BguCampus
import com.betterbgu.app.core.database.ApiErrorLogEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.exams.GezerRepository
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.network.RoomApiErrorLogger
import com.betterbgu.app.core.notifications.AnnouncementNotificationScheduler
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.SignOutCoordinator
import com.betterbgu.app.core.settings.AcademicYearFormat
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.AppAccentColor
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.ExportFolderMode
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.core.settings.ThemeMode
import com.betterbgu.app.core.storage.AppStorageManager
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val username: String? = null,
    val hasGezerId: Boolean = false,
    val isSigningOut: Boolean = false,
    val isUpdatingPassword: Boolean = false,
    val updatePasswordError: String? = null,
    val passwordUpdateSuccessCount: Int = 0,
    val isUpdatingGezerId: Boolean = false,
    val updateGezerIdError: String? = null,
    val gezerIdUpdateSuccessCount: Int = 0,
    val apiErrorLogs: List<ApiErrorLogEntity> = emptyList(),
    val totalOfflineBytes: Long = 0L,
    val totalVideoBytes: Long = 0L,
    val totalFileBytes: Long = 0L,
    val totalCacheBytes: Long = 0L,
    val activeDownloadCount: Int = 0,
    val snackbarEvent: AppSnackbarEvent? = null,
) {
    val apiErrorCount: Int get() = apiErrorLogs.size
    val grandTotalStorageBytes: Long get() = totalOfflineBytes + totalCacheBytes
}

private data class SettingsOfflineSummary(
    val totalOfflineBytes: Long = 0L,
    val totalVideoBytes: Long = 0L,
    val totalFileBytes: Long = 0L,
    val totalCacheBytes: Long = 0L,
    val activeDownloadCount: Int = 0,
)

private data class PasswordUpdateState(
    val isUpdating: Boolean = false,
    val error: String? = null,
    val successCount: Int = 0,
)

private data class GezerIdUpdateState(
    val isUpdating: Boolean = false,
    val error: String? = null,
    val successCount: Int = 0,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val credentialStore: CredentialProvider,
    private val authManager: MoodleAuthManager,
    private val gezerRepository: GezerRepository,
    private val repository: MoodleRepository,
    private val apiErrorLogger: RoomApiErrorLogger,
    private val notificationScheduler: AnnouncementNotificationScheduler,
    private val assignmentReminderScheduler: AssignmentReminderScheduler,
    private val downloadCoordinator: DownloadCoordinator,
    private val storageManager: AppStorageManager,
    private val signOutCoordinator: SignOutCoordinator,
) : ViewModel() {

    private val username = MutableStateFlow<String?>(null)
    private val passwordUpdateState = MutableStateFlow(PasswordUpdateState())
    private val gezerIdUpdateState = MutableStateFlow(GezerIdUpdateState())
    private val snackbarEvent = MutableStateFlow<AppSnackbarEvent?>(null)

    private val offlineSummaryFlow = combine(
        downloadCoordinator.observeAllDownloads(),
        repository.observeDownloadedCourseFiles(),
    ) { downloads, files ->
        val overview = storageManager.measureOverview(
            courses = emptyList(),
            downloads = downloads,
            downloadedFiles = files,
            watchedLectureIds = emptySet(),
        )
        val activeCount = downloads.count {
            it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.PAUSED
        }
        SettingsOfflineSummary(
            totalOfflineBytes = overview.totalOfflineBytes,
            totalVideoBytes = overview.totalVideoBytes,
            totalFileBytes = overview.totalFileBytes,
            totalCacheBytes = overview.totalCacheBytes,
            activeDownloadCount = activeCount,
        )
    }

    private val baseUiStateFlow = combine(
        settingsRepository.settingsFlow,
        username,
        signOutCoordinator.isSigningOut,
        apiErrorLogger.observeLogs(),
        offlineSummaryFlow,
    ) { settings, user, signingOut, logs, offlineSummary ->
        SettingsUiState(
            settings = settings,
            username = user,
            isSigningOut = signingOut,
            apiErrorLogs = logs,
            totalOfflineBytes = offlineSummary.totalOfflineBytes,
            totalVideoBytes = offlineSummary.totalVideoBytes,
            totalFileBytes = offlineSummary.totalFileBytes,
            totalCacheBytes = offlineSummary.totalCacheBytes,
            activeDownloadCount = offlineSummary.activeDownloadCount,
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseUiStateFlow,
        credentialStore.hasGezerIdFlow,
        passwordUpdateState,
        gezerIdUpdateState,
        snackbarEvent,
    ) { base, hasGezerId, pwState, idState, snackbar ->
        base.copy(
            hasGezerId = hasGezerId,
            isUpdatingPassword = pwState.isUpdating,
            updatePasswordError = pwState.error,
            passwordUpdateSuccessCount = pwState.successCount,
            isUpdatingGezerId = idState.isUpdating,
            updateGezerIdError = idState.error,
            gezerIdUpdateSuccessCount = idState.successCount,
            snackbarEvent = snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    init {
        viewModelScope.launch {
            username.value = credentialStore.getUsername()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setAmoledDark(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAmoledDark(enabled) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setAccentColor(color: AppAccentColor) {
        viewModelScope.launch { settingsRepository.setAccentColor(color) }
    }

    fun setAcademicYearFormat(format: AcademicYearFormat) {
        viewModelScope.launch { settingsRepository.setAcademicYearFormat(format) }
    }

    fun setDefaultCourseFilter(filter: CourseClassification) {
        viewModelScope.launch { settingsRepository.setDefaultCourseFilter(filter) }
    }

    fun setShowContinueWatching(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowContinueWatching(enabled) }
    }

    fun setDefaultSpeed(speed: Float) {
        viewModelScope.launch { settingsRepository.setDefaultPlaybackSpeed(speed) }
    }

    fun setCaptionsDefault(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setCaptionsDefault(enabled) }
    }

    fun setHideSpeakerNames(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHideSpeakerNames(enabled) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setWifiOnlyDownloads(enabled) }
    }

    fun setExportFolderMode(mode: ExportFolderMode) {
        viewModelScope.launch { settingsRepository.setExportFolderMode(mode) }
    }

    fun setBguCampusOverride(campus: BguCampus?) {
        viewModelScope.launch { settingsRepository.setSelectedHistoricalCampus(campus) }
    }

    fun setAnnouncementNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAnnouncementNotificationsEnabled(enabled)
            val current = settingsRepository.currentSettings()
            notificationScheduler.syncAnnouncementsSchedule(
                enabled = enabled,
                intervalMinutes = current.announcementCheckIntervalMinutes,
            )
        }
    }

    fun setAnnouncementCheckIntervalMinutes(minutes: Long) {
        viewModelScope.launch {
            settingsRepository.setAnnouncementCheckIntervalMinutes(minutes)
            val current = settingsRepository.currentSettings()
            if (current.announcementNotificationsEnabled) {
                notificationScheduler.syncAnnouncementsSchedule(
                    enabled = true,
                    intervalMinutes = current.announcementCheckIntervalMinutes,
                )
            }
        }
    }

    val announcementAnalysis = settingsRepository.analysis

    fun resetAnnouncementAnalysis() {
        viewModelScope.launch { settingsRepository.resetAnalysis() }
    }

    val announcementCourses = repository.observeCourses(CourseClassification.ALL)

    suspend fun refreshAnnouncementCourses() = repository.refreshCourses(CourseClassification.ALL)

    fun saveSelectedCourses(ids: Set<Long>) {
        viewModelScope.launch { settingsRepository.saveSelectedCourses(ids) }
    }

    fun setAnnouncementNotificationScope(scope: AnnouncementNotificationScope) {
        viewModelScope.launch { settingsRepository.setAnnouncementNotificationScope(scope) }
    }

    fun setForumNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setForumNotificationsEnabled(enabled)
            val current = settingsRepository.currentSettings()
            val shouldRun = enabled && repository.hasWatchedForumsOrThreads()
            notificationScheduler.syncForumsSchedule(
                enabled = shouldRun,
                intervalMinutes = current.forumCheckIntervalMinutes,
            )
        }
    }

    fun setForumCheckIntervalMinutes(minutes: Long) {
        viewModelScope.launch {
            settingsRepository.setForumCheckIntervalMinutes(minutes)
            val current = settingsRepository.currentSettings()
            if (current.forumNotificationsEnabled && repository.hasWatchedForumsOrThreads()) {
                notificationScheduler.syncForumsSchedule(
                    enabled = true,
                    intervalMinutes = current.forumCheckIntervalMinutes,
                )
            }
        }
    }

    fun setGradeNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setGradeNotificationsEnabled(enabled)
            val current = settingsRepository.currentSettings()
            notificationScheduler.syncGradesSchedule(
                enabled = enabled,
                intervalMinutes = current.gradeCheckIntervalMinutes,
            )
        }
    }

    fun setGradeCheckIntervalMinutes(minutes: Long) {
        viewModelScope.launch {
            settingsRepository.setGradeCheckIntervalMinutes(minutes)
            val current = settingsRepository.currentSettings()
            if (current.gradeNotificationsEnabled) {
                notificationScheduler.syncGradesSchedule(
                    enabled = true,
                    intervalMinutes = current.gradeCheckIntervalMinutes,
                )
            }
        }
    }

    fun setGradeNotificationScope(scope: AnnouncementNotificationScope) {
        viewModelScope.launch { settingsRepository.setGradeNotificationScope(scope) }
    }

    fun setQuietHoursEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setQuietHoursEnabled(enabled) }
    }

    fun setAssignmentRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAssignmentRemindersEnabled(enabled)
            assignmentReminderScheduler.updateSchedule(enabled)
        }
    }

    fun setAssignmentReminderHoursBefore(hours: Int) {
        viewModelScope.launch {
            settingsRepository.setAssignmentReminderHoursBefore(hours)
            if (settingsRepository.currentSettings().assignmentRemindersEnabled) {
                assignmentReminderScheduler.triggerLocalCheckNow()
            }
        }
    }

    fun clearApiErrorLogs() {
        viewModelScope.launch { apiErrorLogger.clearAll() }
    }

    fun consumeSnackbarEvent() {
        snackbarEvent.value = null
    }

    fun clearUpdatePasswordError() {
        passwordUpdateState.update { it.copy(error = null) }
    }

    fun updatePassword(newPassword: String) {
        if (passwordUpdateState.value.isUpdating || signOutCoordinator.isSigningOut.value) return
        if (newPassword.isBlank()) {
            passwordUpdateState.update { it.copy(error = "Please enter your new BGU password.") }
            return
        }
        viewModelScope.launch {
            passwordUpdateState.update { it.copy(isUpdating = true, error = null) }
            val result = authManager.updatePassword(newPassword)
            result.fold(
                onSuccess = {
                    passwordUpdateState.update {
                        it.copy(
                            isUpdating = false,
                            error = null,
                            successCount = it.successCount + 1,
                        )
                    }
                    snackbarEvent.value = AppSnackbarEvent(message = "BGU password updated")
                },
                onFailure = { error ->
                    passwordUpdateState.update {
                        it.copy(
                            isUpdating = false,
                            error = AppErrorMapper.message(
                                throwable = error,
                                fallback = "Could not verify your new password with BGU Moodle.",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun clearUpdateGezerIdError() {
        gezerIdUpdateState.update { it.copy(error = null) }
    }

    fun updateGezerId(idNumber: String) {
        if (gezerIdUpdateState.value.isUpdating || signOutCoordinator.isSigningOut.value) return
        val trimmed = idNumber.trim()
        if (trimmed.isEmpty()) {
            gezerIdUpdateState.update { it.copy(error = "Please enter your ID or passport number.") }
            return
        }
        viewModelScope.launch {
            gezerIdUpdateState.update { it.copy(isUpdating = true, error = null) }
            val result = gezerRepository.connectWithIdAndSync(candidateId = trimmed, includeHistory = true)
            result.fold(
                onSuccess = {
                    gezerIdUpdateState.update {
                        it.copy(
                            isUpdating = false,
                            error = null,
                            successCount = it.successCount + 1,
                        )
                    }
                    snackbarEvent.value = AppSnackbarEvent(message = "ID verified & saved")
                },
                onFailure = { error ->
                    gezerIdUpdateState.update {
                        it.copy(
                            isUpdating = false,
                            error = AppErrorMapper.message(
                                throwable = error,
                                fallback = "Could not verify your ID with Gezer.",
                                source = ErrorSource.GEZER,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun clearGezerIdAndExams() {
        if (gezerIdUpdateState.value.isUpdating || signOutCoordinator.isSigningOut.value) return
        viewModelScope.launch {
            runCatching { gezerRepository.clearGezerIdAndLocalExams() }
                .onSuccess {
                    snackbarEvent.value = AppSnackbarEvent(message = "ID and cached exams cleared")
                }
                .onFailure { error ->
                    snackbarEvent.value = AppSnackbarEvent(
                        message = AppErrorMapper.message(
                            throwable = error,
                            fallback = "Could not clear cached exam data.",
                            source = ErrorSource.GEZER,
                        ),
                    )
                }
        }
    }

    fun signOut() {
        if (signOutCoordinator.isSigningOut.value ||
            passwordUpdateState.value.isUpdating ||
            gezerIdUpdateState.value.isUpdating
        ) return
        viewModelScope.launch {
            val result = signOutCoordinator.signOut()
            result.onFailure { error ->
                snackbarEvent.value = AppSnackbarEvent(
                    message = AppErrorMapper.message(
                        throwable = error,
                        fallback = "Could not finish clearing offline data. Please try again.",
                        source = ErrorSource.GENERIC,
                    ),
                )
            }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val credentialStore: CredentialProvider,
        private val authManager: MoodleAuthManager,
        private val gezerRepository: GezerRepository,
        private val repository: MoodleRepository,
        private val apiErrorLogger: RoomApiErrorLogger,
        private val notificationScheduler: AnnouncementNotificationScheduler,
        private val assignmentReminderScheduler: AssignmentReminderScheduler,
        private val downloadCoordinator: DownloadCoordinator,
        private val storageManager: AppStorageManager,
        private val signOutCoordinator: SignOutCoordinator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                settingsRepository = settingsRepository,
                credentialStore = credentialStore,
                authManager = authManager,
                gezerRepository = gezerRepository,
                repository = repository,
                apiErrorLogger = apiErrorLogger,
                notificationScheduler = notificationScheduler,
                assignmentReminderScheduler = assignmentReminderScheduler,
                downloadCoordinator = downloadCoordinator,
                storageManager = storageManager,
                signOutCoordinator = signOutCoordinator,
            ) as T
        }
    }
}
