package com.betterbgu.app.core.network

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

    suspend fun login(
        username: String,
        password: String,
        saveCredentials: Boolean = true,
    ): Result<AuthSession> = withContext(Dispatchers.IO) {
        reloginMutex.withLock {
            runCatching {
                val session = performLoginLocked(username.trim(), password)
                if (saveCredentials) {
                    credentialProvider.saveCredentials(username.trim(), password)
                }
                cachedSesskey = session.sesskey
                sessionGeneration.incrementAndGet()
                if (saveCredentials) {
                    _loginSucceeded.tryEmit(Unit)
                }
                session
            }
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
            runCatching {
                // First try reusing existing persisted MoodleSession cookie on /my/
                val probeSesskey = probeExistingSessionLocked()
                if (!probeSesskey.isNullOrBlank()) {
                    cachedSesskey = probeSesskey
                    sessionGeneration.incrementAndGet()
                    return@runCatching probeSesskey
                }
                // Otherwise perform silent re-login with stored credentials
                if (sessionGeneration.get() != genBefore && !cachedSesskey.isNullOrBlank()) {
                    return@runCatching cachedSesskey!!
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
            ).also { _sessionInvalidated.tryEmit(it.message ?: "Sign in required") }

        return try {
            performLoginLocked(creds.username, creds.password)
        } catch (e: AuthenticationException) {
            if (e.isInvalidCredentials) {
                cachedSesskey = null
                sessionGeneration.incrementAndGet()
                cookieJar.clear()
                credentialProvider.clear()
                _sessionInvalidated.tryEmit(e.message ?: "Invalid BGU credentials")
            }
            throw e
        }
    }

    private fun performLoginLocked(username: String, password: String): AuthSession {
        val loginUrl = "$normalizedBaseUrl/login/index.php"

        // Clear stale session cookies before fetching fresh login token
        cookieJar.clear()

        // Step 1: GET login/index.php to obtain logintoken & initial MoodleSession
        val getLoginRequest = Request.Builder().url(loginUrl).get().build()
        val loginToken = httpClient.newCall(getLoginRequest).execute().use { response ->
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

        val postResultHtmlAndUrl = httpClient.newCall(postLoginRequest).execute().use { response ->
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
            return AuthSession(sesskey = sesskeyFromPost, username = username)
        }

        val myUrl = "$normalizedBaseUrl/my/"
        val myRequest = Request.Builder().url(myUrl).get().build()
        val sesskeyFromMy = httpClient.newCall(myRequest).execute().use { response ->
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

        return AuthSession(sesskey = sesskeyFromMy, username = username)
    }
}
