package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.network.AuthenticationException
import com.betterbgu.app.core.network.MoodleRestException
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class AnnouncementCheck(val time: Long, val result: String) {
    companion object {
        fun history(encoded: String?): List<AnnouncementCheck> = runCatching {
            Json.decodeFromString<List<AnnouncementCheck>>(encoded ?: "[]")
        }.getOrDefault(emptyList())

        fun append(encoded: String?, check: AnnouncementCheck): String =
            Json.encodeToString((listOf(check) + history(encoded)).take(5))

        fun outcome(error: Throwable?, partial: Boolean, posted: Int, blocked: Boolean): String {
            val parts = mutableListOf<String>()
            if (partial) parts.add("Partial check")
            if (error != null) {
                parts.add(when {
                    error is MoodleRestException && error.isWafOrRateLimit -> "Rate limited"
                    error is AuthenticationException ||
                        (error is MoodleRestException && (error.httpStatus == 401 ||
                            error.errorCode in setOf("invalidtoken", "accessexception"))) -> "Sign-in required"
                    error is IOException -> "Connection failed"
                    else -> "Check failed"
                })
            }
            if (posted > 0) parts.add("$posted posted")
            if (blocked) parts.add("Notifications blocked")
            return parts.joinToString(" · ").ifEmpty { "No changes" }
        }
    }
}
