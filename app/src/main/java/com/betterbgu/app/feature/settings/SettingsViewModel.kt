package com.betterbgu.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.database.ApiErrorLogEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.RoomApiErrorLogger
import com.betterbgu.app.core.notifications.AnnouncementNotificationScheduler
import com.betterbgu.app.core.notifications.AssignmentReminderScheduler
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialStore
import com.betterbgu.app.core.security.SignOutCoordinator
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.AppAccentColor
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.core.settings.ThemeMode
import com.betterbgu.app.core.storage.AppStorageManager
import com.betterbgu.app.ui.theme.AppSnackbarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val username: String? = null,
    val isSigningOut: Boolean = false,
    val apiErrorLogs: List<ApiErrorLogEntity> = emptyList(),
    val totalOfflineBytes: Long = 0L,
    val activeDownloadCount: Int = 0,
    val snackbarEvent: AppSnackbarEvent? = null,
) {
    val apiErrorCount: Int get() = apiErrorLogs.size
}

private data class SettingsOfflineSummary(
    val totalOfflineBytes: Long = 0L,
    val activeDownloadCount: Int = 0,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val credentialStore: CredentialStore,
    private val repository: MoodleRepository,
    private val apiErrorLogger: RoomApiErrorLogger,
    private val notificationScheduler: AnnouncementNotificationScheduler,
    private val assignmentReminderScheduler: AssignmentReminderScheduler,
    private val downloadCoordinator: DownloadCoordinator,
    private val storageManager: AppStorageManager,
    private val signOutCoordinator: SignOutCoordinator,
) : ViewModel() {

    private val username = MutableStateFlow<String?>(null)
    private val snackbarEvent = MutableStateFlow<AppSnackbarEvent?>(null)

    private val offlineSummaryFlow = combine(
        downloadCoordinator.observeAllDownloads(),
        repository.observeDownloadedCourseFiles(),
    ) { downloads, files ->
        val totalBytes = storageManager.measureOverview(
            courses = emptyList(),
            downloads = downloads,
            downloadedFiles = files,
            watchedLectureIds = emptySet(),
        ).totalOfflineBytes
        val activeCount = downloads.count {
            it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.PAUSED
        }
        SettingsOfflineSummary(
            totalOfflineBytes = totalBytes,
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
            activeDownloadCount = offlineSummary.activeDownloadCount,
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseUiStateFlow,
        snackbarEvent,
    ) { base, snackbar ->
        base.copy(snackbarEvent = snackbar)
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

    fun setWifiOnlyDownloads(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setWifiOnlyDownloads(enabled) }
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

    fun signOut() {
        if (signOutCoordinator.isSigningOut.value) return
        viewModelScope.launch {
            val result = signOutCoordinator.signOut()
            result.onFailure { error ->
                snackbarEvent.value = AppSnackbarEvent(
                    message = error.message?.takeIf { it.isNotBlank() }
                        ?: "Could not finish clearing offline data. Please try again.",
                )
            }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val credentialStore: CredentialStore,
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
