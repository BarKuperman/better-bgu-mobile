package com.betterbgu.app.core.security

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Single source of truth for app-level authentication routing.
 */
sealed interface AuthSessionState {
    /** Initial state while persisted credential status is being read on startup. */
    data object Loading : AuthSessionState

    /**
     * Authorized to render the signed-in UI.
     * [sessionGeneration] increments on every fresh authenticated session so UI containers
     * and ViewModelStores are cleanly isolated across account switches or re-logins.
     */
    data class Authenticated(
        val sessionGeneration: Long,
    ) : AuthSessionState

    /**
     * Signed out or session invalidated. Stays on the login screen across configuration
     * changes and recompositions until a fresh sign-in succeeds.
     *
     * [loginSessionId] increments whenever the app enters an unauthenticated state from
     * loading or an authenticated session so login form state is recreated fresh.
     */
    data class Unauthenticated(
        val loginSessionId: Long,
        val expiredMessage: String? = null,
    ) : AuthSessionState
}

/**
 * Application-scoped state machine coordinating [AuthSessionState] from:
 * - Persisted credential presence (`hasCredentialsFlow`)
 * - Fresh login completions (`loginSucceededFlow`)
 * - Session invalidations (`sessionInvalidatedFlow`)
 * - Explicit sign-out (`onSignedOut`)
 *
 * Invariants:
 * - Only initial startup with valid persisted credentials or an explicit fresh sign-in can
 *   transition into [AuthSessionState.Authenticated].
 * - Once invalidated, [requiresFreshSignIn] keeps the user on [AuthSessionState.Unauthenticated]
 *   even if `hasCredentialsFlow` still emits `true`, until a fresh sign-in succeeds.
 * - No UI-retained success flag can authorize navigation.
 */
class AuthSessionController(
    appScope: CoroutineScope,
    hasCredentialsFlow: Flow<Boolean>,
    loginSucceededFlow: Flow<Unit>,
    sessionInvalidatedFlow: Flow<String>,
) {
    private val stateLock = Any()
    private var nextSessionGeneration: Long = 0L
    private var nextLoginSessionId: Long = 0L
    private var requiresFreshSignIn: Boolean = false

    private val _sessionState = MutableStateFlow<AuthSessionState>(AuthSessionState.Loading)
    val sessionState: StateFlow<AuthSessionState> = _sessionState.asStateFlow()

    init {
        appScope.launch {
            hasCredentialsFlow.collect { hasCredentials ->
                onCredentialsPresenceChanged(hasCredentials)
            }
        }
        appScope.launch {
            loginSucceededFlow.collect {
                onSignInSucceeded()
            }
        }
        appScope.launch {
            sessionInvalidatedFlow.collect { reason ->
                onSessionInvalidated(reason)
            }
        }
    }

    fun onSignInSucceeded() {
        synchronized(stateLock) {
            requiresFreshSignIn = false
            val current = _sessionState.value
            if (current !is AuthSessionState.Authenticated) {
                nextSessionGeneration += 1L
                _sessionState.value = AuthSessionState.Authenticated(
                    sessionGeneration = nextSessionGeneration,
                )
            }
        }
    }

    fun onSignedOut() {
        synchronized(stateLock) {
            requiresFreshSignIn = false
            val current = _sessionState.value
            if (current !is AuthSessionState.Unauthenticated || current.expiredMessage != null) {
                nextLoginSessionId += 1L
                _sessionState.value = AuthSessionState.Unauthenticated(
                    loginSessionId = nextLoginSessionId,
                    expiredMessage = null,
                )
            }
        }
    }

    fun onSessionInvalidated(reason: String) {
        synchronized(stateLock) {
            requiresFreshSignIn = true
            val normalizedReason = reason.trim().ifBlank { "Your BGU Moodle session expired. Please sign in again." }
            val current = _sessionState.value
            when (current) {
                is AuthSessionState.Unauthenticated -> {
                    _sessionState.value = current.copy(expiredMessage = normalizedReason)
                }
                AuthSessionState.Loading,
                is AuthSessionState.Authenticated,
                -> {
                    nextLoginSessionId += 1L
                    _sessionState.value = AuthSessionState.Unauthenticated(
                        loginSessionId = nextLoginSessionId,
                        expiredMessage = normalizedReason,
                    )
                }
            }
        }
    }

    private fun onCredentialsPresenceChanged(hasCredentials: Boolean) {
        synchronized(stateLock) {
            val current = _sessionState.value
            if (!hasCredentials) {
                when (current) {
                    is AuthSessionState.Unauthenticated -> {
                        // Already on LoginScreen; keep existing loginSessionId and any expiredMessage.
                    }
                    AuthSessionState.Loading,
                    is AuthSessionState.Authenticated,
                    -> {
                        nextLoginSessionId += 1L
                        _sessionState.value = AuthSessionState.Unauthenticated(
                            loginSessionId = nextLoginSessionId,
                            expiredMessage = null,
                        )
                    }
                }
                return
            }

            // Persisted credentials exist: only cold startup (Loading) without an active
            // session invalidation may enter Authenticated without a fresh login event.
            if (current is AuthSessionState.Loading && !requiresFreshSignIn) {
                nextSessionGeneration += 1L
                _sessionState.value = AuthSessionState.Authenticated(
                    sessionGeneration = nextSessionGeneration,
                )
            }
        }
    }
}
