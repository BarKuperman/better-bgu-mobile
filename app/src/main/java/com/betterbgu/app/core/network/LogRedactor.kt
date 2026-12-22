package com.betterbgu.app.core.network

/**
 * Pure Kotlin secret and PII redactor ensuring tokens, passwords, session cookies (including
 * suffixed `MoodleSession*` / `MOODLEID1_*` cookies), sesskeys, authorization headers, and
 * student PII never leak into persisted REST API error logs or copied diagnostic text.
 */
object LogRedactor {
    private val querySecretRegex = Regex(
        """(?i)(\b(?:wstoken|token|privatetoken|password|pass|sesskey|logintoken|id|expars|username|userid|idnumber|email|fullname)\s*=\s*)([^&\s"',;}\]]+)""",
    )
    private val jsonStringSecretRegex = Regex(
        """(?i)("(?:wstoken|token|privatetoken|password|pass|sesskey|logintoken|id|expars|username|fullname|firstname|lastname|userfullname|email|idnumber|userpictureurl)"\s*:\s*")((?:\\.|[^"\\])+)(")""",
    )
    private val jsonNumericPiiRegex = Regex(
        """(?i)("(?:userid|idnumber)"\s*:\s*)(\d+)""",
    )
    private val cookieSecretRegex = Regex(
        """(?i)(\b(?:MoodleSession[A-Za-z0-9_-]*|MOODLEID1_[A-Za-z0-9_-]*|PHPSESSID|ak_bmsc|bm_sz)\s*=\s*)([^;\s"',]+)""",
    )
    private val authHeaderRegex = Regex(
        """(?i)(\bAuthorization\s*:\s*(?:Bearer|Basic|Token)\s+)([^\r\n\s"',;]+)""",
    )
    private val gezerMmTokenRegex = Regex(
        """\bmm[A-Za-z0-9+/=]{12,}\b""",
    )
    private val emailAddressRegex = Regex(
        """\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""",
    )

    fun redact(input: String, maxLength: Int = 500): String {
        if (input.isBlank()) return ""
        val scrubbed = input
            .replace(querySecretRegex, "$1[REDACTED]")
            .replace(jsonStringSecretRegex, "$1[REDACTED]$3")
            .replace(jsonNumericPiiRegex, "$1\"[REDACTED]\"")
            .replace(cookieSecretRegex, "$1[REDACTED]")
            .replace(authHeaderRegex, "$1[REDACTED]")
            .replace(gezerMmTokenRegex, "mm[REDACTED]")
            .replace(emailAddressRegex, "[REDACTED_EMAIL]")
        return if (scrubbed.length > maxLength) {
            scrubbed.substring(0, maxLength) + "…"
        } else {
            scrubbed
        }
    }
}
