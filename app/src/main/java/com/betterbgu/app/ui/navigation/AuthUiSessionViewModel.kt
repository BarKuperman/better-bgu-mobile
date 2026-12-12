package com.betterbgu.app.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.betterbgu.app.core.security.AuthSessionState

/**
 * Activity-scoped holder owning isolated [ViewModelStore] instances per login session
 * and per authenticated session generation.
 *
 * - Survives configuration changes (rotation) while staying on the same session ID.
 * - Immediately disposes the login [ViewModelStore] (invoking `LoginViewModel.onCleared()`)
 *   once authentication succeeds or a new login session begins.
 * - Immediately disposes the authenticated [ViewModelStore] (including `NavControllerViewModel`
 *   and all signed-in screen ViewModels) when returning to [AuthSessionState.Unauthenticated]
 *   so previous-account UI state can never leak or flash.
 */
internal class AuthUiSessionViewModel : ViewModel() {
    private var activeLoginSessionId: Long = -1L
    private var loginOwner: ScopedViewModelStoreOwner? = null

    private var activeAuthGeneration: Long = -1L
    private var authOwner: ScopedViewModelStoreOwner? = null

    fun loginStoreOwner(loginSessionId: Long): ViewModelStoreOwner {
        val existing = loginOwner
        if (existing != null && activeLoginSessionId == loginSessionId) {
            return existing
        }
        existing?.clear()
        val fresh = ScopedViewModelStoreOwner()
        activeLoginSessionId = loginSessionId
        loginOwner = fresh
        return fresh
    }

    fun authenticatedStoreOwner(sessionGeneration: Long): ViewModelStoreOwner {
        val existing = authOwner
        if (existing != null && activeAuthGeneration == sessionGeneration) {
            return existing
        }
        existing?.clear()
        val fresh = ScopedViewModelStoreOwner()
        activeAuthGeneration = sessionGeneration
        authOwner = fresh
        return fresh
    }

    /**
     * Disposes whichever store is no longer active after [state] commits in composition.
     */
    fun onAuthStateCommitted(state: AuthSessionState) {
        when (state) {
            AuthSessionState.Loading -> Unit
            is AuthSessionState.Authenticated -> {
                clearLoginStore()
            }
            is AuthSessionState.Unauthenticated -> {
                clearAuthenticatedStore()
            }
        }
    }

    fun clearLoginStore() {
        loginOwner?.clear()
        loginOwner = null
        activeLoginSessionId = -1L
    }

    fun clearAuthenticatedStore() {
        authOwner?.clear()
        authOwner = null
        activeAuthGeneration = -1L
    }

    override fun onCleared() {
        clearLoginStore()
        clearAuthenticatedStore()
    }
}

private class ScopedViewModelStoreOwner : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()

    fun clear() {
        viewModelStore.clear()
    }
}
