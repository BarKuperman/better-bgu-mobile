package com.betterbgu.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.repository.MoodleRepository
import com.betterbgu.app.core.security.CredentialStore
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.SettingsRepository
import com.betterbgu.app.core.settings.ThemeMode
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
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val credentialStore: CredentialStore,
    private val authManager: MoodleAuthManager,
    private val repository: MoodleRepository,
) : ViewModel() {

    private val username = MutableStateFlow<String?>(null)
    private val isSigningOut = MutableStateFlow(false)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settingsFlow,
        username,
        isSigningOut,
    ) { settings, user, signingOut ->
        SettingsUiState(
            settings = settings,
            username = user,
            isSigningOut = signingOut,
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

    fun setDefaultCourseFilter(filter: com.betterbgu.app.core.network.CourseClassification) {
        viewModelScope.launch { settingsRepository.setDefaultCourseFilter(filter) }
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

    fun signOut(onSignedOut: () -> Unit) {
        if (isSigningOut.value) return
        viewModelScope.launch {
            isSigningOut.value = true
            authManager.logout()
            repository.clearAllUserData()
            isSigningOut.value = false
            onSignedOut()
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val credentialStore: CredentialStore,
        private val authManager: MoodleAuthManager,
        private val repository: MoodleRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(settingsRepository, credentialStore, authManager, repository) as T
        }
    }
}
