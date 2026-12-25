package com.betterbgu.app.core.network

import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.security.AccountSwitchRules
import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class AuthenticationException(
    message: String,
    val isInvalidCredentials: Boolean = false,
) : IOException(message)

data class AuthSession(
    val sesskey: String,
    val username: String?,
)

sealed interface AuthCallOutcome<out T> {
    data class Success<T>(val value: T) : AuthCallOutcome<T>
    data object SessionExpired : AuthCallOutcome<Nothing>
}

/**
 * Manages BGU Moodle authentication, CSRF `sesskey`, and single-flight mutex-locked
 * silent re-login (max 1 retry) whenever `MoodleSession` expires or redirects to guest mode.
 */
class MoodleAuthManager(
    private val httpClient: OkHttpClient,
    private val cookieJar: MoodleCookieJar,
    private val credentialProvider: CredentialProvider,
    val baseUrl: String = MoodleHttpClient.BASE_URL,
    private val onClearTokenCache: () -> Unit = {},
    private val onAccountSwitchCleanup: (suspend () -> Unit)? = null,
) {
    private val reloginMutex = Mutex()
    private val sessionGeneration = AtomicLong(0L)

    @Volatile
    private var cachedSesskey: String? = null

    private val _sessionInvalidated = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val sessionInvalidated: SharedFlow<String> = _sessionInvalidated.asSharedFlow()

    private val _loginSucceeded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val loginSucceeded: SharedFlow<Unit> = _loginSucceeded.asSharedFlow()

    private val normalizedBaseUrl: String = baseUrl.trimEnd('/')

    suspend fun getLastAuthenticatedUsername(): String? =
        credentialProvider.getLastAuthenticatedUsername()

    suspend fun login(
        username: String,
        password: String,
        saveCredentials: Boolean = true,
    ): Result<AuthSession> = withContext(Dispatchers.IO) {
        reloginMutex.withLock {
            runCatchingCancellable {
                val trimmedUsername = username.trim()
                val (session, verifiedCookieJar) = performLoginWithIsolatedJarLocked(
                    username = trimmedUsername,
                    password = password,
                )
                if (saveCredentials) {
                    val previousOwner = credentialProvider.getLastAuthenticatedUsername()
                    val isAccountSwitch = AccountSwitchRules.requiresLocalDataCleanup(
                        previousOwnerUsername = previousOwner,
                        incomingUsername = trimmedUsername,
                    )
                    if (isAccountSwitch) {
                        onAccountSwitchCleanup?.invoke()
                        credentialProvider.clear()
                    } else {
                        credentialProvider.clearMobileToken()
                    }
                    onClearTokenCache()
                    cookieJar.replaceAllFrom(verifiedCookieJar)
                    credentialProvider.saveCredentials(trimmedUsername, password)
                    cachedSesskey = session.sesskey
                    sessionGeneration.incrementAndGet()
                    _loginSucceeded.tryEmit(Unit)
                } else {
                    onClearTokenCache()
                    cookieJar.replaceAllFrom(verifiedCookieJar)
                    cachedSesskey = session.sesskey
                    sessionGeneration.incrementAndGet()
                }
                session
            }
        }
    }

    /**
     * Verifies and updates the stored BGU password for the currently signed-in account without
     * wiping local Room data, offline downloads, watch progress, or tearing down the active session.
     *
     * Verification runs in an isolated temporary [MoodleCookieJar] so an incorrect password or
     * transient network error never disrupts the existing valid session.
     */
    suspend fun updatePassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        reloginMutex.withLock {
            runCatchingCancellable {
                if (newPassword.isBlank()) {
                    throw AuthenticationException(
                        message = "Please enter your new BGU password.",
                        isInvalidCredentials = true,
                    )
                }
                val username = (credentialProvider.getUsername()
                    ?: credentialProvider.getLastAuthenticatedUsername())
                    ?.trim()
                    .orEmpty()
                if (username.isEmpty()) {
                    throw AuthenticationException(
                        message = "No signed-in BGU account found.",
                        isInvalidCredentials = true,
                    )
                }
                val (session, verifiedCookieJar) = performLoginWithIsolatedJarLocked(
                    username = username,
                    password = newPassword,
                )
                cookieJar.replaceAllFrom(verifiedCookieJar)
                cachedSesskey = session.sesskey
                sessionGeneration.incrementAndGet()
                credentialProvider.clearMobileToken()
                onClearTokenCache()
                credentialProvider.saveCredentials(username, newPassword)
                Unit
            }
        }
    }

    /**
     * Invalidates the active session when an external path (such as Moodle Mobile REST
     * `/login/token.php` returning `invalidlogin`) rejects [failedPassword].
     *
     * Checks that the currently stored password still matches [failedPassword] under
     * [reloginMutex] so a concurrent [updatePassword] cannot be clobbered by a stale failure.
     */
    suspend fun invalidateIfPasswordMatches(
        failedPassword: String,
        reason: String,
    ) = withContext(Dispatchers.IO) {
        reloginMutex.withLock {
            val current = credentialProvider.getCredentials() ?: return@withLock
            if (current.password != failedPassword) return@withLock
            invalidateForReauthLocked(reason.ifBlank { "Invalid BGU username or password" })
        }
    }

    suspend fun ensureSession(): Result<String> = withContext(Dispatchers.IO) {
        val current = cachedSesskey
        if (!current.isNullOrBlank()) {
            return@withContext Result.success(current)
        }
        val genBefore = sessionGeneration.get()
        reloginMutex.withLock {
            val rechecked = cachedSesskey
            if (!rechecked.isNullOrBlank()) {
                return@withLock Result.success(rechecked)
            }
            runCatchingCancellable {
                // First try reusing existing persisted MoodleSession cookie on /my/
                val probeSesskey = probeExistingSessionLocked()
                if (!probeSesskey.isNullOrBlank()) {
                    cachedSesskey = probeSesskey
                    sessionGeneration.incrementAndGet()
                    return@runCatchingCancellable probeSesskey
                }
                // Otherwise perform silent re-login with stored credentials
                if (sessionGeneration.get() != genBefore && !cachedSesskey.isNullOrBlank()) {
                    return@runCatchingCancellable cachedSesskey!!
                }
                val session = silentReloginLocked()
                cachedSesskey = session.sesskey
                sessionGeneration.incrementAndGet()
                session.sesskey
            }
        }
    }

    /**
     * Executes an authenticated operation. If the server indicates guest mode / expired session,
     * triggers a single-flight silent re-login and replays the request at most once (`maxRetries = 1`).
     */
    suspend fun <T> executeAuthenticated(
        block: suspend (sesskey: String) -> AuthCallOutcome<T>,
    ): T {
        val initialSesskey = ensureSession().getOrThrow()
        val generationAtStart = sessionGeneration.get()

        when (val firstOutcome = block(initialSesskey)) {
            is AuthCallOutcome.Success -> return firstOutcome.value
            AuthCallOutcome.SessionExpired -> {
                val refreshedSesskey = refreshSessionSingleFlight(generationAtStart)
                return when (val secondOutcome = block(refreshedSesskey)) {
                    is AuthCallOutcome.Success -> secondOutcome.value
                    AuthCallOutcome.SessionExpired -> {
                        throw AuthenticationException("Session remained unauthorized after re-login")
                    }
                }
            }
        }
    }

    suspend fun logout() {
        reloginMutex.withLock {
            cachedSesskey = null
            sessionGeneration.incrementAndGet()
            cookieJar.clear()
            onClearTokenCache()
            credentialProvider.clear()
        }
    }

    /**
     * Clears only the in-memory sesskey (used when testing or forcing session revalidation).
     */
    fun invalidateCachedSesskey() {
        cachedSesskey = null
    }

    private suspend fun refreshSessionSingleFlight(failedGeneration: Long): String = withContext(Dispatchers.IO) {
        reloginMutex.withLock {
            val currentSesskey = cachedSesskey
            if (sessionGeneration.get() != failedGeneration && !currentSesskey.isNullOrBlank()) {
                return@withLock currentSesskey
            }
            cachedSesskey = null
            val session = silentReloginLocked()
            cachedSesskey = session.sesskey
            sessionGeneration.incrementAndGet()
            session.sesskey
        }
    }

    private fun probeExistingSessionLocked(): String? {
        val myUrl = "$normalizedBaseUrl/my/"
        val request = Request.Builder().url(myUrl).get().build()
        return httpClient.newCall(request).execute().use { response ->
            val finalUrl = response.request.url.toString()
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) return@use null
            if (MoodleParsers.isGuestOrLoginPage(finalUrl, body)) return@use null
            MoodleParsers.parseSesskey(body)
        }
    }

    private suspend fun silentReloginLocked(): AuthSession {
        val creds = credentialProvider.getCredentials()
            ?: throw AuthenticationException(
                "No saved credentials available. Please sign in again.",
                isInvalidCredentials = true,
            ).also {
                onClearTokenCache()
                _sessionInvalidated.tryEmit(it.message ?: "Sign in required")
            }

        return try {
            val (session, verifiedCookieJar) = performLoginWithIsolatedJarLocked(
                username = creds.username,
                password = creds.password,
            )
            cookieJar.replaceAllFrom(verifiedCookieJar)
            session
        } catch (e: AuthenticationException) {
            if (e.isInvalidCredentials) {
                invalidateForReauthLocked(e.message ?: "Invalid BGU credentials")
            }
            throw e
        }
    }

    private suspend fun invalidateForReauthLocked(reason: String) {
        cachedSesskey = null
        sessionGeneration.incrementAndGet()
        cookieJar.clear()
        onClearTokenCache()
        credentialProvider.clearCredentialsForReauth()
        _sessionInvalidated.tryEmit(reason)
    }

    private fun performLoginWithIsolatedJarLocked(
        username: String,
        password: String,
    ): Pair<AuthSession, MoodleCookieJar> {
        val loginUrl = "$normalizedBaseUrl/login/index.php"
        val tempCookieJar = MoodleCookieJar()
        val isolatedClient = httpClient.newBuilder()
            .cookieJar(tempCookieJar)
            .build()

        // Step 1: GET login/index.php to obtain logintoken & initial MoodleSession
        val getLoginRequest = Request.Builder().url(loginUrl).get().build()
        val loginToken = isolatedClient.newCall(getLoginRequest).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to load BGU Moodle login page (HTTP ${response.code})")
            }
            val html = response.body?.string().orEmpty()
            MoodleParsers.parseLoginToken(html)
                ?: throw IOException("Could not find Moodle login token on login page")
        }

        // Step 2: POST credentials with form-urlencoded body
        val formBody = FormBody.Builder()
            .add("anchor", "")
            .add("logintoken", loginToken)
            .add("username", username)
            .add("password", password)
            .build()

        val postLoginRequest = Request.Builder()
            .url(loginUrl)
            .post(formBody)
            .build()

        val postResultHtmlAndUrl = isolatedClient.newCall(postLoginRequest).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("BGU Moodle login request failed (HTTP ${response.code})")
            }
            response.request.url.toString() to response.body?.string().orEmpty()
        }

        val (finalUrl, responseHtml) = postResultHtmlAndUrl
        if (MoodleParsers.isGuestOrLoginPage(finalUrl, responseHtml)) {
            val serverError = MoodleParsers.extractLoginError(responseHtml)
            throw AuthenticationException(
                message = serverError ?: "Invalid BGU username or password",
                isInvalidCredentials = true,
            )
        }

        // Step 3: Extract sesskey from post-login dashboard or fetch /my/
        val sesskeyFromPost = MoodleParsers.parseSesskey(responseHtml)
        if (!sesskeyFromPost.isNullOrBlank()) {
            return AuthSession(sesskey = sesskeyFromPost, username = username) to tempCookieJar
        }

        val myUrl = "$normalizedBaseUrl/my/"
        val myRequest = Request.Builder().url(myUrl).get().build()
        val sesskeyFromMy = isolatedClient.newCall(myRequest).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to load Moodle dashboard after login (HTTP ${response.code})")
            }
            val myFinalUrl = response.request.url.toString()
            val myHtml = response.body?.string().orEmpty()
            if (MoodleParsers.isGuestOrLoginPage(myFinalUrl, myHtml)) {
                throw AuthenticationException(
                    message = "Login did not establish an authenticated Moodle session",
                    isInvalidCredentials = true,
                )
            }
            MoodleParsers.parseSesskey(myHtml)
        } ?: throw IOException("Authenticated to Moodle, but could not extract CSRF sesskey")

        return AuthSession(sesskey = sesskeyFromMy, username = username) to tempCookieJar
    }
}
