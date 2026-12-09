package com.betterbgu.app.core.network

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ZoomMeetingState {
    LIVE,
    STARTING_SOON,
    TODAY,
    UPCOMING,
    PAST,
    UNSCHEDULED,
}

data class ParsedZoomMeeting(
    val id: String,
    val courseId: Long,
    val cmId: Long,
    val activityName: String,
    val activityUrl: String,
    val topic: String,
    val host: String,
    val startTimeText: String,
    val startTimeEpochMs: Long,
    val modeText: String,
    val durationMinutes: Int,
    val joinUrl: String,
    val sortOrder: Int,
)

data class ParsedZoomActivityPage(
    val cmId: Long,
    val activityName: String,
    val activityUrl: String,
    val meetings: List<ParsedZoomMeeting>,
)

/**
 * Pure JVM parser & formatting helpers for BGU Moodle's custom `/mod/zoom/view.php` page
 * and direct `zoom.us` external URL course modules. Zero Android dependencies.
 */
object MoodleZoomParsers {

    val BGU_TIMEZONE: TimeZone = TimeZone.getTimeZone("Asia/Jerusalem")

    private val whitespaceRegex = Regex("\\s+")
    private val leadingIntRegex = Regex("(\\d+)")
    private val zoomMeetingIdRegex = Regex("/(?:j|w|s)/(\\d{9,12})(?:[/?#]|$)", RegexOption.IGNORE_CASE)
    private val copyClipboardUrlRegex = Regex(
        """copyClipboard\s*\([^,]*,\s*['"](https?://[^'"]+)['"]""",
        RegexOption.IGNORE_CASE,
    )
    private val inlineZoomUrlRegex = Regex(
        """https?://[a-zA-Z0-9.-]*zoom\.us/[^\s'"<>]+""",
        RegexOption.IGNORE_CASE,
    )

    private val startTimePatterns = listOf(
        "dd-MM-yyyy HH:mm",
        "dd-MM-yyyy HH:mm:ss",
        "dd/MM/yyyy HH:mm",
        "dd/MM/yyyy HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "dd.MM.yyyy HH:mm",
    )

    fun parseZoomViewPage(
        html: String,
        courseId: Long,
        cmId: Long,
        fallbackActivityName: String = "Zoom Links",
        activityUrl: String = "${MoodleHttpClient.BASE_URL}/mod/zoom/view.php?id=$cmId",
        baseUrl: String = MoodleHttpClient.BASE_URL,
    ): ParsedZoomActivityPage {
        val doc = Jsoup.parse(html, baseUrl)
        val headingName = doc.selectFirst(".page-header-headings h1, #page-header h1")
            ?.text()
            ?.let(::cleanCellText)
            .orEmpty()
        val resolvedActivityName = headingName.ifBlank {
            cleanCellText(fallbackActivityName).ifBlank { "Zoom Links" }
        }

        val meetingsTable = doc.selectFirst("#Meetings table")
            ?: doc.selectFirst("[role=main] table.generaltable")
            ?: doc.selectFirst("table.generaltable.mod_index")

        if (meetingsTable == null) {
            return ParsedZoomActivityPage(
                cmId = cmId,
                activityName = resolvedActivityName,
                activityUrl = activityUrl,
                meetings = emptyList(),
            )
        }

        val rows = meetingsTable.select("tbody tr")
        val meetings = mutableListOf<ParsedZoomMeeting>()
        var sortOrder = 0

        for (row in rows) {
            val cells = row.select("> td")
            if (cells.isEmpty()) continue

            val topicCell = row.selectFirst("td.c0") ?: cells.getOrNull(0)
            val hostCell = row.selectFirst("td.c1") ?: cells.getOrNull(1)
            val startCell = row.selectFirst("td.c2") ?: cells.getOrNull(2)
            val modeCell = row.selectFirst("td.c3") ?: cells.getOrNull(3)
            val durationCell = row.selectFirst("td.c4") ?: cells.getOrNull(4)
            val actionCell = row.selectFirst("td.c5") ?: cells.getOrNull(5) ?: cells.lastOrNull()

            val topic = cleanCellText(topicCell?.text().orEmpty())
            val host = cleanCellText(hostCell?.text().orEmpty())
            val startTimeText = cleanCellText(startCell?.text().orEmpty())
            val modeText = cleanCellText(modeCell?.text().orEmpty())
            val durationMinutes = parseDurationMinutes(durationCell?.text().orEmpty())
            val joinUrl = extractJoinUrl(actionCell, row, baseUrl)

            // Skip empty/placeholder rows (e.g. "No upcoming meetings" colspan row without a link)
            if (joinUrl.isBlank() && (topic.isBlank() || cells.size == 1)) {
                continue
            }

            val startTimeEpochMs = parseStartTimeEpochMs(startTimeText)
            val stableId = buildStableMeetingId(
                courseId = courseId,
                cmId = cmId,
                sortOrder = sortOrder,
                topic = topic,
                startTimeText = startTimeText,
                joinUrl = joinUrl,
            )

            meetings += ParsedZoomMeeting(
                id = stableId,
                courseId = courseId,
                cmId = cmId,
                activityName = resolvedActivityName,
                activityUrl = activityUrl,
                topic = topic.ifBlank { resolvedActivityName },
                host = host,
                startTimeText = startTimeText,
                startTimeEpochMs = startTimeEpochMs,
                modeText = modeText,
                durationMinutes = durationMinutes,
                joinUrl = joinUrl,
                sortOrder = sortOrder++,
            )
        }

        return ParsedZoomActivityPage(
            cmId = cmId,
            activityName = resolvedActivityName,
            activityUrl = activityUrl,
            meetings = meetings,
        )
    }

    fun parseStartTimeEpochMs(
        rawText: String,
        timeZone: TimeZone = BGU_TIMEZONE,
    ): Long {
        val cleaned = cleanCellText(rawText)
        if (cleaned.isBlank()) return 0L

        for (pattern in startTimePatterns) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                this.timeZone = timeZone
                isLenient = false
            }
            val parsed = runCatching { sdf.parse(cleaned)?.time }.getOrNull()
            if (parsed != null && parsed > 0L) {
                return parsed
            }
        }
        return 0L
    }

    fun parseDurationMinutes(rawText: String): Int {
        val match = leadingIntRegex.find(cleanCellText(rawText)) ?: return 0
        return match.groupValues[1].toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    fun classifyMeetingState(
        startTimeEpochMs: Long,
        durationMinutes: Int,
        nowMs: Long,
        timeZone: TimeZone = BGU_TIMEZONE,
    ): ZoomMeetingState {
        if (startTimeEpochMs <= 0L) return ZoomMeetingState.UNSCHEDULED
        val effectiveDurationMin = if (durationMinutes > 0) durationMinutes else 60
        val endMs = startTimeEpochMs + effectiveDurationMin * 60_000L

        if (nowMs in startTimeEpochMs..endMs) return ZoomMeetingState.LIVE
        if (nowMs > endMs) return ZoomMeetingState.PAST
        if (startTimeEpochMs - nowMs <= 30L * 60_000L) return ZoomMeetingState.STARTING_SOON

        val startCal = Calendar.getInstance(timeZone).apply { timeInMillis = startTimeEpochMs }
        val nowCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val isSameDay = startCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
            startCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
        return if (isSameDay) ZoomMeetingState.TODAY else ZoomMeetingState.UPCOMING
    }

    fun formatDuration(durationMinutes: Int): String {
        if (durationMinutes <= 0) return ""
        val hours = durationMinutes / 60
        val mins = durationMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            else -> "${mins}m"
        }
    }

    fun formatMeetingTimeRange(
        startTimeEpochMs: Long,
        durationMinutes: Int,
        fallbackText: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (startTimeEpochMs <= 0L) return fallbackText
        val dayFmt = SimpleDateFormat("EEE, d MMM", Locale.US).apply { this.timeZone = timeZone }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply { this.timeZone = timeZone }
        val dayPart = dayFmt.format(Date(startTimeEpochMs))
        val startPart = timeFmt.format(Date(startTimeEpochMs))
        return if (durationMinutes > 0) {
            val endMs = startTimeEpochMs + durationMinutes * 60_000L
            val endPart = timeFmt.format(Date(endMs))
            "$dayPart · $startPart–$endPart"
        } else {
            "$dayPart · $startPart"
        }
    }

    fun formatMeetingCountdown(
        startTimeEpochMs: Long,
        durationMinutes: Int,
        nowMs: Long,
    ): String {
        if (startTimeEpochMs <= 0L) return ""
        val effectiveDurationMin = if (durationMinutes > 0) durationMinutes else 60
        val endMs = startTimeEpochMs + effectiveDurationMin * 60_000L
        if (nowMs in startTimeEpochMs..endMs) return "Live now"
        if (nowMs > endMs) return "Ended"

        val diffMs = startTimeEpochMs - nowMs
        val totalMinutes = (diffMs / 60_000L).coerceAtLeast(1L)
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val mins = totalMinutes % 60L

        return when {
            days >= 1L -> if (hours > 0L) "in ${days}d ${hours}h" else "in ${days}d"
            hours >= 1L -> if (mins > 0L) "in ${hours}h ${mins}m" else "in ${hours}h"
            else -> "in ${totalMinutes}m"
        }
    }

    fun isDirectZoomUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isBlank()) return false
        val host = runCatching { URI(raw).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return host == "zoom.us" || host.endsWith(".zoom.us")
    }

    /**
     * Identifies `mod_url` course modules that point directly to Zoom (not BGU's `mod_zoom` table).
     */
    fun isDirectZoomCourseModule(
        modName: String,
        name: String,
        destinationUrl: String?,
        moduleViewUrl: String?,
    ): Boolean {
        if (!modName.equals("url", ignoreCase = true)) return false
        if (isDirectZoomUrl(destinationUrl) || isDirectZoomUrl(moduleViewUrl)) return true
        // Fallback when course page came from HTML scraping (where mod_url destinationUrl is not expanded)
        if (destinationUrl.isNullOrBlank() && !moduleViewUrl.isNullOrBlank()) {
            val lowerName = name.lowercase(Locale.US)
            return lowerName.contains("zoom") || name.contains("זום")
        }
        return false
    }

    fun extractZoomMeetingId(joinUrl: String): String? {
        val digits = zoomMeetingIdRegex.find(joinUrl)?.groupValues?.getOrNull(1) ?: return null
        return when (digits.length) {
            11 -> "${digits.substring(0, 3)} ${digits.substring(3, 7)} ${digits.substring(7, 11)}"
            10 -> "${digits.substring(0, 3)} ${digits.substring(3, 6)} ${digits.substring(6, 10)}"
            9 -> "${digits.substring(0, 3)} ${digits.substring(3, 6)} ${digits.substring(6, 9)}"
            else -> digits
        }
    }

    fun formatLinkPreview(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val host = uri.host.orEmpty()
            val path = uri.path.orEmpty().trimEnd('/')
            if (host.isNotBlank()) "$host$path" else trimmed.substringBefore('?')
        }.getOrElse {
            trimmed.substringBefore('?')
        }
    }

    private fun extractJoinUrl(
        actionCell: Element?,
        row: Element,
        baseUrl: String,
    ): String {
        fun findInElement(el: Element?): String? {
            if (el == null) return null
            val anchors = el.select("a[href]")
            val zoomAnchor = anchors.firstOrNull { a ->
                val resolved = resolveHref(a, baseUrl)
                isDirectZoomUrl(resolved)
            }
            if (zoomAnchor != null) return resolveHref(zoomAnchor, baseUrl)

            val httpAnchor = anchors.firstOrNull { a ->
                val resolved = resolveHref(a, baseUrl)
                resolved.startsWith("http://", ignoreCase = true) ||
                    resolved.startsWith("https://", ignoreCase = true)
            }
            if (httpAnchor != null) return resolveHref(httpAnchor, baseUrl)

            val onclickEl = el.selectFirst("[onclick]")
            val onclick = onclickEl?.attr("onclick").orEmpty()
            if (onclick.isNotBlank()) {
                copyClipboardUrlRegex.find(onclick)?.groupValues?.getOrNull(1)?.let { return it }
                inlineZoomUrlRegex.find(onclick)?.value?.let { return it }
            }
            return null
        }

        findInElement(actionCell)?.let { return it }
        // Fallback: look anywhere in the row for a Zoom URL
        val rowZoom = row.select("a[href]").firstOrNull { a ->
            isDirectZoomUrl(resolveHref(a, baseUrl))
        }
        if (rowZoom != null) return resolveHref(rowZoom, baseUrl)
        inlineZoomUrlRegex.find(row.html())?.value?.let { return it }
        return ""
    }

    private fun resolveHref(anchor: Element, baseUrl: String): String {
        val abs = anchor.attr("abs:href").trim()
        if (abs.isNotBlank()) return abs
        val raw = anchor.attr("href").trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            return raw
        }
        return runCatching {
            URI(baseUrl.trimEnd('/') + "/").resolve(raw).toString()
        }.getOrElse { raw }
    }

    private fun cleanCellText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.replace('\u00A0', ' ').replace(whitespaceRegex, " ").trim()
    }

    private fun buildStableMeetingId(
        courseId: Long,
        cmId: Long,
        sortOrder: Int,
        topic: String,
        startTimeText: String,
        joinUrl: String,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$topic|$startTimeText|$joinUrl".toByteArray(Charsets.UTF_8))
        val shortHash = digest.take(6).joinToString("") { "%02x".format(it) }
        return "${courseId}_${cmId}_${sortOrder}_$shortHash"
    }
}
