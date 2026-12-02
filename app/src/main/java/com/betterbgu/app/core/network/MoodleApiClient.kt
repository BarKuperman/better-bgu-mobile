package com.betterbgu.app.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

enum class CourseClassification(val apiValue: String) {
    IN_PROGRESS("inprogress"),
    FAVOURITES("favourites"),
    ALL("all"),
}

/**
 * High-level authenticated BGU Moodle API client.
 * - Enrolled courses via `block_mycourses` JSON AJAX (with standard `core_course` fallback).
 * - Multi-page `videoslist.php` crawler with bounded concurrency (3).
 * - Playback source + `subs.php` WebVTT resolver from `viewvideo.php`.
 */
class MoodleApiClient(
    private val httpClient: OkHttpClient,
    private val authManager: MoodleAuthManager,
    val baseUrl: String = MoodleHttpClient.BASE_URL,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchCourses(classification: CourseClassification): List<ParsedCourse> {
        return authManager.executeAuthenticated { sesskey ->
            val primary = fetchCoursesWithMethod(
                sesskey = sesskey,
                methodName = METHOD_BLOCK_MYCOURSES,
                classification = classification.apiValue,
                customFieldValue = "category-0",
            )
            when (primary) {
                is AuthCallOutcome.SessionExpired -> return@executeAuthenticated AuthCallOutcome.SessionExpired
                is AuthCallOutcome.Success -> {
                    val parsed = primary.value
                    if (!parsed.isError) {
                        return@executeAuthenticated AuthCallOutcome.Success(parsed.courses)
                    }
                    if (parsed.isAuthError) {
                        return@executeAuthenticated AuthCallOutcome.SessionExpired
                    }
                    // Fallback to standard Moodle core endpoint if custom block fails
                    val fallback = fetchCoursesWithMethod(
                        sesskey = sesskey,
                        methodName = METHOD_CORE_COURSES,
                        classification = classification.apiValue,
                        customFieldValue = "",
                    )
                    when (fallback) {
                        is AuthCallOutcome.SessionExpired -> AuthCallOutcome.SessionExpired
                        is AuthCallOutcome.Success -> {
                            if (fallback.value.isAuthError) {
                                AuthCallOutcome.SessionExpired
                            } else if (fallback.value.isError) {
                                throw IOException(fallback.value.errorMessage ?: "Failed to load courses")
                            } else {
                                AuthCallOutcome.Success(fallback.value.courses)
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetchCoursesWithMethod(
        sesskey: String,
        methodName: String,
        classification: String,
        customFieldValue: String,
    ): AuthCallOutcome<ParsedCoursesResponse> = withContext(Dispatchers.IO) {
        val url = "$normalizedBaseUrl/lib/ajax/service.php?sesskey=$sesskey&info=$methodName"
        val payload = buildJsonArray {
            add(
                buildJsonObject {
                    put("index", 0)
                    put("methodname", methodName)
                    put(
                        "args",
                        buildJsonObject {
                            put("offset", 0)
                            put("limit", 0)
                            put("classification", classification)
                            put("sort", "fullname")
                            put("customfieldname", "")
                            put("customfieldvalue", customFieldValue)
                        },
                    )
                },
            )
        }.toString()

        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            val finalUrl = response.request.url.toString()
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                if (response.code == 401 || response.code == 403) {
                    return@use AuthCallOutcome.SessionExpired
                }
                throw IOException("Course AJAX failed (HTTP ${response.code})")
            }
            val trimmed = body.trimStart()
            if (trimmed.startsWith("<") && MoodleParsers.isGuestOrLoginPage(finalUrl, body)) {
                return@use AuthCallOutcome.SessionExpired
            }
            val parsed = runCatching { MoodleParsers.parseCoursesAjaxResponse(body) }
                .getOrElse {
                    return@use AuthCallOutcome.Success(
                        ParsedCoursesResponse(
                            courses = emptyList(),
                            nextOffset = 0,
                            isError = true,
                            errorMessage = "Malformed AJAX JSON: ${it.message}",
                        ),
                    )
                }
            AuthCallOutcome.Success(parsed)
        }
    }

    /**
     * Fetches page 0 of `blocks/video/videoslist.php?courseid=<courseId>`, discovers `maxPage`
     * from `nav.pagination`, then fetches pages `1..maxPage` concurrently with bounded concurrency = 3.
     * Deduplicates by lecture ID while preserving server newest-first order.
     */
    suspend fun fetchAllCourseVideos(courseId: Long): List<ParsedLecture> = coroutineScope {
        val firstPage = fetchVideosPage(courseId = courseId, page = 0)
        if (firstPage.maxPage <= 0) {
            return@coroutineScope deduplicatePreservingOrder(firstPage.lectures)
        }

        val semaphore = Semaphore(permits = MAX_PAGE_CONCURRENCY)
        val remainingPages = (1..firstPage.maxPage).map { pageIndex ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    fetchVideosPage(courseId = courseId, page = pageIndex)
                }
            }
        }.awaitAll()

        val combined = buildList {
            addAll(firstPage.lectures)
            remainingPages.forEach { addAll(it.lectures) }
        }
        deduplicatePreservingOrder(combined)
    }

    private suspend fun fetchVideosPage(courseId: Long, page: Int): ParsedVideosPage {
        val url = "$normalizedBaseUrl/blocks/video/videoslist.php?courseid=$courseId&page=$page"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch course videos page $page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleParsers.parseVideosListPage(
                            html = html,
                            baseUrl = finalUrl,
                            fallbackCourseId = courseId,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Resolves direct CloudFront MP4 / HLS stream URLs (both primary & dual if `isDual=true`)
     * and authenticated `subs.php` WebVTT tracks from `viewvideo.php`.
     */
    suspend fun resolveVideoSources(
        videoId: Long,
        courseId: Long,
        isDual: Boolean,
        customViewUrl: String? = null,
    ): ResolvedVideoSources {
        val url = if (!customViewUrl.isNullOrBlank()) {
            customViewUrl
        } else {
            buildString {
                append("$normalizedBaseUrl/blocks/video/viewvideo.php?id=$videoId&courseid=$courseId&type=2")
                if (isDual) append("&dual=1")
            }
        }

        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to load lecture page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    val resolved = MoodleParsers.parseVideoPlaybackPage(
                        html = html,
                        baseUrl = finalUrl,
                        videoId = videoId,
                        courseId = courseId,
                    ) ?: throw IOException("Could not find playable video source on lecture page")
                    AuthCallOutcome.Success(resolved)
                }
            }
        }
    }

    private fun deduplicatePreservingOrder(lectures: List<ParsedLecture>): List<ParsedLecture> {
        val seen = LinkedHashMap<Long, ParsedLecture>(lectures.size)
        for (lecture in lectures) {
            seen.putIfAbsent(lecture.id, lecture)
        }
        return seen.values.toList()
    }

    companion object {
        private const val MAX_PAGE_CONCURRENCY = 3
        const val METHOD_BLOCK_MYCOURSES = "block_mycourses_get_enrolled_courses_by_timeline_classification"
        const val METHOD_CORE_COURSES = "core_course_get_enrolled_courses_by_timeline_classification"
    }
}
