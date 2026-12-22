package com.betterbgu.app.core.security

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.Locale

/**
 * Allowed URI scheme profiles for external links launched out of Better BGU.
 */
enum class ExternalUrlKind {
    /** Standard web URLs (`https`, `http`). */
    WEB_ONLY,

    /** Standard web URLs plus contact links (`mailto`, `tel`) from HTML content. */
    WEB_OR_CONTACT,

    /** Standard web URLs plus native Zoom deep-link schemes (`zoommtg`, `zoomus`). */
    ZOOM_MEETING,
}

/**
 * Pure-JVM URI allowlist validator preventing untrusted Moodle HTML or links from
 * triggering arbitrary Android URI schemes (`intent:`, `file:`, `content:`, `market:`,
 * `sms:`, `javascript:`, USSD dialer codes, or third-party app deep links).
 */
object ExternalUrlPolicy {
    private val WEB_SCHEMES = setOf("https", "http")
    private val CONTACT_SCHEMES = setOf("mailto", "tel")
    private val ZOOM_SCHEMES = setOf("zoommtg", "zoomus")

    private val SCHEME_PREFIX_REGEX = Regex("""^([A-Za-z][A-Za-z0-9+.-]*):""")
    private val CONTROL_CHAR_REGEX = Regex("""[\u0000-\u001F\u007F]""")
    private val SAFE_TEL_BODY_REGEX = Regex("""^[0-9+\-.() ]+$""")

    fun sanitizeAllowedUrl(
        rawUrl: String,
        kind: ExternalUrlKind = ExternalUrlKind.WEB_ONLY,
    ): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || CONTROL_CHAR_REGEX.containsMatchIn(trimmed)) return null

        val scheme = SCHEME_PREFIX_REGEX.find(trimmed)
            ?.groupValues?.getOrNull(1)
            ?.lowercase(Locale.ROOT)
            ?: return null

        val allowed = when (kind) {
            ExternalUrlKind.WEB_ONLY -> WEB_SCHEMES
            ExternalUrlKind.WEB_OR_CONTACT -> WEB_SCHEMES + CONTACT_SCHEMES
            ExternalUrlKind.ZOOM_MEETING -> WEB_SCHEMES + ZOOM_SCHEMES
        }
        if (scheme !in allowed) return null

        return when (scheme) {
            "https", "http" -> {
                val parsed = trimmed.toHttpUrlOrNull() ?: return null
                if (parsed.host.isBlank()) return null
                trimmed
            }

            "mailto" -> {
                val rest = trimmed.substringAfter(':', "").trim()
                if (rest.isEmpty() || !rest.contains('@')) return null
                trimmed
            }

            "tel" -> {
                val number = trimmed.substringAfter(':', "").trim()
                // Reject empty numbers, non-phone characters, and USSD characters (`*`, `#`)
                if (number.isEmpty() || !SAFE_TEL_BODY_REGEX.matches(number) || number.none { it.isDigit() }) {
                    return null
                }
                trimmed
            }

            "zoommtg", "zoomus" -> {
                val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
                val hasTarget = !uri.authority.isNullOrBlank() || !uri.schemeSpecificPart.isNullOrBlank()
                if (!hasTarget) return null
                trimmed
            }

            else -> null
        }
    }

    fun isWebScheme(url: String): Boolean {
        val trimmed = url.trim()
        val scheme = SCHEME_PREFIX_REGEX.find(trimmed)
            ?.groupValues?.getOrNull(1)
            ?.lowercase(Locale.ROOT)
        return scheme == "https" || scheme == "http"
    }
}

/**
 * Centralized Android external link launcher enforcing [ExternalUrlPolicy] before starting
 * Chrome Custom Tabs or `Intent.ACTION_VIEW`.
 */
object ExternalLinkOpener {

    fun openWebUrl(context: Context, url: String): Boolean {
        val safeUrl = ExternalUrlPolicy.sanitizeAllowedUrl(url, ExternalUrlKind.WEB_ONLY) ?: return false
        return launchWebUri(context, Uri.parse(safeUrl))
    }

    fun openContentLink(context: Context, url: String): Boolean {
        val safeUrl = ExternalUrlPolicy.sanitizeAllowedUrl(url, ExternalUrlKind.WEB_OR_CONTACT) ?: return false
        val uri = Uri.parse(safeUrl)
        if (!ExternalUrlPolicy.isWebScheme(safeUrl)) {
            return launchViewIntent(context, uri)
        }
        return launchWebUri(context, uri)
    }

    /**
     * Launches a validated Zoom meeting URL via `ACTION_VIEW` first so Android App Links or
     * native Zoom schemes open the Zoom app directly, falling back to Chrome Custom Tabs for web URLs.
     */
    fun openZoomMeetingUrl(context: Context, url: String): Boolean {
        val safeUrl = ExternalUrlPolicy.sanitizeAllowedUrl(url, ExternalUrlKind.ZOOM_MEETING) ?: return false
        val uri = Uri.parse(safeUrl)
        if (launchViewIntent(context, uri)) {
            return true
        }
        return if (ExternalUrlPolicy.isWebScheme(safeUrl)) {
            launchWebUri(context, uri)
        } else {
            false
        }
    }

    private fun launchWebUri(context: Context, uri: Uri): Boolean {
        val customTabLaunched = runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, uri)
        }.isSuccess
        if (customTabLaunched) return true
        return launchViewIntent(context, uri)
    }

    private fun launchViewIntent(context: Context, uri: Uri): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            context.startActivity(intent)
        }.isSuccess
    }
}
