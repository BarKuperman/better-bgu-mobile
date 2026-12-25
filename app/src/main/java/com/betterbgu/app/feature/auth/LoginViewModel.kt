package com.betterbgu.app.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.security.AccountSwitchRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val previousAccountUsername: String? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
) {
    val willClearPreviousAccountData: Boolean
        get() = AccountSwitchRules.requiresLocalDataCleanup(
            previousOwnerUsername = previousAccountUsername,
            incomingUsername = username,
        )
}

class LoginViewModel(
    private val authManager: MoodleAuthManager,
    private val prefillPreviousUsername: Boolean = false,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val previousOwner = authManager.getLastAuthenticatedUsername()?.trim()?.takeIf { it.isNotEmpty() }
            if (previousOwner != null) {
                _uiState.update { state ->
                    val prefilledUsername = if (prefillPreviousUsername && state.username.isEmpty()) {
                        previousOwner
                    } else {
                        state.username
                    }
                    state.copy(
                        username = prefilledUsername,
                        previousAccountUsername = previousOwner,
                    )
                }
            }
        }
    }

    fun onUsernameChange(value: String) {
        _uiState.update { it.copy(username = value, errorMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    fun submitLogin() {
        val state = _uiState.value
        val username = state.username.trim()
        val password = state.password
        if (username.isEmpty() || password.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Please enter both your BGU username and password.") }
            return
        }
        if (state.isLoading) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authManager.login(username = username, password = password, saveCredentials = true)
            result.fold(
                onSuccess = {
                    // Immediately clear transient credentials; navigation is driven solely by AuthSessionController.
                    _uiState.value = LoginUiState()
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = AppErrorMapper.message(
                                throwable = error,
                                fallback = "Unable to sign in to BGU Moodle. Please try again.",
                            ),
                        )
                    }
                },
            )
        }
    }

    override fun onCleared() {
        _uiState.value = LoginUiState()
        super.onCleared()
    }

    class Factory(
        private val authManager: MoodleAuthManager,
        private val prefillPreviousUsername: Boolean = false,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LoginViewModel(
                authManager = authManager,
                prefillPreviousUsername = prefillPreviousUsername,
            ) as T
        }
    }
}
