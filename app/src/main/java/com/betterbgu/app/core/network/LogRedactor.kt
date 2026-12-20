package com.betterbgu.app.core.network

/**
 * Pure Kotlin secret redactor ensuring wstoken, passwords, session cookies, and sesskeys
 * never leak into persisted REST API error logs or copied diagnostic text.
 */
object LogRedactor {
    private val querySecretRegex = Regex(
        """(?i)(\b(?:wstoken|token|privatetoken|password|pass|sesskey|logintoken|id|expars)\s*=\s*)([^&\s"',;}\]]+)""",
    )
    private val jsonSecretRegex = Regex(
        """(?i)("(?:wstoken|token|privatetoken|password|pass|sesskey|logintoken|id|expars)"\s*:\s*")([^"]+)(")""",
    )
    private val cookieSecretRegex = Regex(
        """(?i)(\b(?:MoodleSession|PHPSESSID|ak_bmsc)\s*=\s*)([^;\s"',]+)""",
    )
    private val gezerMmTokenRegex = Regex(
        """\bmm[A-Za-z0-9+/=]{12,}\b""",
    )

    fun redact(input: String, maxLength: Int = 500): String {
        if (input.isBlank()) return ""
        val scrubbed = input
            .replace(querySecretRegex, "$1[REDACTED]")
            .replace(jsonSecretRegex, "$1[REDACTED]$3")
            .replace(cookieSecretRegex, "$1[REDACTED]")
            .replace(gezerMmTokenRegex, "mm[REDACTED]")
        return if (scrubbed.length > maxLength) {
            scrubbed.substring(0, maxLength) + "…"
        } else {
            scrubbed
        }
    }
}
