package com.betterbgu.app.core.security

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthSessionControllerTest {

    @Test
    fun `start signed out, log in, sign out without restarting stays signed out with new loginSessionId`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val hasCredentials = MutableStateFlow(false)
        val loginSucceeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val sessionInvalidated = MutableSharedFlow<String>(extraBufferCapacity = 1)

        val controller = AuthSessionController(
            appScope = appScope,
            hasCredentialsFlow = hasCredentials,
            loginSucceededFlow = loginSucceeded,
            sessionInvalidatedFlow = sessionInvalidated,
        )

        assertEquals(AuthSessionState.Loading, controller.sessionState.value)
        advanceUntilIdle()

        val initialUnauth = controller.sessionState.value as AuthSessionState.Unauthenticated
        assertEquals(1L, initialUnauth.loginSessionId)
        assertNull(initialUnauth.expiredMessage)

        // Fresh login saves credentials and emits loginSucceeded.
        hasCredentials.value = true
        loginSucceeded.tryEmit(Unit)
        advanceUntilIdle()

        val authed = controller.sessionState.value as AuthSessionState.Authenticated
        assertEquals(1L, authed.sessionGeneration)

        // Sign out clears credentials and calls onSignedOut.
        hasCredentials.value = false
        controller.onSignedOut()
        advanceUntilIdle()

        val afterLogout = controller.sessionState.value as AuthSessionState.Unauthenticated
        assertEquals(2L, afterLogout.loginSessionId)
        assertNull(afterLogout.expiredMessage)

        // Re-emitting hasCredentials=false or re-observing stays on Unauthenticated(2).
        hasCredentials.emit(false)
        advanceUntilIdle()
        assertEquals(afterLogout, controller.sessionState.value)
    }

    @Test
    fun `session invalidation keeps user on login screen even if credentials still emit true until fresh login succeeds`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val hasCredentials = MutableStateFlow(true)
        val loginSucceeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val sessionInvalidated = MutableSharedFlow<String>(extraBufferCapacity = 1)

        val controller = AuthSessionController(
            appScope = appScope,
            hasCredentialsFlow = hasCredentials,
            loginSucceededFlow = loginSucceeded,
            sessionInvalidatedFlow = sessionInvalidated,
        )

        // Cold start with saved credentials enters Authenticated(1).
        advanceUntilIdle()
        assertEquals(AuthSessionState.Authenticated(1L), controller.sessionState.value)

        // Simulated session invalidation without clearing credentials.
        sessionInvalidated.tryEmit("Invalid BGU credentials")
        advanceUntilIdle()

        val expired = controller.sessionState.value as AuthSessionState.Unauthenticated
        assertEquals(1L, expired.loginSessionId)
        assertEquals("Invalid BGU credentials", expired.expiredMessage)

        // Even if credentials flow re-emits true (e.g. DataStore re-read / Activity recreate),
        // expired session MUST remain on LoginScreen until a fresh sign-in succeeds.
        hasCredentials.emit(false)
        hasCredentials.emit(true)
        advanceUntilIdle()
        assertEquals(expired, controller.sessionState.value)

        // Fresh sign-in unlocks and advances sessionGeneration.
        loginSucceeded.tryEmit(Unit)
        advanceUntilIdle()
        assertEquals(AuthSessionState.Authenticated(2L), controller.sessionState.value)
    }

    @Test
    fun `credentials cleared before sessionInvalidated still preserves expired message on LoginScreen`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val hasCredentials = MutableStateFlow(true)
        val loginSucceeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val sessionInvalidated = MutableSharedFlow<String>(extraBufferCapacity = 1)

        val controller = AuthSessionController(
            appScope = appScope,
            hasCredentialsFlow = hasCredentials,
            loginSucceededFlow = loginSucceeded,
            sessionInvalidatedFlow = sessionInvalidated,
        )
        advanceUntilIdle()
        assertTrue(controller.sessionState.value is AuthSessionState.Authenticated)

        // CredentialStore.clear() emits false slightly before sessionInvalidated is collected.
        hasCredentials.value = false
        advanceUntilIdle()
        val afterClear = controller.sessionState.value as AuthSessionState.Unauthenticated
        assertEquals(1L, afterClear.loginSessionId)

        sessionInvalidated.tryEmit("Your password changed")
        advanceUntilIdle()
        val withMessage = controller.sessionState.value as AuthSessionState.Unauthenticated
        assertEquals(1L, withMessage.loginSessionId)
        assertEquals("Your password changed", withMessage.expiredMessage)
    }

    @Test
    fun `persisted credentials emitted after unauthenticated start do not bypass fresh login`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val hasCredentials = MutableStateFlow(false)
        val loginSucceeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val sessionInvalidated = MutableSharedFlow<String>(extraBufferCapacity = 1)

        val controller = AuthSessionController(
            appScope = appScope,
            hasCredentialsFlow = hasCredentials,
            loginSucceededFlow = loginSucceeded,
            sessionInvalidatedFlow = sessionInvalidated,
        )
        advanceUntilIdle()
        assertTrue(controller.sessionState.value is AuthSessionState.Unauthenticated)

        // Saving credentials alone without loginSucceeded does not prematurely authorize navigation.
        hasCredentials.value = true
        advanceUntilIdle()
        assertTrue(controller.sessionState.value is AuthSessionState.Unauthenticated)

        // Fresh login completion authorizes navigation.
        loginSucceeded.tryEmit(Unit)
        advanceUntilIdle()
        assertEquals(AuthSessionState.Authenticated(1L), controller.sessionState.value)
    }
}
