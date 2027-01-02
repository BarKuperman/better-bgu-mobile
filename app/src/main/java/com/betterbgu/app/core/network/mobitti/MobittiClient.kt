package com.betterbgu.app.core.network.mobitti

import com.betterbgu.app.core.network.ApiErrorSink
import com.betterbgu.app.core.network.LogRedactor
import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Isolated OkHttp client for BGU's MyBGU / Mobitti backend (`https://www.mobitti.com`).
 *
 * - Never shares cookies, tokens, or Akamai WAF state with Moodle, Gezer, or BGU4U.
 * - Reuses encrypted BGU username/password from [CredentialProvider] (no Israeli ID required).
 * - Uses single-flight `Mutex`-guarded lazy relogin on `er1004` / `ret_code=350` (max 1 retry).
 * - Enforces an account-lockout guard on `ret_code=13` by clearing the Mobitti token and setting
 *   the persisted `mobittiAuthPaused` flag until the user updates their credentials.
 */
class MobittiClient(
    private val httpClient: OkHttpClient,
    private val credentialProvider: CredentialProvider,
    val baseUrl: String = MobittiConstants.DEFAULT_BASE_URL,
    private val errorSink: ApiErrorSink? = null,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val authMutex = Mutex()

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedClubId: Int = MobittiConstants.STUDENT_CLUB_ID

    suspend fun fetchExamsList(lang: String = DEFAULT_LANG): List<ParsedMobittiExam> =
        withContext(Dispatchers.IO) {
            val body = executeAuthenticatedControllerPost(
                path = "/servlet/MobittiController/1.0/mobitti/getExamsList",
                extraParams = mapOf(
                    "lang" to lang,
                    "forTest" to "2",
                ),
            )
            MobittiParsers.parseExamsListResponse(body)
        }

    /**
     * Fetches one page of **private** student inbox messages (`moduleId=646`, `onlyInFeed=false`).
     * Campus feed / promotional ads (`onlyInFeed=true`) are intentionally never requested.
     */
    suspend fun fetchPrivateMessagesPage(
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
        lang: String = DEFAULT_LANG,
    ): ParsedMobittiMessagesPage = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val body = executeAuthenticatedControllerPost(
            path = "/servlet/MobittiController/1.0/mobitti/getClientMessages",
            extraParams = mapOf(
                "lang" to lang,
                "moduleId" to MobittiConstants.MESSAGES_MODULE_ID.toString(),
                "onlyInFeed" to "false",
                "limit" to safeLimit.toString(),
                "offset" to safeOffset.toString(),
            ),
        )
        MobittiParsers.parseClientMessagesResponse(body)
    }

    /**
     * Fetches private student messages across pages (`onlyInFeed=false`), capped at [maxPages]
     * to prevent runaway loops and deduplicated by `messageId`.
     */
    suspend fun fetchAllPrivateMessages(
        pageSize: Int = DEFAULT_PAGE_SIZE,
        maxPages: Int = DEFAULT_MAX_PAGES,
        lang: String = DEFAULT_LANG,
    ): List<ParsedMobittiMessage> = withContext(Dispatchers.IO) {
        val collected = LinkedHashMap<String, ParsedMobittiMessage>()
        var currentOffset = 0
        val cappedPages = maxPages.coerceIn(1, 20)

        for (pageIndex in 0 until cappedPages) {
            val page = fetchPrivateMessagesPage(
                limit = pageSize,
                offset = currentOffset,
                lang = lang,
            )
            for (msg in page.messages) {
                collected.putIfAbsent(msg.messageId, msg)
            }
            if (page.endOfSearch || page.messages.isEmpty()) break
            val nextOffset = if (page.nextOffset > currentOffset) {
                page.nextOffset
            } else {
                currentOffset + page.messages.size
            }
            if (nextOffset <= currentOffset) break
            currentOffset = nextOffset
        }

        collected.values.toList()
    }

    fun clearCachedToken() {
        cachedToken = null
        cachedClubId = MobittiConstants.STUDENT_CLUB_ID
    }

    suspend fun clearSession() {
        authMutex.withLock {
            cachedToken = null
            cachedClubId = MobittiConstants.STUDENT_CLUB_ID
            credentialProvider.clearMobittiToken()
            credentialProvider.setMobittiAuthPaused(false)
        }
    }

    private suspend fun executeAuthenticatedControllerPost(
        path: String,
        extraParams: Map<String, String>,
    ): String {
        val deviceId = credentialProvider.getOrCreateMobittiDeviceId()
        val initialToken = getOrRefreshToken(
            deviceId = deviceId,
            failedToken = null,
        )

        return try {
            postController(
                path = path,
                token = initialToken,
                clubId = cachedClubId,
                deviceId = deviceId,
                extraParams = extraParams,
            )
        } catch (authErr: MobittiAuthException) {
            if (!authErr.isSessionExpired) throw authErr
            val refreshedToken = getOrRefreshToken(
                deviceId = deviceId,
                failedToken = initialToken,
            )
            try {
                postController(
                    path = path,
                    token = refreshedToken,
                    clubId = cachedClubId,
                    deviceId = deviceId,
                    extraParams = extraParams,
                )
            } catch (retryErr: MobittiAuthException) {
                if (retryErr.isSessionExpired) {
                    // Never leave a rejected token cached across manual Retry taps.
                    invalidateTokenIfMatching(refreshedToken)
                    logError(
                        endpoint = "mobitti$path",
                        message = buildString {
                            append("Session still expired after relogin")
                            if (retryErr.developerMessage.isNotBlank()) {
                                append(": ")
                                append(retryErr.developerMessage)
                            } else if (retryErr.message.isNotBlank()) {
                                append(": ")
                                append(retryErr.message)
                            }
                        },
                        errorCode = retryErr.errorCode.ifBlank { MobittiConstants.ERROR_SESSION_EXPIRED },
                    )
                }
                throw retryErr
            }
        }
    }

    private suspend fun invalidateTokenIfMatching(badToken: String) {
        authMutex.withLock {
            if (cachedToken == badToken) {
                cachedToken = null
            }
            if (credentialProvider.getMobittiToken() == badToken) {
                credentialProvider.clearMobittiToken()
            }
        }
    }

    private suspend fun getOrRefreshToken(
        deviceId: String,
        failedToken: String?,
    ): String {
        if (credentialProvider.isMobittiAuthPaused()) {
            throw MobittiAuthException(
                message = AUTH_PAUSED_MESSAGE,
                isInvalidCredentials = true,
                isAuthPaused = true,
            )
        }

        if (failedToken == null) {
            cachedToken?.takeIf { it.isNotBlank() }?.let { return it }
            credentialProvider.getMobittiToken()?.takeIf { it.isNotBlank() }?.let { persisted ->
                cachedToken = persisted
                return persisted
            }
        }

        return authMutex.withLock {
            if (credentialProvider.isMobittiAuthPaused()) {
                throw MobittiAuthException(
                    message = AUTH_PAUSED_MESSAGE,
                    isInvalidCredentials = true,
                    isAuthPaused = true,
                )
            }

            // If another coroutine already refreshed the token while we waited for the lock, reuse it.
            val current = cachedToken ?: credentialProvider.getMobittiToken()
            if (!current.isNullOrBlank() && current != failedToken) {
                cachedToken = current
                return@withLock current
            }

            if (failedToken != null) {
                cachedToken = null
                credentialProvider.clearMobittiToken()
            }

            // Always perform a clean login (usingStoredCredentials=false), matching verified live
            // RashimAppSrv req=203 behavior so expired tokens reliably mint a fresh session.
            loginLocked(
                deviceId = deviceId,
                usingStoredCredentials = false,
            )
        }
    }

    private suspend fun loginLocked(
        deviceId: String,
        usingStoredCredentials: Boolean,
    ): String {
        val creds = credentialProvider.getCredentials()
            ?: throw MobittiAuthException(
                message = "No saved BGU credentials found. Please sign in again.",
                isInvalidCredentials = true,
            )

        val xml = MobittiXmlBuilder.buildLoginRequestXml(
            username = creds.username,
            password = creds.password,
            deviceId = deviceId,
            usingStoredCredentials = usingStoredCredentials,
        )

        val formBody = buildUtf8FormBody(
            listOf("appRequest" to xml),
        )

        val request = Request.Builder()
            .url("$normalizedBaseUrl/servlet/RashimAppSrv")
            .header("User-Agent", RASHIM_USER_AGENT)
            .header("Accept", "*/*")
            .post(formBody)
            .build()

        val responseBody = executeRequest(
            request = request,
            endpointLabel = "mobitti/RashimAppSrv(req=203)",
        )

        val login = try {
            MobittiParsers.parseLoginResponse(responseBody)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            logError("mobitti/RashimAppSrv(req=203)", err.message ?: "Parse failure")
            throw err
        }

        when (login.retCode) {
            MobittiConstants.RET_CODE_SUCCESS -> {
                if (login.token.isBlank()) {
                    throw MobittiApiException("MyBGU login succeeded without returning a session token.")
                }
                cachedToken = login.token
                cachedClubId = login.clubId
                credentialProvider.saveMobittiToken(login.token)
                credentialProvider.setMobittiAuthPaused(false)
                return login.token
            }
            MobittiConstants.RET_CODE_INVALID_CREDENTIALS -> {
                // Critical account-lockout guard: stop all retries until user updates credentials.
                cachedToken = null
                credentialProvider.clearMobittiToken()
                credentialProvider.setMobittiAuthPaused(true)
                logError("mobitti/RashimAppSrv(req=203)", "ret_code=13 (invalid credentials)")
                throw MobittiAuthException(
                    message = AUTH_PAUSED_MESSAGE,
                    isInvalidCredentials = true,
                    isAuthPaused = true,
                )
            }
            MobittiConstants.RET_CODE_EXPIRED_TOKEN -> {
                cachedToken = null
                credentialProvider.clearMobittiToken()
                logError(
                    endpoint = "mobitti/RashimAppSrv(req=203)",
                    message = "ret_code=350 (${login.errorText})",
                    errorCode = login.retCode.toString(),
                )
                throw MobittiAuthException(
                    message = login.errorText.ifBlank { "MyBGU session expired." },
                    isSessionExpired = true,
                    errorCode = login.retCode.toString(),
                )
            }
            else -> {
                val safeMsg = "MyBGU login failed (ret_code=${login.retCode})"
                logError("mobitti/RashimAppSrv(req=203)", safeMsg)
                throw MobittiApiException(
                    message = login.errorText.ifBlank { safeMsg },
                    errorCode = login.retCode.toString(),
                )
            }
        }
    }

    private suspend fun postController(
        path: String,
        token: String,
        clubId: Int,
        deviceId: String,
        extraParams: Map<String, String>,
    ): String {
        val params = buildList {
            add("clubId" to clubId.toString())
            add("token" to token)
            add("deviceId" to deviceId)
            for ((key, value) in extraParams) {
                add(key to value)
            }
        }

        val request = Request.Builder()
            .url("$normalizedBaseUrl$path")
            .header("Origin", MOBITTI_ORIGIN)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
            .header("Accept", "*/*")
            .post(buildUtf8FormBody(params))
            .build()

        val responseText = executeRequest(
            request = request,
            endpointLabel = "mobitti$path",
        )

        // Validate JSON status envelope directly so every session-expired code/message
        // (1008 / "Session Expired", 1022, er1004, 350) triggers single-flight relogin,
        // and any other API error is logged to ApiErrorLogger.
        try {
            MobittiParsers.checkEnvelopeStatus(responseText)
        } catch (apiErr: MobittiApiException) {
            logError(
                endpoint = "mobitti$path",
                message = buildString {
                    append(apiErr.message)
                    if (apiErr.developerMessage.isNotBlank()) {
                        append(" | ")
                        append(apiErr.developerMessage)
                    }
                },
                httpStatus = apiErr.httpCode.takeIf { it > 0 },
                errorCode = apiErr.errorCode.takeIf { it.isNotBlank() },
            )
            throw apiErr
        }

        return responseText
    }

    private fun buildUtf8FormBody(params: List<Pair<String, String>>): RequestBody {
        val builder = FormBody.Builder(Charsets.UTF_8)
        for ((key, value) in params) {
            builder.add(key, value)
        }
        val encoded = Buffer()
        builder.build().writeTo(encoded)
        return encoded.readByteArray().toRequestBody(FORM_UTF8_MEDIA_TYPE)
    }

    private suspend fun executeRequest(
        request: Request,
        endpointLabel: String,
    ): String {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = "MyBGU HTTP ${response.code}"
                    logError(endpointLabel, msg)
                    throw MobittiApiException(
                        message = msg,
                        httpCode = response.code,
                    )
                }
                text
            }
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            if (err !is MobittiApiException && err !is MobittiAuthException) {
                logError(endpointLabel, err.message ?: err::class.java.simpleName)
            }
            throw err
        }
    }

    private suspend fun logError(
        endpoint: String,
        message: String,
        httpStatus: Int? = null,
        errorCode: String? = null,
    ) {
        val sink = errorSink ?: return
        runCatching {
            sink.record(
                endpoint = endpoint,
                httpStatus = httpStatus,
                errorCode = errorCode,
                errorMessage = LogRedactor.redact(message),
            )
        }
    }

    companion object {
        const val DEFAULT_LANG = "he"
        const val DEFAULT_PAGE_SIZE = 20
        const val DEFAULT_MAX_PAGES = 10
        private const val MOBITTI_ORIGIN = "https://www.mobitti.com"
        private const val RASHIM_USER_AGENT = "Dart/3.8 (dart:io)"
        private const val DESKTOP_CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val FORM_UTF8_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
        private const val AUTH_PAUSED_MESSAGE =
            "MyBGU rejected your BGU username or password. Update your credentials to resume syncing exam rooms and private messages."

        fun createHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(true)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
