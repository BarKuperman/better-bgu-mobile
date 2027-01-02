package com.betterbgu.app.core.network

/**
 * Pure Kotlin secret and PII redactor ensuring tokens, passwords, session cookies (including
 * suffixed `MoodleSession*` / `MOODLEID1_*` cookies), sesskeys, authorization headers, and
 * student PII never leak into persisted REST API error logs or copied diagnostic text.
 */
object LogRedactor {
    private val querySecretRegex = Regex(
        """(?i)(\b(?:wstoken|token|privatetoken|password|pass|sesskey|logintoken|id|expars|username|userid|idnumber|email|fullname|p_key|session|cs|p_instance|p_page_submission_id|pSalt|pPageItemsProtected|P101_X1|P101_X2|P101_X3|appRequest|deviceId|device_id|login_name|studentId)\s*=\s*)([^&\s"',;}\]/]+)""",
    )
    private val jsonStringSecretRegex = Regex(
        """(?i)("(?:wstoken|token|privatetoken|password|pass|sesskey|logintoken|id|expars|username|fullname|firstname|lastname|userfullname|email|idnumber|userpictureurl|p_key|salt|protected|ck|studentId|payToken|queryUrl|imageBase64|deviceId|device_id)"\s*:\s*")((?:\\.|[^"\\])+)(")""",
    )
    private val xmlSecretTagRegex = Regex(
        """(?i)(<(?:pass|login_name|payToken|device_id|id)>)([^<]*)(</(?:pass|login_name|payToken|device_id|id)>)""",
    )
    private val apexItemSecretRegex = Regex(
        """(?i)("n"\s*:\s*"P101_X[123]"\s*,\s*"v"\s*:\s*")((?:\\.|[^"\\])*)(")""",
    )
    private val jsonNumericPiiRegex = Regex(
        """(?i)("(?:userid|idnumber)"\s*:\s*)(\d+)""",
    )
    private val cookieSecretRegex = Regex(
        """(?i)(\b(?:MoodleSession[A-Za-z0-9_-]*|MOODLEID1_[A-Za-z0-9_-]*|PHPSESSID|ak_bmsc|bm_sz|BGU_SC|BIGipServerp_bgu4u22|TS01[A-Za-z0-9_-]*)\s*=\s*)([^;\s"',]+)""",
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
            .replace(xmlSecretTagRegex, "$1[REDACTED]$3")
            .replace(apexItemSecretRegex, "$1[REDACTED]$3")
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
