package com.betterbgu.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ParsedCourse(
    val id: Long,
    val fullname: String,
    val shortname: String,
    val courseCategory: String,
    val viewUrl: String,
    val courseImage: String?,
    val isFavourite: Boolean,
    val teachers: List<String>,
    val startDate: Long,
    val endDate: Long,
    val visible: Boolean,
)

data class ParsedCoursesResponse(
    val courses: List<ParsedCourse>,
    val nextOffset: Int,
    val isError: Boolean = false,
    val errorCode: String? = null,
    val errorMessage: String? = null,
) {
    val isAuthError: Boolean
        get() = isError && (
            errorCode.equals("servicerequireslogin", ignoreCase = true) ||
                errorCode.equals("invalidsesskey", ignoreCase = true) ||
                errorCode.equals("requireloginerror", ignoreCase = true) ||
                (errorMessage?.contains("sesskey", ignoreCase = true) == true) ||
                (errorMessage?.contains("not logged in", ignoreCase = true) == true)
            )
}

data class ParsedLecture(
    val id: Long,
    val courseId: Long,
    val title: String,
    val groupName: String,
    val durationText: String,
    val durationSeconds: Long,
    val lecturer: String,
    val createdDateText: String,
    val createdAtEpochMs: Long,
    val thumbnailUrl: String?,
    val viewUrl: String,
    val isDualStream: Boolean,
)

data class ParsedVideosPage(
    val lectures: List<ParsedLecture>,
    val maxPage: Int,
)

@Serializable
data class SubtitleTrack(
    val label: String,
    val kind: String = "subtitles",
    val srclang: String,
    val src: String,
    val isDefault: Boolean = false,
)

data class ResolvedVideoSources(
    val videoId: Long,
    val courseId: Long,
    val title: String,
    val courseName: String?,
    val primaryUrl: String,
    val dualUrl: String? = null,
    val isHls: Boolean = false,
    val isDualHls: Boolean = false,
    val posterUrl: String? = null,
    val subtitles: List<SubtitleTrack> = emptyList(),
) {
    val isDualStream: Boolean get() = !dualUrl.isNullOrBlank()

    fun isStreamHls(streamRole: String): Boolean {
        return if (streamRole.equals("DUAL", ignoreCase = true)) {
            isDualHls || dualUrl?.contains(".m3u8", ignoreCase = true) == true
        } else {
            isHls || primaryUrl.contains(".m3u8", ignoreCase = true)
        }
    }
}

/**
 * Pure Kotlin HTML & JSON parsers for BGU Moodle 4.5 (theme_bguacademi).
 * Zero Android dependencies so every parser is directly JVM unit-testable.
 */
object MoodleParsers {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val sesskeyRegex = Regex("""["']sesskey["']\s*:\s*["']([A-Za-z0-9_-]{6,32})["']""")
    private val cloudFrontMp4Regex = Regex("""https?://[A-Za-z0-9.-]+\.cloudfront\.net/[^"'\s<>]+\.mp4(?:\?[^"'\s<>]*)?""")
    private val genericMp4Regex = Regex("""https?://[^"'\s<>]+\.mp4(?:\?[^"'\s<>]*)?""")
    private val hlsM3u8Regex = Regex("""https?://[^"'\s<>]+\.m3u8(?:\?[^"'\s<>]*)?""")

    private val bguDateFormatters = listOf(
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
    )
    private val bguZoneId: ZoneId = runCatching { ZoneId.of("Asia/Jerusalem") }.getOrElse { ZoneId.of("UTC") }

    /**
     * Extracts `logintoken` from `/moodle/login/index.php`.
     */
    fun parseLoginToken(html: String): String? {
        val doc = Jsoup.parse(html)
        val fromForm = doc.selectFirst("""form#login input[name="logintoken"]""")?.attr("value")
        if (!fromForm.isNullOrBlank()) return fromForm.trim()
        val fallback = doc.selectFirst("""input[name="logintoken"]""")?.attr("value")
        return fallback?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Extracts visible error message on `/moodle/login/index.php` after a failed login attempt.
     */
    fun extractLoginError(html: String): String? {
        val doc = Jsoup.parse(html)
        val candidates = listOf(
            ".loginerrors .alert",
            "#loginerrormessage",
            ".loginerrors",
            ".alert.alert-danger",
        )
        for (selector in candidates) {
            val text = doc.selectFirst(selector)?.text()?.trim()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    /**
     * Detects whether a response landed on `/login/index.php` or BGU's `/local/mydashboard/` guest mode.
     */
    fun isGuestOrLoginPage(finalUrl: String, html: String): Boolean {
        val lowerUrl = finalUrl.lowercase()
        if (lowerUrl.contains("/login/index.php")) return true

        val doc = Jsoup.parse(html)
        if (doc.selectFirst("""form#login input[name="logintoken"]""") != null) return true

        val hasLogoutLink = doc.selectFirst("""a[href*="logout.php"]""") != null
        val hasLoginInfoLink = doc.selectFirst(""".logininfo a[href*="login/index.php"]""") != null ||
            doc.selectFirst("""#usermenu a[href*="login/index.php"]""") != null

        if (hasLoginInfoLink && !hasLogoutLink) return true
        if (lowerUrl.contains("/local/mydashboard") && !hasLogoutLink) return true

        return false
    }

    /**
     * Extracts Moodle CSRF `sesskey` from inline `M.cfg` script, falling back to `a[href*="sesskey="]`.
     */
    fun parseSesskey(html: String): String? {
        val regexMatch = sesskeyRegex.find(html)?.groupValues?.getOrNull(1)
        if (!regexMatch.isNullOrBlank()) return regexMatch

        val doc = Jsoup.parse(html)
        val anchors = doc.select("""a[href*="sesskey="]""")
        for (anchor in anchors) {
            val href = anchor.attr("href")
            val extracted = extractQueryParam(href, "sesskey")
            if (!extracted.isNullOrBlank()) return extracted
        }
        return null
    }

    /**
     * Parses both BGU custom `block_mycourses_get_enrolled_courses_by_timeline_classification`
     * (including nested `coursesteachers` JSON string) and standard Moodle core
     * `core_course_get_enrolled_courses_by_timeline_classification` AJAX responses.
     */
    fun parseCoursesAjaxResponse(rawJson: String): ParsedCoursesResponse {
        val root = json.parseToJsonElement(rawJson)
        val firstEntry: JsonObject = when (root) {
            is JsonArray -> root.firstOrNull()?.jsonObject
                ?: return ParsedCoursesResponse(emptyList(), 0, isError = true, errorMessage = "Empty AJAX response")
            is JsonObject -> root
            else -> return ParsedCoursesResponse(emptyList(), 0, isError = true, errorMessage = "Unexpected JSON type")
        }

        val isError = firstEntry["error"]?.jsonPrimitive?.booleanOrNull == true
        if (isError) {
            val exceptionObj = firstEntry["exception"] as? JsonObject
            val errorCode = exceptionObj?.get("errorcode")?.jsonPrimitive?.contentOrNull
                ?: firstEntry["errorcode"]?.jsonPrimitive?.contentOrNull
            val message = exceptionObj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: firstEntry["message"]?.jsonPrimitive?.contentOrNull
                ?: "Moodle AJAX error"
            return ParsedCoursesResponse(
                courses = emptyList(),
                nextOffset = 0,
                isError = true,
                errorCode = errorCode,
                errorMessage = message,
            )
        }

        val dataObj = firstEntry["data"] as? JsonObject
            ?: return ParsedCoursesResponse(emptyList(), 0, isError = true, errorMessage = "Missing data object")

        val teachersMap = parseCourseTeachers(dataObj["coursesteachers"])
        val nextOffset = dataObj["nextoffset"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0
        val coursesArray = dataObj["courses"] as? JsonArray ?: JsonArray(emptyList())

        val courses = coursesArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val fullname = obj["fullname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val shortname = obj["shortname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val courseCategory = obj["coursecategory"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val viewUrl = obj["viewurl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val courseImage = obj["courseimage"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val isFavourite = obj["isfavourite"]?.jsonPrimitive?.booleanOrNull ?: false
            val startDate = obj["startdate"]?.jsonPrimitive?.longOrNull ?: 0L
            val endDate = obj["enddate"]?.jsonPrimitive?.longOrNull ?: 0L
            val visible = obj["visible"]?.jsonPrimitive?.booleanOrNull ?: true
            val teachers = teachersMap[id].orEmpty()

            ParsedCourse(
                id = id,
                fullname = fullname,
                shortname = shortname,
                courseCategory = courseCategory,
                viewUrl = viewUrl,
                courseImage = courseImage,
                isFavourite = isFavourite,
                teachers = teachers,
                startDate = startDate,
                endDate = endDate,
                visible = visible,
            )
        }

        return ParsedCoursesResponse(
            courses = courses,
            nextOffset = nextOffset,
            isError = false,
        )
    }

    /**
     * Defensively parses `coursesteachers`, which BGU Moodle returns as a JSON-encoded string inside `data`.
     */
    fun parseCourseTeachers(element: JsonElement?): Map<Long, List<String>> {
        if (element == null) return emptyMap()
        val parsedRoot: JsonElement = when (element) {
            is JsonPrimitive -> {
                val raw = element.contentOrNull?.trim()
                if (raw.isNullOrEmpty()) return emptyMap()
                runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyMap()
            }
            else -> element
        }

        val entries = parsedRoot as? JsonArray ?: return emptyMap()
        val result = mutableMapOf<Long, List<String>>()

        for (item in entries) {
            val obj = item as? JsonObject ?: continue
            val courseId = obj["courseid"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: obj["courseid"]?.jsonPrimitive?.longOrNull
                ?: continue
            val teachersField = obj["teachers"] ?: continue

            val teacherObjs: List<JsonObject> = when (teachersField) {
                is JsonObject -> teachersField.values.mapNotNull { it as? JsonObject }
                is JsonArray -> teachersField.mapNotNull { it as? JsonObject }
                else -> emptyList()
            }

            val names = teacherObjs.mapNotNull { teacher ->
                val first = teacher["firstname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val last = teacher["lastname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val full = listOf(first, last).filter { it.isNotEmpty() }.joinToString(" ")
                full.takeIf { it.isNotEmpty() }
            }.distinct()

            if (names.isNotEmpty()) {
                result[courseId] = names
            }
        }
        return result
    }

    /**
     * Parses `blocks/video/videoslist.php?courseid=<cid>&page=<p>` table rows (`c0..c5`)
     * and discovers max pagination page index from `nav.pagination` / `.paging`.
     */
    fun parseVideosListPage(html: String, baseUrl: String, fallbackCourseId: Long): ParsedVideosPage {
        val doc = Jsoup.parse(html, baseUrl)
        val rows = doc.select("table.generaltable tbody tr")
        val lectures = mutableListOf<ParsedLecture>()

        for (row in rows) {
            val c0 = row.selectFirst("td.cell.c0") ?: row.select("td").getOrNull(0) ?: continue
            val videoLink = c0.selectFirst("""a[href*="viewvideo.php"]""")
                ?: row.selectFirst("""a[href*="viewvideo.php"]""")
                ?: continue

            val rawHref = videoLink.attr("abs:href").ifBlank { resolveUrl(baseUrl, videoLink.attr("href")) }
            val videoId = extractQueryParam(rawHref, "id")?.toLongOrNull() ?: continue
            val courseId = extractQueryParam(rawHref, "courseid")?.toLongOrNull() ?: fallbackCourseId

            val isDualFromHref = extractQueryParam(rawHref, "dual") == "1"
            val isDualFromIcon = c0.selectFirst("""img[src*="icondual"]""") != null
            val isDualStream = isDualFromHref || isDualFromIcon

            val thumbImg = c0.selectFirst("""img[src*="thumb.php"], img[data-src*="thumb.php"]""")
                ?: c0.select("img").firstOrNull { img ->
                    val s = img.attr("src").ifBlank { img.attr("data-src") }
                    s.isNotBlank() && !s.contains("icondual", ignoreCase = true)
                }
            val parsedThumbUrl = thumbImg?.let { img ->
                img.attr("abs:src")
                    .ifBlank { img.attr("abs:data-src") }
                    .ifBlank { resolveUrl(baseUrl, img.attr("src").ifBlank { img.attr("data-src") }) }
            }?.takeIf { it.isNotBlank() }
            val thumbUrl = parsedThumbUrl ?: resolveUrl(baseUrl, "/moodle/local/video_directory/thumb.php?id=$videoId")
                .takeIf { it.startsWith("http") }

            val cells = row.select("td")
            val title = (row.selectFirst("td.cell.c1") ?: cells.getOrNull(1))?.text()?.trim().orEmpty()
                .ifBlank { videoLink.text().trim() }
            val groupName = (row.selectFirst("td.cell.c2") ?: cells.getOrNull(2))?.text()?.trim().orEmpty()
            val durationText = (row.selectFirst("td.cell.c3") ?: cells.getOrNull(3))?.text()?.trim().orEmpty()
            val lecturer = (row.selectFirst("td.cell.c4") ?: cells.getOrNull(4))?.text()?.trim().orEmpty()
            val createdDateText = (row.selectFirst("td.cell.c5") ?: cells.getOrNull(5))?.text()?.trim().orEmpty()

            lectures.add(
                ParsedLecture(
                    id = videoId,
                    courseId = courseId,
                    title = title.ifBlank { "Lecture #$videoId" },
                    groupName = groupName,
                    durationText = durationText,
                    durationSeconds = parseDurationToSeconds(durationText),
                    lecturer = lecturer,
                    createdDateText = createdDateText,
                    createdAtEpochMs = parseBguDateToEpochMs(createdDateText),
                    thumbnailUrl = thumbUrl,
                    viewUrl = rawHref,
                    isDualStream = isDualStream,
                ),
            )
        }

        val pageLinks = doc.select("""nav.pagination a[href*="page="], .paging a[href*="page="]""")
        var maxPage = 0
        for (link in pageLinks) {
            val pageNum = extractQueryParam(link.attr("href"), "page")?.toIntOrNull()
            if (pageNum != null && pageNum > maxPage) {
                maxPage = pageNum
            }
        }

        return ParsedVideosPage(lectures = lectures, maxPage = maxPage)
    }

    /**
     * Parses `blocks/video/viewvideo.php` (single-stream MP4, HLS `.m3u8`, or dual-stream `#player-base` + `#player-dual`)
     * along with authenticated `subs.php` WebVTT `<track>` elements.
     */
    fun parseVideoPlaybackPage(
        html: String,
        baseUrl: String,
        videoId: Long,
        courseId: Long,
    ): ResolvedVideoSources? {
        val doc = Jsoup.parse(html, baseUrl)

        val title = doc.selectFirst("""#region-main div[role="main"] > h3""")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("#region-main h3")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("h3")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Lecture #$videoId"

        val courseName = doc.selectFirst("""nav[aria-label="Breadcrumb"] a[href*="course/view.php"]""")
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val subtitles = extractSubtitles(doc, baseUrl)

        // Check for dual-stream players (#player-base + #player-dual or .dual-resize-container)
        val baseVideo = doc.selectFirst("video#player-base") ?: doc.selectFirst("#player-base video")
        val dualVideo = doc.selectFirst("video#player-dual") ?: doc.selectFirst("#player-dual video")

        if (baseVideo != null && dualVideo != null) {
            val primarySource = extractVideoSource(baseVideo, baseUrl)
            val secondarySource = extractVideoSource(dualVideo, baseUrl)
            if (primarySource != null) {
                val poster = baseVideo.attr("abs:poster").ifBlank { resolveUrl(baseUrl, baseVideo.attr("poster")) }
                    .takeIf { it.isNotBlank() }
                return ResolvedVideoSources(
                    videoId = videoId,
                    courseId = courseId,
                    title = title,
                    courseName = courseName,
                    primaryUrl = primarySource.first,
                    dualUrl = secondarySource?.first,
                    isHls = primarySource.second,
                    isDualHls = secondarySource?.second == true,
                    posterUrl = poster,
                    subtitles = subtitles,
                )
            }
        }

        // Check dual-resize-container with 2 video tags
        val dualContainer = doc.selectFirst(".dual-resize-container")
        if (dualContainer != null) {
            val videos = dualContainer.select("video")
            if (videos.size >= 2) {
                val primarySource = extractVideoSource(videos[0], baseUrl)
                val secondarySource = extractVideoSource(videos[1], baseUrl)
                if (primarySource != null) {
                    val poster = videos[0].attr("abs:poster").ifBlank { resolveUrl(baseUrl, videos[0].attr("poster")) }
                        .takeIf { it.isNotBlank() }
                    return ResolvedVideoSources(
                        videoId = videoId,
                        courseId = courseId,
                        title = title,
                        courseName = courseName,
                        primaryUrl = primarySource.first,
                        dualUrl = secondarySource?.first,
                        isHls = primarySource.second,
                        isDualHls = secondarySource?.second == true,
                        posterUrl = poster,
                        subtitles = subtitles,
                    )
                }
            }
        }

        // Single-stream player (#my-player or first <video>)
        val mainVideo = doc.selectFirst("video#my-player")
            ?: doc.selectFirst("#my-player video")
            ?: doc.selectFirst("video")

        if (mainVideo != null) {
            val source = extractVideoSource(mainVideo, baseUrl)
            if (source != null) {
                val poster = mainVideo.attr("abs:poster").ifBlank { resolveUrl(baseUrl, mainVideo.attr("poster")) }
                    .takeIf { it.isNotBlank() }
                return ResolvedVideoSources(
                    videoId = videoId,
                    courseId = courseId,
                    title = title,
                    courseName = courseName,
                    primaryUrl = source.first,
                    dualUrl = null,
                    isHls = source.second,
                    posterUrl = poster,
                    subtitles = subtitles,
                )
            }
        }

        // Fallback: scan inline <script> tags, preferring MP4 over streaming-only HLS m3u8
        val scriptsContent = doc.select("script").joinToString("\n") { it.data() }
        val mp4Match = cloudFrontMp4Regex.find(scriptsContent)?.value
            ?: genericMp4Regex.find(scriptsContent)?.value
        if (!mp4Match.isNullOrBlank()) {
            return ResolvedVideoSources(
                videoId = videoId,
                courseId = courseId,
                title = title,
                courseName = courseName,
                primaryUrl = mp4Match,
                isHls = false,
                subtitles = subtitles,
            )
        }
        val hlsMatch = hlsM3u8Regex.find(scriptsContent)?.value
        if (!hlsMatch.isNullOrBlank()) {
            return ResolvedVideoSources(
                videoId = videoId,
                courseId = courseId,
                title = title,
                courseName = courseName,
                primaryUrl = hlsMatch,
                isHls = true,
                subtitles = subtitles,
            )
        }

        return null
    }

    private fun extractVideoSource(videoElement: org.jsoup.nodes.Element, baseUrl: String): Pair<String, Boolean>? {
        val sources = videoElement.select("source")
        // Prefer MP4 if available, otherwise HLS or first source
        val mp4Source = sources.firstOrNull { src ->
            val type = src.attr("type").lowercase()
            val url = src.attr("src")
            url.isNotBlank() && (type.contains("mp4") || url.contains(".mp4", ignoreCase = true))
        }
        if (mp4Source != null) {
            val url = mp4Source.attr("abs:src").ifBlank { resolveUrl(baseUrl, mp4Source.attr("src")) }
            if (url.isNotBlank()) return url to false
        }

        val hlsSource = sources.firstOrNull { src ->
            val type = src.attr("type").lowercase()
            val url = src.attr("src")
            url.isNotBlank() && (
                type.contains("mpegurl", ignoreCase = true) ||
                    url.contains(".m3u8", ignoreCase = true)
                )
        }
        if (hlsSource != null) {
            val url = hlsSource.attr("abs:src").ifBlank { resolveUrl(baseUrl, hlsSource.attr("src")) }
            if (url.isNotBlank()) return url to true
        }

        val anySource = sources.firstOrNull { it.attr("src").isNotBlank() }
        if (anySource != null) {
            val url = anySource.attr("abs:src").ifBlank { resolveUrl(baseUrl, anySource.attr("src")) }
            val isHls = anySource.attr("type").contains("mpegurl", ignoreCase = true) ||
                url.contains(".m3u8", ignoreCase = true)
            if (url.isNotBlank()) return url to isHls
        }

        val directSrc = videoElement.attr("abs:src").ifBlank { resolveUrl(baseUrl, videoElement.attr("src")) }
        if (directSrc.isNotBlank()) {
            val isHls = directSrc.contains(".m3u8", ignoreCase = true)
            return directSrc to isHls
        }
        return null
    }

    private fun extractSubtitles(doc: org.jsoup.nodes.Document, baseUrl: String): List<SubtitleTrack> {
        val tracks = doc.select("video track, track")
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<SubtitleTrack>()

        for (track in tracks) {
            val rawSrc = track.attr("src").trim()
            if (rawSrc.isEmpty()) continue
            val resolvedSrc = track.attr("abs:src").ifBlank { resolveUrl(baseUrl, rawSrc) }
            if (resolvedSrc.isBlank() || !seen.add(resolvedSrc)) continue

            val srclang = track.attr("srclang").trim().ifBlank {
                extractQueryParam(resolvedSrc, "language") ?: "he"
            }
            val label = track.attr("label").trim().ifBlank { srclang.uppercase() }
            val kind = track.attr("kind").trim().ifBlank { "subtitles" }
            val isDefault = track.hasAttr("default")

            result.add(
                SubtitleTrack(
                    label = label,
                    kind = kind,
                    srclang = srclang,
                    src = resolvedSrc,
                    isDefault = isDefault,
                ),
            )
        }
        return result
    }

    fun parseDurationToSeconds(durationText: String): Long {
        val trimmed = durationText.trim()
        if (trimmed.isEmpty()) return 0L
        val parts = trimmed.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            2 -> parts[0] * 60L + parts[1]
            1 -> parts[0]
            else -> 0L
        }
    }

    fun parseBguDateToEpochMs(dateText: String): Long {
        val trimmed = dateText.trim()
        if (trimmed.isEmpty()) return 0L
        for (formatter in bguDateFormatters) {
            val parsed = runCatching {
                LocalDateTime.parse(trimmed, formatter).atZone(bguZoneId).toInstant().toEpochMilli()
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return 0L
    }

    fun extractQueryParam(urlOrHref: String, paramName: String): String? {
        val queryStart = urlOrHref.indexOf('?')
        if (queryStart == -1) return null
        val fragmentStart = urlOrHref.indexOf('#', startIndex = queryStart)
        val query = if (fragmentStart == -1) {
            urlOrHref.substring(queryStart + 1)
        } else {
            urlOrHref.substring(queryStart + 1, fragmentStart)
        }
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            if (key == paramName) {
                val rawValue = if (idx >= 0) pair.substring(idx + 1) else ""
                return runCatching {
                    URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
                }.getOrDefault(rawValue)
            }
        }
        return null
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        val trimmed = relativeOrAbsolute.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching {
            URI(baseUrl).resolve(trimmed).toString()
        }.getOrDefault(trimmed)
    }
}
