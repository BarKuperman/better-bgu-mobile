package com.betterbgu.app.core.error

import com.betterbgu.app.core.download.IncompleteDownloadException
import com.betterbgu.app.core.download.InvalidVideoPayloadException
import com.betterbgu.app.core.network.AuthenticationException
import com.betterbgu.app.core.network.IncompleteDeadlineResponse
import com.betterbgu.app.core.network.LogRedactor
import com.betterbgu.app.core.network.MoodleRestException
import com.betterbgu.app.core.network.SyllabusParseException
import com.betterbgu.app.core.network.bgu4u.Bgu4uAuthException
import com.betterbgu.app.core.network.gezer.GezerAuthException
import com.betterbgu.app.core.network.mobitti.MobittiAuthException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Like [runCatching], but always rethrows [CancellationException] so structured coroutine
 * cancellation is never converted into a user-facing [Result.failure].
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }
}

/**
 * Pure-JVM classifier translating internal network, protocol, storage, and parsing exceptions
 * into concise, actionable, redacted [AppError] models.
 */
object AppErrorMapper {

    private val HTTP_5XX_REGEX = Regex("""\bHTTP\s+(5\d{2})\b""", RegexOption.IGNORE_CASE)
    private val HTTP_4XX_REGEX = Regex("""\bHTTP\s+(4\d{2})\b""", RegexOption.IGNORE_CASE)
    private val BGU_ID_REGEX = Regex("""\bBGU\s+ID\b""", RegexOption.IGNORE_CASE)
    private val TECHNICAL_TOKEN_REGEX = Regex(
        """(https?://|mod_[a-z_]+|core_[a-z_]+|gradereport_[a-z_]+|block_[a-z_]+|login/token\.php|""" +
            """Malformed AJAX|Content-Range|MediaStore|Downloads entry|sesskey|login token|CSRF|userid|""" +
            """usergrades|gradeitems|HTML fallback|Mobile REST|Moodle REST|Mobile API|course module ID|""" +
            """JsonDecoding|SerializationException|NullPointerException|IllegalStateException|IllegalArgumentException|""" +
            """AtomicMove|FileSystemException|No address associated|Unable to resolve host|Failed to connect to|""" +
            """Chain validation failed|CLEARTEXT|unexpected end of stream|ECONN|EHOSTUNREACH|ENETUNREACH|""" +
            """output stream|scan token|base URL configuration|form action URL|untrusted origin|untrusted URL|""" +
            """in cache|not found locally|advertised|Failed to rename|Unexpected Gezer exam file type|""" +
            """verification failed on disk|for attempt #|\bHTTP\s+\d{3}\b)""",
        RegexOption.IGNORE_CASE,
    )

    fun from(
        throwable: Throwable?,
        fallback: String,
        source: ErrorSource = ErrorSource.MOODLE,
        hasCachedData: Boolean = false,
    ): AppError {
        val safeFallback = sanitizeUserMessage(fallback).ifBlank { "Something went wrong. Please try again." }
        if (throwable == null) {
            return AppError(kind = AppErrorKind.UNKNOWN, message = safeFallback)
        }

        val chain = collectCauseChain(throwable)

        // 1. Domain-specific structured exceptions first
        chain.firstNotNullOfOrNull { it as? SyllabusParseException }?.let {
            return AppError(
                kind = AppErrorKind.SERVER_ERROR,
                message = "Couldn't read this course's syllabus format. You can retry or open it in Moodle.",
                tone = AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        chain.firstNotNullOfOrNull { it as? IncompleteDeadlineResponse }?.let {
            return AppError(
                kind = AppErrorKind.INCOMPLETE_DATA,
                message = "Moodle returned incomplete deadline data. Cached items were kept.",
                tone = AppErrorTone.WARNING,
                isRetryable = true,
            )
        }

        chain.firstNotNullOfOrNull { it as? InvalidVideoPayloadException }?.let { err ->
            val raw = err.message.orEmpty()
            return if (raw.contains("HLS", ignoreCase = true) || raw.contains("streaming-only", ignoreCase = true)) {
                AppError(
                    kind = AppErrorKind.MEDIA_UNSUPPORTED,
                    message = "This lecture is streaming-only and can't be downloaded offline yet.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                )
            } else {
                AppError(
                    kind = AppErrorKind.SERVER_ERROR,
                    message = "Moodle returned an unexpected page instead of the video. Try again.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
            }
        }

        chain.firstNotNullOfOrNull { it as? IncompleteDownloadException }?.let {
            return AppError(
                kind = AppErrorKind.DOWNLOAD_INTERRUPTED,
                message = "Download was interrupted before finishing. Tap Retry to resume.",
                tone = AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        chain.firstNotNullOfOrNull { it as? Bgu4uAuthException }?.let { err ->
            val cleaned = sanitizeUserMessage(err.message)
            return when {
                err.isMissingId -> AppError(
                    kind = AppErrorKind.INVALID_CREDENTIALS,
                    message = cleaned.ifBlank { "Please enter your ID or passport number." },
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                    needsCredentialUpdate = true,
                )
                err.isInvalidCredentials -> AppError(
                    kind = AppErrorKind.INVALID_CREDENTIALS,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "Invalid ID, username, or password."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                    needsCredentialUpdate = true,
                )
                else -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "BGU4U session expired. Check your ID and password or try again."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                    needsCredentialUpdate = true,
                )
            }
        }

        chain.firstNotNullOfOrNull { it as? GezerAuthException }?.let { err ->
            val cleaned = sanitizeUserMessage(err.message)
            return when {
                err.isMissingId -> AppError(
                    kind = AppErrorKind.INVALID_CREDENTIALS,
                    message = cleaned.ifBlank { "Please enter your ID or passport number." },
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                    needsCredentialUpdate = true,
                )
                err.isInvalidCredentials -> AppError(
                    kind = AppErrorKind.INVALID_CREDENTIALS,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "Invalid ID, username, or password."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                    needsCredentialUpdate = true,
                )
                else -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "Gezer session expired. Check your ID and password or try again."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                    needsCredentialUpdate = true,
                )
            }
        }

        chain.firstNotNullOfOrNull { it as? MobittiAuthException }?.let { err ->
            val cleaned = sanitizeUserMessage(err.message)
            return when {
                err.isInvalidCredentials || err.isAuthPaused -> AppError(
                    kind = AppErrorKind.INVALID_CREDENTIALS,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "MyBGU rejected your BGU credentials. Please sign in again to refresh them."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                    needsCredentialUpdate = true,
                )
                else -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "MyBGU session expired. Please try again."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
            }
        }

        chain.firstNotNullOfOrNull { it as? AuthenticationException }?.let { err ->
            val cleaned = sanitizeUserMessage(err.message.orEmpty())
            return if (err.isInvalidCredentials) {
                AppError(
                    kind = AppErrorKind.INVALID_CREDENTIALS,
                    message = if (isSafeUserMessage(cleaned)) cleaned else "Invalid BGU username or password.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                    needsCredentialUpdate = true,
                )
            } else {
                AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = if (isSafeUserMessage(cleaned)) {
                        cleaned
                    } else {
                        "Your Moodle session expired. Please sign in again."
                    },
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                    needsCredentialUpdate = true,
                )
            }
        }

        // 2. Network / TLS / Serialization / Android framework exceptions in cause chain
        classifyTransportOrPlatform(chain, source, hasCachedData)?.let { return it }

        // 3. Moodle REST errors (after checking wrapped transport causes like UnknownHostException)
        chain.firstNotNullOfOrNull { it as? MoodleRestException }?.let { err ->
            return classifyMoodleRest(err, source, hasCachedData, safeFallback)
        }

        // 4. Heuristics on plain IOException / RuntimeException messages
        val rawMessage = throwable.message?.trim().orEmpty()
        classifyByMessage(rawMessage, source, hasCachedData)?.let { return it }

        val cleaned = sanitizeUserMessage(rawMessage)
        val finalMessage = if (isSafeUserMessage(cleaned)) cleaned else safeFallback
        return AppError(
            kind = AppErrorKind.UNKNOWN,
            message = finalMessage,
            tone = AppErrorTone.ERROR,
            isRetryable = true,
        )
    }

    fun message(
        throwable: Throwable?,
        fallback: String,
        source: ErrorSource = ErrorSource.MOODLE,
        hasCachedData: Boolean = false,
    ): String = from(
        throwable = throwable,
        fallback = fallback,
        source = source,
        hasCachedData = hasCachedData,
    ).message

    private fun classifyTransportOrPlatform(
        chain: List<Throwable>,
        source: ErrorSource,
        hasCachedData: Boolean,
    ): AppError? {
        for (t in chain) {
            when (t) {
                is UnknownHostException,
                is ConnectException,
                is NoRouteToHostException,
                is SocketException,
                -> return AppError(
                    kind = AppErrorKind.OFFLINE,
                    message = offlineMessage(hasCachedData),
                    tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                    isRetryable = true,
                )

                is SocketTimeoutException,
                is InterruptedIOException,
                -> return AppError(
                    kind = AppErrorKind.TIMEOUT,
                    message = timeoutMessage(source, hasCachedData),
                    tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                    isRetryable = true,
                )

                is SSLException -> return AppError(
                    kind = AppErrorKind.TLS_ERROR,
                    message = "Secure connection failed. Check your device date, time, or network.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )

                is SerializationException -> return AppError(
                    kind = AppErrorKind.SERVER_ERROR,
                    message = "Received an unexpected response from ${serviceLabel(source)}. Try again.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )

                is SecurityException -> return AppError(
                    kind = AppErrorKind.STORAGE_ERROR,
                    message = "Permission denied while accessing device storage.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = false,
                )

                else -> if (isActivityNotFound(t)) {
                    return AppError(
                        kind = AppErrorKind.NO_HANDLER_APP,
                        message = noAppMessage(source),
                        tone = AppErrorTone.ERROR,
                        isRetryable = false,
                    )
                }
            }
        }
        return null
    }

    private fun classifyMoodleRest(
        err: MoodleRestException,
        source: ErrorSource,
        hasCachedData: Boolean,
        safeFallback: String,
    ): AppError {
        if (err.isWafOrRateLimit || err.httpStatus == 429) {
            return AppError(
                kind = AppErrorKind.RATE_LIMITED,
                message = "Moodle is temporarily limiting requests. Wait a few seconds and try again.",
                tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                isRetryable = true,
            )
        }
        if (err.errorCode == "no_credentials") {
            return AppError(
                kind = AppErrorKind.AUTH_EXPIRED,
                message = "No saved credentials found. Please sign in again.",
                tone = AppErrorTone.ERROR,
                isRetryable = false,
                needsCredentialUpdate = true,
            )
        }
        if (err.errorCode.equals("invalidlogin", ignoreCase = true)) {
            return AppError(
                kind = AppErrorKind.INVALID_CREDENTIALS,
                message = "Invalid BGU username or password.",
                tone = AppErrorTone.ERROR,
                isRetryable = false,
                needsCredentialUpdate = true,
            )
        }
        val status = err.httpStatus
        if (status != null) {
            return when {
                status in 500..599 -> AppError(
                    kind = AppErrorKind.SERVER_ERROR,
                    message = "${serviceLabel(source)} is having trouble right now (HTTP $status). Try again shortly.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
                status == 401 -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = "Your Moodle session expired. Please sign in again.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                    needsCredentialUpdate = true,
                )
                status == 403 -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = "Access denied by ${serviceLabel(source)}. You may not have permission to view this item.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
                status == 404 -> AppError(
                    kind = AppErrorKind.SERVER_ERROR,
                    message = "This item could not be found on ${serviceLabel(source)}.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
                else -> AppError(
                    kind = AppErrorKind.SERVER_ERROR,
                    message = safeFallback,
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
            }
        }
        if (err.errorCode == "network_error") {
            classifyByMessage(err.message, source, hasCachedData)?.let { return it }
            return AppError(
                kind = AppErrorKind.OFFLINE,
                message = offlineMessage(hasCachedData),
                tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                isRetryable = true,
            )
        }
        val cleaned = sanitizeUserMessage(err.message)
        return AppError(
            kind = AppErrorKind.SERVER_ERROR,
            message = if (isSafeUserMessage(cleaned)) cleaned else safeFallback,
            tone = AppErrorTone.ERROR,
            isRetryable = true,
        )
    }

    private fun classifyByMessage(
        rawMessage: String,
        source: ErrorSource,
        hasCachedData: Boolean,
    ): AppError? {
        if (rawMessage.isBlank()) return null

        if (rawMessage.contains("Unable to resolve host", ignoreCase = true) ||
            rawMessage.contains("No address associated", ignoreCase = true) ||
            rawMessage.contains("Network is unreachable", ignoreCase = true) ||
            rawMessage.contains("Failed to connect to", ignoreCase = true) ||
            rawMessage.contains("EHOSTUNREACH", ignoreCase = true) ||
            rawMessage.contains("ENETUNREACH", ignoreCase = true)
        ) {
            return AppError(
                kind = AppErrorKind.OFFLINE,
                message = offlineMessage(hasCachedData),
                tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        if (rawMessage.equals("timeout", ignoreCase = true) ||
            rawMessage.contains("timed out", ignoreCase = true)
        ) {
            return AppError(
                kind = AppErrorKind.TIMEOUT,
                message = timeoutMessage(source, hasCachedData),
                tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        if (rawMessage.contains("rate limit", ignoreCase = true) ||
            rawMessage.contains("edgesuite", ignoreCase = true) ||
            rawMessage.contains("HTTP 429", ignoreCase = true)
        ) {
            return AppError(
                kind = AppErrorKind.RATE_LIMITED,
                message = "Moodle is temporarily limiting requests. Wait a few seconds and try again.",
                tone = if (hasCachedData) AppErrorTone.WARNING else AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        HTTP_5XX_REGEX.find(rawMessage)?.groupValues?.getOrNull(1)?.let { code ->
            return AppError(
                kind = AppErrorKind.SERVER_ERROR,
                message = "${serviceLabel(source)} is having trouble right now (HTTP $code). Try again shortly.",
                tone = AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        HTTP_4XX_REGEX.find(rawMessage)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { code ->
            return when (code) {
                401 -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = "Your ${serviceLabel(source)} session expired. Please sign in again.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                    needsCredentialUpdate = true,
                )
                403 -> AppError(
                    kind = AppErrorKind.AUTH_EXPIRED,
                    message = "Access denied by ${serviceLabel(source)}.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
                404 -> AppError(
                    kind = AppErrorKind.SERVER_ERROR,
                    message = "The requested item could not be found on ${serviceLabel(source)}.",
                    tone = AppErrorTone.ERROR,
                    isRetryable = true,
                )
                else -> null
            }
        }

        if (rawMessage.contains("HTML login/error page", ignoreCase = true) ||
            rawMessage.contains("HTML page instead of", ignoreCase = true)
        ) {
            return AppError(
                kind = AppErrorKind.SERVER_ERROR,
                message = "${serviceLabel(source)} returned an unexpected page instead of the file. Try again.",
                tone = AppErrorTone.ERROR,
                isRetryable = true,
            )
        }

        if (rawMessage.contains("No PDF viewer app", ignoreCase = true) ||
            rawMessage.contains("No calendar app", ignoreCase = true) ||
            rawMessage.contains("No app found", ignoreCase = true)
        ) {
            return AppError(
                kind = AppErrorKind.NO_HANDLER_APP,
                message = sanitizeUserMessage(rawMessage),
                tone = AppErrorTone.ERROR,
                isRetryable = false,
            )
        }

        return null
    }

    internal fun sanitizeUserMessage(raw: String): String {
        val redacted = LogRedactor.redact(raw.trim(), maxLength = 240)
        return BGU_ID_REGEX.replace(redacted, "ID").trim()
    }

    internal fun isSafeUserMessage(message: String): Boolean {
        if (message.isBlank()) return false
        if (message.equals("null", ignoreCase = true)) return false
        if (TECHNICAL_TOKEN_REGEX.containsMatchIn(message)) return false
        return true
    }

    private fun collectCauseChain(root: Throwable): List<Throwable> {
        val list = ArrayList<Throwable>(4)
        var current: Throwable? = root
        var depth = 0
        while (current != null && depth < 8 && current !in list) {
            list.add(current)
            current = current.cause
            depth++
        }
        return list
    }

    private fun isActivityNotFound(t: Throwable): Boolean {
        var cls: Class<*>? = t.javaClass
        while (cls != null) {
            if (cls.name == "android.content.ActivityNotFoundException") return true
            cls = cls.superclass
        }
        return false
    }

    private fun serviceLabel(source: ErrorSource): String = when (source) {
        ErrorSource.GEZER -> "BGU Gezer"
        ErrorSource.MOBITTI -> "MyBGU"
        ErrorSource.MOODLE,
        ErrorSource.PLAYER,
        ErrorSource.DOWNLOAD,
        ErrorSource.FILE,
        -> "BGU Moodle"
        ErrorSource.CALENDAR,
        ErrorSource.GENERIC,
        -> "the server"
    }

    private fun offlineMessage(hasCachedData: Boolean): String = if (hasCachedData) {
        "No internet connection. Showing cached data."
    } else {
        "No internet connection. Check your network and try again."
    }

    private fun timeoutMessage(source: ErrorSource, hasCachedData: Boolean): String = if (hasCachedData) {
        "${serviceLabel(source)} took too long to respond. Showing cached data."
    } else {
        "Request timed out. ${serviceLabel(source)} took too long to respond."
    }

    private fun noAppMessage(source: ErrorSource): String = when (source) {
        ErrorSource.CALENDAR -> "No calendar app found on this device."
        ErrorSource.GEZER -> "No PDF viewer app found on this device."
        else -> "No app found on this device to open this file."
    }
}
