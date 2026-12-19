package com.betterbgu.app.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.network.MoodleHttpClient
import com.betterbgu.app.core.security.AuthSessionController
import com.betterbgu.app.core.security.AuthSessionState
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import com.betterbgu.app.ui.navigation.AuthUiSessionViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private lateinit var server: MockWebServer
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private class InMemoryCredentials : CredentialProvider {
        private var creds: StoredCredentials? = null
        private var lastUsername: String? = null
        private val flow = MutableStateFlow(false)
        override val hasCredentialsFlow: Flow<Boolean> = flow

        override suspend fun saveCredentials(username: String, password: String) {
            creds = StoredCredentials(username, password)
            lastUsername = username
            flow.value = true
        }

        override suspend fun getCredentials(): StoredCredentials? = creds
        override suspend fun getUsername(): String? = creds?.username
        override suspend fun getLastAuthenticatedUsername(): String? = lastUsername ?: creds?.username
        override suspend fun hasCredentials(): Boolean = creds != null

        override suspend fun clearCredentialsForReauth() {
            creds = null
            flow.value = false
        }

        override suspend fun clear() {
            creds = null
            lastUsername = null
            flow.value = false
        }
    }

    class TrackedAuthenticatedViewModel : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    @Test
    fun `login clears transient input, disposes LoginViewModel, and sign-out creates a fresh empty form without replay`() =
        runTest(mainDispatcher) {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return when {
                        request.method == "GET" && request.path == "/moodle/login/index.php" -> {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Set-Cookie", "MoodleSession=S1; Path=/")
                                .setBody("""<input type="hidden" name="logintoken" value="TOK1">""")
                        }
                        request.method == "POST" && request.path == "/moodle/login/index.php" -> {
                            MockResponse()
                                .setResponseCode(303)
                                .addHeader("Location", "/moodle/my/")
                        }
                        request.method == "GET" && request.path == "/moodle/my/" -> {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody(
                                    """<script>M.cfg={"sesskey":"SK_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_1">Out</a>""",
                                )
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val creds = InMemoryCredentials()
            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val authManager = MoodleAuthManager(
                httpClient = httpClient,
                cookieJar = cookieJar,
                credentialProvider = creds,
                baseUrl = server.url("/moodle").toString(),
            )
            val appScope = CoroutineScope(SupervisorJob() + mainDispatcher)
            val sessionController = AuthSessionController(
                appScope = appScope,
                hasCredentialsFlow = creds.hasCredentialsFlow,
                loginSucceededFlow = authManager.loginSucceeded,
                sessionInvalidatedFlow = authManager.sessionInvalidated,
            )
            val uiSessionHolder = AuthUiSessionViewModel()
            advanceUntilIdle()

            // 1. Start signed out on loginSessionId=1.
            val unauth1 = sessionController.sessionState.value as AuthSessionState.Unauthenticated
            val loginOwner1 = uiSessionHolder.loginStoreOwner(unauth1.loginSessionId)
            val loginVm1 = ViewModelProvider(loginOwner1, LoginViewModel.Factory(authManager))[LoginViewModel::class.java]

            loginVm1.onUsernameChange("student1")
            loginVm1.onPasswordChange("secret123")

            // Rotation on same loginSessionId keeps the same LoginViewModel and typed input.
            val loginOwner1AfterRotate = uiSessionHolder.loginStoreOwner(unauth1.loginSessionId)
            assertSame(loginOwner1, loginOwner1AfterRotate)
            assertEquals("student1", loginVm1.uiState.value.username)

            // 2. Submit login -> succeeds, clears transient input, and enters Authenticated(1).
            loginVm1.submitLogin()
            val deadline = System.currentTimeMillis() + 5_000L
            while (sessionController.sessionState.value !is AuthSessionState.Authenticated &&
                System.currentTimeMillis() < deadline
            ) {
                advanceUntilIdle()
                Thread.sleep(15)
            }
            advanceUntilIdle()

            val authed1 = sessionController.sessionState.value as AuthSessionState.Authenticated
            assertEquals(1L, authed1.sessionGeneration)
            assertEquals("", loginVm1.uiState.value.username)
            assertEquals("", loginVm1.uiState.value.password)
            assertFalse(loginVm1.uiState.value.isLoading)

            // Commit Authenticated(1) -> disposes loginStoreOwner(1) and creates authStoreOwner(1).
            uiSessionHolder.onAuthStateCommitted(authed1)
            val authOwner1 = uiSessionHolder.authenticatedStoreOwner(authed1.sessionGeneration)
            val signedInVm = ViewModelProvider(authOwner1)[TrackedAuthenticatedViewModel::class.java]
            assertFalse(signedInVm.cleared)

            // 3. Sign out without restarting Activity.
            authManager.logout()
            sessionController.onSignedOut()
            advanceUntilIdle()

            val unauth2 = sessionController.sessionState.value as AuthSessionState.Unauthenticated
            assertEquals(2L, unauth2.loginSessionId)

            // Commit Unauthenticated(2) -> disposes signed-in ViewModels and yields a fresh empty LoginViewModel.
            uiSessionHolder.onAuthStateCommitted(unauth2)
            assertTrue("Signed-in ViewModels must be disposed on sign-out", signedInVm.cleared)

            val loginOwner2 = uiSessionHolder.loginStoreOwner(unauth2.loginSessionId)
            assertNotSame(loginOwner1, loginOwner2)
            val loginVm2 = ViewModelProvider(loginOwner2, LoginViewModel.Factory(authManager))[LoginViewModel::class.java]
            assertNotSame(loginVm1, loginVm2)
            assertEquals("", loginVm2.uiState.value.username)
            assertEquals("", loginVm2.uiState.value.password)
            assertEquals(null, loginVm2.uiState.value.errorMessage)
            // Must remain Unauthenticated (no replayed login success!).
            assertEquals(unauth2, sessionController.sessionState.value)
        }

    @Test
    fun `failed login displays error and keeps session Unauthenticated`() = runTest(mainDispatcher) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.method == "GET" && request.path == "/moodle/login/index.php" -> {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""<input type="hidden" name="logintoken" value="TOK_BAD">""")
                    }
                    request.method == "POST" && request.path == "/moodle/login/index.php" -> {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""<div class="alert alert-danger">Invalid login, please try again</div>""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val creds = InMemoryCredentials()
        val cookieJar = MoodleCookieJar()
        val httpClient = MoodleHttpClient.create(cookieJar)
        val authManager = MoodleAuthManager(
            httpClient = httpClient,
            cookieJar = cookieJar,
            credentialProvider = creds,
            baseUrl = server.url("/moodle").toString(),
        )
        val appScope = CoroutineScope(SupervisorJob() + mainDispatcher)
        val sessionController = AuthSessionController(
            appScope = appScope,
            hasCredentialsFlow = creds.hasCredentialsFlow,
            loginSucceededFlow = authManager.loginSucceeded,
            sessionInvalidatedFlow = authManager.sessionInvalidated,
        )
        advanceUntilIdle()

        val loginVm = LoginViewModel(authManager)
        loginVm.onUsernameChange("student1")
        loginVm.onPasswordChange("wrongpass")
        loginVm.submitLogin()

        val deadline = System.currentTimeMillis() + 5_000L
        while (loginVm.uiState.value.errorMessage == null && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            Thread.sleep(15)
        }
        advanceUntilIdle()

        assertTrue(sessionController.sessionState.value is AuthSessionState.Unauthenticated)
        assertFalse(loginVm.uiState.value.isLoading)
        assertTrue(loginVm.uiState.value.errorMessage.orEmpty().contains("Invalid login"))
    }

    @Test
    fun `expired session pre-fills previous username and flags account switch only when username changes`() =
        runTest(mainDispatcher) {
            val creds = InMemoryCredentials()
            creds.saveCredentials("studentA", "oldpass")
            creds.clearCredentialsForReauth()

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val authManager = MoodleAuthManager(
                httpClient = httpClient,
                cookieJar = cookieJar,
                credentialProvider = creds,
                baseUrl = server.url("/moodle").toString(),
            )

            val loginVm = LoginViewModel(
                authManager = authManager,
                prefillPreviousUsername = true,
            )
            advanceUntilIdle()

            assertEquals("studentA", loginVm.uiState.value.username)
            assertEquals("studentA", loginVm.uiState.value.previousAccountUsername)
            assertFalse(loginVm.uiState.value.willClearPreviousAccountData)

            // Same username with different casing/whitespace -> no account-switch warning.
            loginVm.onUsernameChange("  STUDENTA ")
            assertFalse(loginVm.uiState.value.willClearPreviousAccountData)

            // Different username -> shows account-switch local-data warning.
            loginVm.onUsernameChange("studentB")
            assertTrue(loginVm.uiState.value.willClearPreviousAccountData)
        }
}
