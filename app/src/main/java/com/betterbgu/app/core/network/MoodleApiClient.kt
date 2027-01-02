package com.betterbgu.app.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CourseClassification(val apiValue: String) {
    IN_PROGRESS("inprogress"),
    FAVOURITES("favourites"),
    ALL("all"),
}

data class CourseVideosPageChunk(
    val pageIndex: Int,
    val totalPages: Int,
    val pageLectures: List<ParsedLecture>,
    val loadedPagesCount: Int,
)

data class CourseVideosIncrementalResult(
    val lectures: List<ParsedLecture>,
    val isCompleteCatalog: Boolean,
)

/**
 * High-level authenticated BGU Moodle API client.
 * - Enrolled courses via `block_mycourses` JSON AJAX (with standard `core_course` fallback).
 * - Multi-page `videoslist.php` crawler with bounded concurrency (3).
 * - Playback source + `subs.php` WebVTT resolver from `viewvideo.php`.
 */
class MoodleApiClient(
    private val httpClient: OkHttpClient,
    private val authManager: MoodleAuthManager,
    private val mobileClient: MoodleMobileClient? = null,
    val baseUrl: String = MoodleHttpClient.BASE_URL,
    private val errorSink: ApiErrorSink? = null,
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
                if (MoodleMobileClient.isWafOrRateLimitResponse(response.code, body)) {
                    val wafErr = MoodleRestException(
                        endpoint = methodName,
                        httpStatus = response.code,
                        errorCode = "http_${response.code}",
                        message = "$methodName temporarily blocked by Moodle/Akamai rate limit (HTTP ${response.code}). Wait a few seconds and try again.",
                        responseSnippet = body,
                        isWafOrRateLimit = true,
                    )
                    errorSink?.record(
                        endpoint = methodName,
                        httpStatus = response.code,
                        errorCode = wafErr.errorCode,
                        errorMessage = wafErr.message,
                        requestSummary = "classification=$classification",
                        responseSnippet = body,
                        usedFallback = false,
                    )
                    throw wafErr
                }
                if (response.code == 401 || response.code == 403) {
                    return@use AuthCallOutcome.SessionExpired
                }
                val errMsg = "Course AJAX failed (HTTP ${response.code})"
                errorSink?.record(
                    endpoint = methodName,
                    httpStatus = response.code,
                    errorCode = "http_${response.code}",
                    errorMessage = errMsg,
                    requestSummary = "classification=$classification",
                    responseSnippet = body,
                    usedFallback = false,
                )
                throw IOException(errMsg)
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
     * Fetches page 0 of `blocks/video/videoslist.php?courseid=<courseId>`, immediately emits page 0
     * via [onPageLoaded], discovers `maxPage` from `nav.pagination`, then fetches pages `1..maxPage`
     * concurrently with bounded concurrency = 3 and invokes [onPageLoaded] as each page completes.
     * Returns the full deduplicated list in exact server newest-first page order (`0..maxPage`).
     */
    suspend fun fetchAllCourseVideos(
        courseId: Long,
        onPageLoaded: suspend (CourseVideosPageChunk) -> Unit = {},
    ): List<ParsedLecture> = coroutineScope {
        val firstPage = fetchVideosPage(courseId = courseId, page = 0)
        val totalPages = (firstPage.maxPage + 1).coerceAtLeast(1)
        val firstUnique = deduplicatePreservingOrder(firstPage.lectures)
        onPageLoaded(
            CourseVideosPageChunk(
                pageIndex = 0,
                totalPages = totalPages,
                pageLectures = firstUnique,
                loadedPagesCount = 1,
            ),
        )
        if (firstPage.maxPage <= 0) {
            return@coroutineScope firstUnique
        }

        val semaphore = Semaphore(permits = MAX_PAGE_CONCURRENCY)
        val loadedCounter = AtomicInteger(1)
        val callbackMutex = Mutex()
        val pagesByIndex = ConcurrentHashMap<Int, List<ParsedLecture>>()
        pagesByIndex[0] = firstUnique

        (1..firstPage.maxPage).map { pageIndex ->
            async(Dispatchers.IO) {
                val page = semaphore.withPermit {
                    fetchVideosPage(courseId = courseId, page = pageIndex)
                }
                val uniquePage = deduplicatePreservingOrder(page.lectures)
                pagesByIndex[pageIndex] = uniquePage
                callbackMutex.withLock {
                    val loadedSoFar = loadedCounter.incrementAndGet()
                    onPageLoaded(
                        CourseVideosPageChunk(
                            pageIndex = pageIndex,
                            totalPages = totalPages,
                            pageLectures = uniquePage,
                            loadedPagesCount = loadedSoFar,
                        ),
                    )
                }
            }
        }.awaitAll()

        val combined = buildList {
            for (pageIndex in 0..firstPage.maxPage) {
                pagesByIndex[pageIndex]?.let(::addAll)
            }
        }
        deduplicatePreservingOrder(combined)
    }

    /**
     * Incrementally fetches `blocks/video/videoslist.php?courseid=<courseId>` page-by-page starting
     * from page 0 (newest first), invoking [onPageLoaded] after each page and stopping as soon as
     * [shouldStopAfterPage] returns `true` (e.g. once already-cached lectures are reached).
     */
    suspend fun fetchCourseVideosIncremental(
        courseId: Long,
        shouldStopAfterPage: (CourseVideosPageChunk) -> Boolean,
        onPageLoaded: suspend (CourseVideosPageChunk) -> Unit = {},
    ): CourseVideosIncrementalResult {
        val firstPage = fetchVideosPage(courseId = courseId, page = 0)
        val totalPages = (firstPage.maxPage + 1).coerceAtLeast(1)
        val firstUnique = deduplicatePreservingOrder(firstPage.lectures)
        val firstChunk = CourseVideosPageChunk(
            pageIndex = 0,
            totalPages = totalPages,
            pageLectures = firstUnique,
            loadedPagesCount = 1,
        )
        onPageLoaded(firstChunk)
        if (firstPage.maxPage <= 0) {
            return CourseVideosIncrementalResult(
                lectures = firstUnique,
                isCompleteCatalog = true,
            )
        }
        if (shouldStopAfterPage(firstChunk)) {
            return CourseVideosIncrementalResult(
                lectures = firstUnique,
                isCompleteCatalog = false,
            )
        }

        val combined = firstUnique.toMutableList()
        var reachedEnd = false
        for (pageIndex in 1..firstPage.maxPage) {
            val page = fetchVideosPage(courseId = courseId, page = pageIndex)
            val uniquePage = deduplicatePreservingOrder(page.lectures)
            combined.addAll(uniquePage)
            val chunk = CourseVideosPageChunk(
                pageIndex = pageIndex,
                totalPages = totalPages,
                pageLectures = uniquePage,
                loadedPagesCount = pageIndex + 1,
            )
            onPageLoaded(chunk)
            if (pageIndex >= firstPage.maxPage) {
                reachedEnd = true
                break
            }
            if (shouldStopAfterPage(chunk)) {
                break
            }
        }
        return CourseVideosIncrementalResult(
            lectures = deduplicatePreservingOrder(combined),
            isCompleteCatalog = reachedEnd,
        )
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

    /**
     * Batch-discovers Announcements (`type == "news"`) forums for multiple courses in 1 REST call.
     * Logs failures to ApiErrorSink and returns null so callers can fall back to HTML if needed.
     */
    suspend fun fetchNewsForumsBatch(courseIds: List<Long>): Map<Long, ParsedForumInfo>? {
        val mobile = mobileClient ?: return null
        if (courseIds.isEmpty()) return emptyMap()
        return try {
            mobile.getNewsForumsByCourses(courseIds)
        } catch (e: Exception) {
            if (e is MoodleRestException && e.isWafOrRateLimit) {
                mobile.logFailure(
                    error = e,
                    fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                    requestSummary = "courseIds=${courseIds.take(15)}",
                    usedFallback = false,
                )
                throw e
            }
            mobile.logFailure(
                error = e,
                fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                requestSummary = "courseIds=${courseIds.take(15)}",
                usedFallback = true,
            )
            null
        }
    }

    /**
     * Fetches a course's announcements using Moodle Mobile REST API first (1 JSON call with full bodies + attachments),
     * logging any REST failure to ApiErrorSink and falling back automatically to MoodleSession HTML scraping.
     */
    suspend fun fetchCourseAnnouncements(
        courseId: Long,
        cachedForumId: Long? = null,
        cachedForumCmId: Long? = null,
    ): CourseAnnouncementsFetchResult {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val forumInfo = if (cachedForumId != null && cachedForumId > 0L) {
                    ParsedForumInfo(
                        forumId = cachedForumId,
                        cmId = cachedForumCmId ?: 0L,
                        courseId = courseId,
                        name = "",
                        type = "news",
                        numDiscussions = 0,
                        timeModifiedSec = 0L,
                    )
                } else {
                    mobile.getNewsForumsByCourses(listOf(courseId))[courseId]
                }

                if (forumInfo == null) {
                    // Course has no "news" forum according to Mobile REST
                    return CourseAnnouncementsFetchResult(
                        forumInfo = null,
                        announcements = emptyList(),
                        usedHtmlFallback = false,
                    )
                }

                val discussions = mobile.getForumDiscussionsWithWarnings(
                    forumId = forumInfo.forumId,
                    forumCmId = forumInfo.cmId,
                    courseId = courseId,
                )
                return CourseAnnouncementsFetchResult(
                    forumInfo = forumInfo,
                    announcements = discussions.discussions,
                    hasMore = discussions.discussions.size + discussions.warningsCount >= 25,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "courseId=$courseId, forumId=$cachedForumId",
                        usedFallback = false,
                    )
                    throw restError
                }
                // Attempt transparent HTML fallback and record whether fallback succeeded
                return try {
                    val fallback = fetchCourseAnnouncementsHtml(courseId, cachedForumCmId)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "courseId=$courseId, forumId=$cachedForumId",
                        usedFallback = true,
                    )
                    fallback
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "courseId=$courseId, forumId=$cachedForumId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }

        return fetchCourseAnnouncementsHtml(courseId, cachedForumCmId)
    }

    /**
     * Loads full discussion body/attachments and follow-up replies.
     * Primary: Mobile REST `mod_forum_get_discussion_posts` (returns root post + all replies in 1 call).
     * Fallback: Session-authenticated HTML scraping of `mod/forum/discuss.php?d=$discussionId`.
     */
    suspend fun fetchAnnouncementDetail(
        discussionId: Long,
        needsBodyHtml: Boolean,
        hasReplies: Boolean,
    ): ParsedDiscussionDetail {
        if (!needsBodyHtml && !hasReplies) {
            return ParsedDiscussionDetail(null, "", emptyList(), emptyList())
        }
        val mobile = mobileClient
        if (mobile != null) {
            return try {
                mobile.getDiscussionDetail(discussionId)
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_DISCUSSION_POSTS,
                        requestSummary = "discussionId=$discussionId",
                        usedFallback = false,
                    )
                    throw restError
                }
                try {
                    val fallback = fetchDiscussionDetailHtml(discussionId)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_DISCUSSION_POSTS,
                        requestSummary = "discussionId=$discussionId",
                        usedFallback = true,
                    )
                    fallback
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_DISCUSSION_POSTS,
                        requestSummary = "discussionId=$discussionId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }

        return fetchDiscussionDetailHtml(discussionId)
    }

    private suspend fun fetchCourseAnnouncementsHtml(
        courseId: Long,
        cachedForumCmId: Long?,
    ): CourseAnnouncementsFetchResult {
        val cmId = if (cachedForumCmId != null && cachedForumCmId > 0L) {
            cachedForumCmId
        } else {
            discoverAnnouncementsForumCmIdHtml(courseId)
        }
        if (cmId == null || cmId <= 0L) {
            return CourseAnnouncementsFetchResult(
                forumInfo = null,
                announcements = emptyList(),
                usedHtmlFallback = true,
            )
        }

        val url = "$normalizedBaseUrl/mod/forum/view.php?id=$cmId"
        val discussions = authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch announcements forum (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAnnouncementParsers.parseForumDiscussionsHtml(
                            html = html,
                            baseUrl = finalUrl,
                            courseId = courseId,
                            forumCmId = cmId,
                        ),
                    )
                }
            }
        }

        return CourseAnnouncementsFetchResult(
            forumInfo = ParsedForumInfo(
                forumId = 0L,
                cmId = cmId,
                courseId = courseId,
                name = "",
                type = "news",
                numDiscussions = discussions.size,
                timeModifiedSec = (discussions.maxOfOrNull { it.modifiedAtEpochMs } ?: 0L) / 1000L,
            ),
            announcements = discussions,
            usedHtmlFallback = true,
        )
    }

    private suspend fun discoverAnnouncementsForumCmIdHtml(courseId: Long): Long? {
        val url = "$normalizedBaseUrl/course/view.php?id=$courseId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to load course page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAnnouncementParsers.parseAnnouncementsForumCmIdFromCourseHtml(html, finalUrl),
                    )
                }
            }
        }
    }

    private suspend fun fetchDiscussionDetailHtml(discussionId: Long): ParsedDiscussionDetail {
        val url = "$normalizedBaseUrl/mod/forum/discuss.php?d=$discussionId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to load announcement post (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAnnouncementParsers.parseDiscussionDetailHtml(html, finalUrl, discussionId),
                    )
                }
            }
        }
    }

    /**
     * Fetches course files, folders, and external links.
     * Primary: Moodle Mobile REST API (`core_course_get_contents`, 1 JSON call).
     * Fallback: Session-authenticated HTML scraping of `/course/view.php` + `/mod/folder/view.php`.
     */
    data class CoursePageAndFilesFetchResult(
        val coursePage: ParsedCoursePage,
        val files: List<ParsedCourseFile>,
        val usedHtmlFallback: Boolean,
    )

    suspend fun fetchCourseFiles(courseId: Long): CourseFilesFetchResult {
        val bundle = fetchCoursePageAndFiles(courseId)
        return CourseFilesFetchResult(
            files = bundle.files,
            usedHtmlFallback = bundle.usedHtmlFallback,
        )
    }

    /**
     * Fetches both the full Course Page outline and the Course Files index in 1 single API call
     * (`core_course_get_contents` primary, `/course/view.php` HTML fallback).
     */
    suspend fun fetchCoursePageAndFiles(courseId: Long): CoursePageAndFilesFetchResult {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val bundle = mobile.getCourseContentsBundle(courseId)
                return CoursePageAndFilesFetchResult(
                    coursePage = bundle.coursePage,
                    files = bundle.files,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_COURSE_CONTENTS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchCoursePageAndFilesHtml(courseId)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_COURSE_CONTENTS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = true,
                    )
                    fallback
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_COURSE_CONTENTS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }

        return fetchCoursePageAndFilesHtml(courseId)
    }

    /**
     * Loads the full HTML body for a Moodle `mod_page` resource:
     * 1) Primary: `mod_page_get_pages_by_courses` (or authenticated `index.html` pluginfile)
     * 2) Fallback: Session-authenticated HTML `/mod/page/view.php?id=<cmId>`
     */
    suspend fun fetchModPageContent(
        courseId: Long,
        cmId: Long,
        pageContentFileUrl: String?,
        moduleViewUrl: String,
    ): String {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val byCm = mobile.getPagesByCourses(courseId)
                val matched = byCm[cmId]?.contentHtml
                if (!matched.isNullOrBlank()) {
                    return matched
                }
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_PAGES_BY_COURSES,
                        requestSummary = "courseId=$courseId, cmId=$cmId",
                        usedFallback = false,
                    )
                    throw restError
                }
                mobile.logFailure(
                    error = restError,
                    fallbackEndpoint = MoodleMobileClient.FN_GET_PAGES_BY_COURSES,
                    requestSummary = "courseId=$courseId, cmId=$cmId",
                    usedFallback = true,
                )
            }

            if (!pageContentFileUrl.isNullOrBlank()) {
                try {
                    val rawHtml = mobile.fetchAuthenticatedTextFile(pageContentFileUrl)
                    if (rawHtml.isNotBlank()) {
                        return rawHtml
                    }
                } catch (fileErr: Exception) {
                    if (fileErr is MoodleRestException && fileErr.isWafOrRateLimit) {
                        throw fileErr
                    }
                }
            }
        }

        val targetUrl = moduleViewUrl.ifBlank { "$normalizedBaseUrl/mod/page/view.php?id=$cmId" }
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(targetUrl).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to load Moodle page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(MoodleCoursePageParsers.parseModPageHtml(html, finalUrl))
                }
            }
        }
    }

    private suspend fun fetchCoursePageAndFilesHtml(courseId: Long): CoursePageAndFilesFetchResult {
        val url = "$normalizedBaseUrl/course/view.php?id=$courseId"
        val (coursePage, parsedFiles) = authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch course page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    val page = MoodleCoursePageParsers.parseCoursePageHtml(
                        html = html,
                        courseId = courseId,
                        baseUrl = finalUrl,
                    )
                    val files = MoodleCourseFilesParsers.parseCourseFilesFromHtml(
                        html = html,
                        baseUrl = finalUrl,
                        courseId = courseId,
                    )
                    AuthCallOutcome.Success(page to files)
                }
            }
        }

        val allFiles = if (parsedFiles.folderStubs.isEmpty()) {
            parsedFiles.directItems
        } else {
            val folderFiles = coroutineScope {
                val semaphore = Semaphore(MAX_PAGE_CONCURRENCY)
                parsedFiles.folderStubs.map { stub ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            runCatching { fetchFolderFilesHtml(stub) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll().flatten()
            }
            parsedFiles.directItems + folderFiles
        }

        return CoursePageAndFilesFetchResult(
            coursePage = coursePage,
            files = allFiles,
            usedHtmlFallback = true,
        )
    }

    private suspend fun fetchFolderFilesHtml(stub: ParsedHtmlFolderStub): List<ParsedCourseFile> {
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(stub.folderUrl).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch folder ${stub.folderName} (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleCourseFilesParsers.parseFolderFilesFromHtml(
                            html = html,
                            baseUrl = finalUrl,
                            stub = stub,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Fetches ALL forums (news + non-news) across courses in 1 Mobile REST call.
     */
    suspend fun fetchAllForumsBatch(courseIds: List<Long>): Map<Long, List<ParsedForumInfo>>? {
        val mobile = mobileClient ?: return null
        if (courseIds.isEmpty()) return emptyMap()
        return try {
            mobile.getAllForumsByCourses(courseIds)
        } catch (err: Exception) {
            if (err is MoodleRestException && err.isWafOrRateLimit) {
                mobile.logFailure(
                    error = err,
                    fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                    requestSummary = "allForums courseIds=${courseIds.take(15)}",
                    usedFallback = false,
                )
                throw err
            }
            mobile.logFailure(
                error = err,
                fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                requestSummary = "allForums courseIds=${courseIds.take(15)}",
                usedFallback = true,
            )
            null
        }
    }

    /**
     * Fetches all non-news discussion forums for a course.
     * Primary: Mobile REST `mod_forum_get_forums_by_courses`.
     * Fallback: Session-authenticated HTML scraping of `/course/view.php?id=$courseId`.
     */
    suspend fun fetchCourseForums(courseId: Long): CourseForumsFetchResult {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val all = mobile.getAllForumsByCourses(listOf(courseId))[courseId].orEmpty()
                val nonNews = all.filter { !it.isNewsForum }
                return CourseForumsFetchResult(
                    forums = nonNews,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                        requestSummary = "courseForums courseId=$courseId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchCourseForumsHtml(courseId)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                        requestSummary = "courseForums courseId=$courseId",
                        usedFallback = true,
                    )
                    CourseForumsFetchResult(
                        forums = fallback,
                        usedHtmlFallback = true,
                    )
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUMS_BY_COURSES,
                        requestSummary = "courseForums courseId=$courseId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        return CourseForumsFetchResult(
            forums = fetchCourseForumsHtml(courseId),
            usedHtmlFallback = true,
        )
    }

    /**
     * Fetches a page of discussions for a specific forum.
     * Primary: Mobile REST `mod_forum_get_forum_discussions`.
     * Fallback: HTML scraping of `/mod/forum/view.php?id=$forumCmId` (page 0).
     */
    suspend fun fetchForumDiscussionsPage(
        courseId: Long,
        forumId: Long,
        forumCmId: Long,
        page: Int = 0,
        perPage: Int = 25,
    ): ForumDiscussionsPageResult {
        val mobile = mobileClient
        if (mobile != null && forumId > 0L) {
            try {
                val pageResult = mobile.getForumDiscussionsWithWarnings(
                    forumId = forumId,
                    forumCmId = forumCmId,
                    courseId = courseId,
                    page = page,
                    perPage = perPage,
                )
                return ForumDiscussionsPageResult(
                    discussions = pageResult.discussions,
                    hasMore = (pageResult.discussions.size + pageResult.warningsCount) >= perPage,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "forumId=$forumId, page=$page",
                        usedFallback = false,
                    )
                    throw restError
                }
                if (page > 0 || forumCmId <= 0L) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "forumId=$forumId, page=$page",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchForumDiscussionsHtmlPage(
                        courseId = courseId,
                        forumId = forumId,
                        forumCmId = forumCmId,
                    )
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "forumId=$forumId, page=$page",
                        usedFallback = true,
                    )
                    ForumDiscussionsPageResult(
                        discussions = fallback,
                        hasMore = false,
                        usedHtmlFallback = true,
                    )
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_FORUM_DISCUSSIONS,
                        requestSummary = "forumId=$forumId, page=$page",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }

        if (page > 0 || forumCmId <= 0L) {
            return ForumDiscussionsPageResult(emptyList(), hasMore = false, usedHtmlFallback = true)
        }
        val fallback = fetchForumDiscussionsHtmlPage(
            courseId = courseId,
            forumId = forumId,
            forumCmId = forumCmId,
        )
        return ForumDiscussionsPageResult(
            discussions = fallback,
            hasMore = false,
            usedHtmlFallback = true,
        )
    }

    private suspend fun fetchCourseForumsHtml(courseId: Long): List<ParsedForumInfo> {
        val url = "$normalizedBaseUrl/course/view.php?id=$courseId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch course page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAnnouncementParsers.parseCourseForumsFromHtml(
                            html = html,
                            baseUrl = finalUrl,
                            courseId = courseId,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchForumDiscussionsHtmlPage(
        courseId: Long,
        forumId: Long,
        forumCmId: Long,
    ): List<ParsedAnnouncement> {
        val url = "$normalizedBaseUrl/mod/forum/view.php?id=$forumCmId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to load forum (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    val parsed = MoodleAnnouncementParsers.parseForumDiscussionsHtml(
                        html = html,
                        baseUrl = finalUrl,
                        courseId = courseId,
                        forumCmId = forumCmId,
                    ).map { it.copy(forumId = forumId) }
                    AuthCallOutcome.Success(parsed)
                }
            }
        }
    }

    /**
     * Batch-fetches assignments across multiple courses in 1 Mobile REST call.
     */
    suspend fun fetchAssignmentsBatch(courseIds: List<Long>): Map<Long, List<ParsedAssignment>>? {
        val mobile = mobileClient ?: return null
        if (courseIds.isEmpty()) return emptyMap()
        return try {
            mobile.getAssignmentsByCourses(courseIds)
        } catch (err: Exception) {
            mobile.logFailure(
                error = err,
                fallbackEndpoint = MoodleMobileClient.FN_GET_ASSIGNMENTS,
                requestSummary = "batch courseIds=${courseIds.take(15)}",
                usedFallback = false,
            )
            throw err
        }
    }

    /**
     * Fetches assignments for a course (Mobile REST primary, `/course/view.php` HTML fallback).
     */
    suspend fun fetchCourseAssignments(
        courseId: Long,
        courseName: String,
    ): CourseAssignmentsFetchResult {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val assignments = mobile.getAssignmentsByCourses(listOf(courseId))[courseId]
                    ?: throw IncompleteDeadlineResponse("missing_requested_course")
                return CourseAssignmentsFetchResult(
                    assignments = assignments,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is IncompleteDeadlineResponse ||
                    (restError is MoodleRestException && restError.isWafOrRateLimit)
                ) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_ASSIGNMENTS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchCourseAssignmentsHtml(courseId, courseName)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_ASSIGNMENTS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = true,
                    )
                    CourseAssignmentsFetchResult(
                        assignments = fallback,
                        usedHtmlFallback = true,
                    )
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_ASSIGNMENTS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        return CourseAssignmentsFetchResult(
            assignments = fetchCourseAssignmentsHtml(courseId, courseName),
            usedHtmlFallback = true,
        )
    }

    /**
     * Fetches submission status, grade & TA feedback for one assignment (REST primary, `/mod/assign/view.php` fallback).
     */
    suspend fun fetchAssignmentSubmissionStatus(
        assignId: Long,
        cmId: Long,
    ): ParsedAssignmentStatus {
        val mobile = mobileClient
        if (mobile != null && assignId > 0L) {
            try {
                return mobile.getAssignmentSubmissionStatus(assignId)
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_SUBMISSION_STATUS,
                        requestSummary = "assignId=$assignId, cmId=$cmId",
                        usedFallback = false,
                    )
                    throw restError
                }
                if (cmId <= 0L) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_SUBMISSION_STATUS,
                        requestSummary = "assignId=$assignId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchAssignmentDetailHtml(cmId)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_SUBMISSION_STATUS,
                        requestSummary = "assignId=$assignId, cmId=$cmId",
                        usedFallback = true,
                    )
                    fallback
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_SUBMISSION_STATUS,
                        requestSummary = "assignId=$assignId, cmId=$cmId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        if (cmId <= 0L) {
            throw IOException("Missing course module ID for assignment HTML fallback")
        }
        return fetchAssignmentDetailHtml(cmId)
    }

    /**
     * Fetches all grade items & categories for a course (REST primary, `/grade/report/user/index.php` HTML fallback).
     */
    suspend fun fetchCourseGrades(
        courseId: Long,
        courseName: String,
    ): CourseGradesFetchResult {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val items = mobile.getCourseGradeItems(courseId = courseId, courseName = courseName)
                return CourseGradesFetchResult(
                    items = items,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_GRADE_ITEMS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchCourseGradesHtml(courseId, courseName)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_GRADE_ITEMS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = true,
                    )
                    CourseGradesFetchResult(
                        items = fallback,
                        usedHtmlFallback = true,
                    )
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_GRADE_ITEMS,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        return CourseGradesFetchResult(
            items = fetchCourseGradesHtml(courseId, courseName),
            usedHtmlFallback = true,
        )
    }

    /**
     * Fetches all enrolled courses' overall grades in 1 Mobile REST call (`gradereport_overview_get_course_grades`).
     */
    suspend fun fetchOverviewCourseGrades(): List<ParsedCourseGradeOverview> {
        val mobile = mobileClient ?: throw IOException("Mobile REST client unavailable")
        return try {
            mobile.getOverviewCourseGrades()
        } catch (err: Exception) {
            mobile.logFailure(
                error = err,
                fallbackEndpoint = MoodleMobileClient.FN_GET_OVERVIEW_GRADES,
                requestSummary = "overviewGrades",
                usedFallback = false,
            )
            throw err
        }
    }

    private suspend fun fetchCourseAssignmentsHtml(
        courseId: Long,
        courseName: String,
    ): List<ParsedAssignment> {
        val url = "$normalizedBaseUrl/course/view.php?id=$courseId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch course page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAssignmentsGradesParsers.parseCourseAssignmentsFromHtml(
                            html = html,
                            baseUrl = finalUrl,
                            courseId = courseId,
                            courseName = courseName,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchAssignmentDetailHtml(cmId: Long): ParsedAssignmentStatus {
        val url = "$normalizedBaseUrl/mod/assign/view.php?id=$cmId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch assignment page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAssignmentsGradesParsers.parseAssignmentDetailFromHtml(
                            html = html,
                            baseUrl = finalUrl,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchCourseGradesHtml(
        courseId: Long,
        courseName: String,
    ): List<ParsedGradeItem> {
        val url = "$normalizedBaseUrl/grade/report/user/index.php?id=$courseId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch course grades page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleAssignmentsGradesParsers.parseCourseGradesFromHtml(
                            html = html,
                            courseId = courseId,
                            courseName = courseName,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Batch-fetches quizzes across multiple courses in 1 Mobile REST call (`mod_quiz_get_quizzes_by_courses`).
     */
    suspend fun fetchQuizzesBatch(
        courseIds: List<Long>,
        courseNamesById: Map<Long, String> = emptyMap(),
    ): Map<Long, List<ParsedQuiz>>? {
        val mobile = mobileClient ?: return null
        if (courseIds.isEmpty()) return emptyMap()
        return try {
            mobile.getQuizzesByCourses(courseIds, courseNamesById)
        } catch (restError: Exception) {
            mobile.logFailure(
                error = restError,
                fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZZES_BY_COURSES,
                requestSummary = "batch courseIds=${courseIds.size}",
                usedFallback = false,
            )
            throw restError
        }
    }

    /**
     * Fetches visible quizzes for a single course (REST primary, `/course/view.php` HTML fallback).
     */
    suspend fun fetchCourseQuizzes(
        courseId: Long,
        courseName: String,
    ): CourseQuizzesFetchResult {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                val quizzes = mobile.getQuizzesByCourses(
                    courseIds = listOf(courseId),
                    courseNamesById = mapOf(courseId to courseName),
                )[courseId] ?: throw IncompleteDeadlineResponse("missing_requested_course")
                return CourseQuizzesFetchResult(
                    quizzes = quizzes,
                    usedHtmlFallback = false,
                )
            } catch (restError: Exception) {
                if (restError is IncompleteDeadlineResponse ||
                    (restError is MoodleRestException && restError.isWafOrRateLimit)
                ) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZZES_BY_COURSES,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchCourseQuizzesHtml(courseId, courseName)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZZES_BY_COURSES,
                        requestSummary = "courseId=$courseId",
                        usedFallback = true,
                    )
                    CourseQuizzesFetchResult(
                        quizzes = fallback,
                        usedHtmlFallback = true,
                    )
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZZES_BY_COURSES,
                        requestSummary = "courseId=$courseId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        return CourseQuizzesFetchResult(
            quizzes = fetchCourseQuizzesHtml(courseId, courseName),
            usedHtmlFallback = true,
        )
    }

    /**
     * Fetches the current student's attempts, best grade, and optional access rules for a quiz
     * (strictly read-only; REST primary, `/mod/quiz/view.php` HTML fallback).
     */
    suspend fun fetchQuizStatus(
        quizId: Long,
        cmId: Long,
        maxGrade: Double,
        sumGrades: Double,
        includeAccessInfo: Boolean,
    ): ParsedQuizStatus {
        val mobile = mobileClient
        if (mobile != null && quizId > 0L) {
            try {
                val attempts = mobile.getQuizUserAttempts(
                    quizId = quizId,
                    maxGrade = maxGrade,
                    sumGradesMax = sumGrades,
                )
                val bestGrade = runCatching {
                    mobile.getQuizUserBestGrade(quizId = quizId, maxGrade = maxGrade)
                }.getOrElse { err ->
                    if (err is MoodleRestException && err.isWafOrRateLimit) throw err
                    ParsedQuizBestGrade(hasGrade = false, grade = null, gradeFormatted = "")
                }
                val accessInfo = if (includeAccessInfo) {
                    runCatching {
                        mobile.getQuizAccessInformation(quizId = quizId)
                    }.getOrElse { err ->
                        if (err is MoodleRestException && err.isWafOrRateLimit) throw err
                        null
                    }
                } else {
                    null
                }
                return ParsedQuizStatus(
                    attempts = attempts,
                    bestGradeRaw = bestGrade.grade,
                    bestGradeFormatted = bestGrade.gradeFormatted,
                    accessInfo = accessInfo,
                )
            } catch (restError: Exception) {
                if (restError is MoodleRestException && restError.isWafOrRateLimit) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZ_USER_ATTEMPTS,
                        requestSummary = "quizId=$quizId, cmId=$cmId",
                        usedFallback = false,
                    )
                    throw restError
                }
                if (cmId <= 0L) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZ_USER_ATTEMPTS,
                        requestSummary = "quizId=$quizId",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchQuizDetailHtml(cmId)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZ_USER_ATTEMPTS,
                        requestSummary = "quizId=$quizId, cmId=$cmId",
                        usedFallback = true,
                    )
                    fallback
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = MoodleMobileClient.FN_GET_QUIZ_USER_ATTEMPTS,
                        requestSummary = "quizId=$quizId, cmId=$cmId",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        if (cmId <= 0L) {
            throw IOException("Missing course module ID for quiz HTML fallback")
        }
        return fetchQuizDetailHtml(cmId)
    }

    /**
     * Fetches read-only questions for an ALREADY EXISTING attempt:
     * - `isReview = true`: `mod_quiz_get_attempt_review(page = -1)` (fallback `/mod/quiz/review.php?attempt=<id>&showall=1`)
     * - `isReview = false`: paginated `mod_quiz_get_attempt_data` (fallback `/mod/quiz/attempt.php?attempt=<id>`)
     * Never creates, saves, or submits an attempt.
     */
    suspend fun fetchQuizAttemptQuestions(
        attemptId: Long,
        isReview: Boolean,
        maxGrade: Double = 0.0,
    ): ParsedQuizAttemptPayload {
        val mobile = mobileClient
        if (mobile != null) {
            try {
                if (isReview) {
                    return mobile.getQuizAttemptReview(attemptId = attemptId, maxGrade = maxGrade)
                } else {
                    val allQuestions = linkedMapOf<Int, ParsedQuizQuestion>()
                    var page = 0
                    var pagesFetched = 0
                    var lastPayload: ParsedQuizAttemptPayload? = null
                    while (page >= 0 && pagesFetched < MAX_QUIZ_INPROGRESS_PAGES) {
                        val payload = mobile.getQuizAttemptData(attemptId = attemptId, page = page)
                        lastPayload = payload
                        for (q in payload.questions) {
                            allQuestions[q.slot] = q
                        }
                        pagesFetched++
                        val next = payload.nextPage
                        if (next < 0 || next <= page) break
                        page = next
                    }
                    val base = lastPayload ?: throw IOException("No questions returned for attempt #$attemptId")
                    return base.copy(
                        nextPage = -1,
                        questions = allQuestions.values.sortedBy { it.slot },
                    )
                }
            } catch (restError: Exception) {
                val errCode = (restError as? MoodleRestException)?.errorCode.orEmpty().lowercase()
                val isPermissionDenied = errCode.contains("noreview") ||
                    errCode.contains("cannotreview") ||
                    errCode.contains("attemptnotclosed") ||
                    errCode.contains("attemptalreadyclosed")
                if ((restError is MoodleRestException && restError.isWafOrRateLimit) || isPermissionDenied) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = if (isReview) {
                            MoodleMobileClient.FN_GET_QUIZ_ATTEMPT_REVIEW
                        } else {
                            MoodleMobileClient.FN_GET_QUIZ_ATTEMPT_DATA
                        },
                        requestSummary = "attemptId=$attemptId, isReview=$isReview",
                        usedFallback = false,
                    )
                    throw restError
                }
                return try {
                    val fallback = fetchQuizAttemptHtml(attemptId = attemptId, isReview = isReview)
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = if (isReview) {
                            MoodleMobileClient.FN_GET_QUIZ_ATTEMPT_REVIEW
                        } else {
                            MoodleMobileClient.FN_GET_QUIZ_ATTEMPT_DATA
                        },
                        requestSummary = "attemptId=$attemptId, isReview=$isReview",
                        usedFallback = true,
                    )
                    fallback
                } catch (htmlError: Exception) {
                    mobile.logFailure(
                        error = restError,
                        fallbackEndpoint = if (isReview) {
                            MoodleMobileClient.FN_GET_QUIZ_ATTEMPT_REVIEW
                        } else {
                            MoodleMobileClient.FN_GET_QUIZ_ATTEMPT_DATA
                        },
                        requestSummary = "attemptId=$attemptId, isReview=$isReview",
                        usedFallback = false,
                    )
                    throw htmlError
                }
            }
        }
        return fetchQuizAttemptHtml(attemptId = attemptId, isReview = isReview)
    }

    private suspend fun fetchCourseQuizzesHtml(
        courseId: Long,
        courseName: String,
    ): List<ParsedQuiz> {
        val url = "$normalizedBaseUrl/course/view.php?id=$courseId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch course page for quizzes (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleQuizParsers.parseQuizzesFromCourseHtml(
                            html = html,
                            courseId = courseId,
                            courseName = courseName,
                            baseUrl = normalizedBaseUrl,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchQuizDetailHtml(cmId: Long): ParsedQuizStatus {
        val url = "$normalizedBaseUrl/mod/quiz/view.php?id=$cmId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch quiz page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleQuizParsers.parseQuizDetailFromViewHtml(
                            html = html,
                            baseUrl = finalUrl,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchQuizAttemptHtml(
        attemptId: Long,
        isReview: Boolean,
    ): ParsedQuizAttemptPayload {
        val url = if (isReview) {
            "$normalizedBaseUrl/mod/quiz/review.php?attempt=$attemptId&showall=1"
        } else {
            "$normalizedBaseUrl/mod/quiz/attempt.php?attempt=$attemptId"
        }
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to load quiz attempt page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleQuizParsers.parseAttemptQuestionsFromHtml(
                            html = html,
                            attemptId = attemptId,
                            isReview = isReview,
                            baseUrl = finalUrl,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Fetches and parses upcoming Zoom meetings from a BGU Moodle `/mod/zoom/view.php?id=<cmId>` activity page.
     */
    suspend fun fetchZoomActivityMeetings(
        courseId: Long,
        cmId: Long,
        activityName: String = "Zoom Links",
        moduleViewUrl: String = "",
    ): ParsedZoomActivityPage {
        val url = moduleViewUrl.trim().takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: "$normalizedBaseUrl/mod/zoom/view.php?id=$cmId"

        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(url)
                    .header("Referer", "$normalizedBaseUrl/course/view.php?id=$courseId")
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Failed to fetch Zoom links page (HTTP ${response.code})")
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    AuthCallOutcome.Success(
                        MoodleZoomParsers.parseZoomViewPage(
                            html = html,
                            courseId = courseId,
                            cmId = cmId,
                            fallbackActivityName = activityName,
                            activityUrl = finalUrl,
                            baseUrl = normalizedBaseUrl,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Discovers the BGU `local_syllabus_creator` link from `/course/view.php?id=<courseId>`.
     * Returns `null` only when the response is a verified Moodle course page without a syllabus link.
     * Throws [SyllabusParseException] on unexpected/unparseable course HTML and [MoodleRestException]
     * on Akamai WAF / rate-limit responses.
     */
    suspend fun fetchCourseSyllabusLink(courseId: Long): ParsedSyllabusLink? {
        val url = "$normalizedBaseUrl/course/view.php?id=$courseId"
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        if (MoodleMobileClient.isWafOrRateLimitResponse(response.code, html)) {
                            val wafErr = MoodleRestException(
                                endpoint = "course/view.php#syllabus",
                                httpStatus = response.code,
                                errorCode = "http_${response.code}",
                                message = "Course syllabus lookup temporarily blocked by Moodle/Akamai rate limit (HTTP ${response.code}).",
                                responseSnippet = html,
                                isWafOrRateLimit = true,
                            )
                            errorSink?.record(
                                endpoint = "course/view.php#syllabus",
                                httpStatus = response.code,
                                errorCode = wafErr.errorCode,
                                errorMessage = wafErr.message,
                                requestSummary = "courseId=$courseId",
                                responseSnippet = html,
                                usedFallback = false,
                            )
                            throw wafErr
                        }
                        val errMsg = "Failed to load course page for syllabus (HTTP ${response.code})"
                        errorSink?.record(
                            endpoint = "course/view.php#syllabus",
                            httpStatus = response.code,
                            errorCode = "http_${response.code}",
                            errorMessage = errMsg,
                            requestSummary = "courseId=$courseId",
                            responseSnippet = html,
                            usedFallback = false,
                        )
                        throw IOException(errMsg)
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    val parsed = try {
                        MoodleSyllabusParsers.parseSyllabusLinkFromCourseHtml(html, normalizedBaseUrl)
                    } catch (parseErr: SyllabusParseException) {
                        errorSink?.record(
                            endpoint = "course/view.php#syllabus",
                            httpStatus = response.code,
                            errorCode = parseErr.reasonCode,
                            errorMessage = parseErr.message.orEmpty(),
                            requestSummary = "courseId=$courseId",
                            responseSnippet = html,
                            usedFallback = false,
                        )
                        throw parseErr
                    }
                    AuthCallOutcome.Success(parsed)
                }
            }
        }
    }

    /**
     * Fetches and parses a BGU `local_syllabus_creator/syllabus_view.php` page.
     * Strictly same-origin read-only `GET`; throws [SyllabusParseException] if the page cannot be parsed.
     */
    suspend fun fetchCourseSyllabusPage(
        courseId: Long,
        syllabusUrl: String,
    ): ParsedCourseSyllabus {
        if (!MoodleSyllabusParsers.isSameOrigin(syllabusUrl, normalizedBaseUrl)) {
            throw SyllabusParseException("Syllabus URL origin mismatch", "untrusted_origin")
        }
        return authManager.executeAuthenticated {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(syllabusUrl)
                    .header("Referer", "$normalizedBaseUrl/course/view.php?id=$courseId")
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    val html = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        if (MoodleMobileClient.isWafOrRateLimitResponse(response.code, html)) {
                            val wafErr = MoodleRestException(
                                endpoint = "local/syllabus_creator/syllabus_view.php",
                                httpStatus = response.code,
                                errorCode = "http_${response.code}",
                                message = "Course syllabus request temporarily blocked by Moodle/Akamai rate limit (HTTP ${response.code}).",
                                responseSnippet = html,
                                isWafOrRateLimit = true,
                            )
                            errorSink?.record(
                                endpoint = "local/syllabus_creator/syllabus_view.php",
                                httpStatus = response.code,
                                errorCode = wafErr.errorCode,
                                errorMessage = wafErr.message,
                                requestSummary = "courseId=$courseId",
                                responseSnippet = html,
                                usedFallback = false,
                            )
                            throw wafErr
                        }
                        val errMsg = "Failed to load course syllabus (HTTP ${response.code})"
                        errorSink?.record(
                            endpoint = "local/syllabus_creator/syllabus_view.php",
                            httpStatus = response.code,
                            errorCode = "http_${response.code}",
                            errorMessage = errMsg,
                            requestSummary = "courseId=$courseId",
                            responseSnippet = html,
                            usedFallback = false,
                        )
                        throw IOException(errMsg)
                    }
                    if (MoodleParsers.isGuestOrLoginPage(finalUrl, html)) {
                        return@use AuthCallOutcome.SessionExpired
                    }
                    val parsed = try {
                        MoodleSyllabusParsers.parseSyllabusPageHtml(
                            html = html,
                            pageUrl = finalUrl,
                            baseUrl = normalizedBaseUrl,
                        )
                    } catch (parseErr: SyllabusParseException) {
                        errorSink?.record(
                            endpoint = "local/syllabus_creator/syllabus_view.php",
                            httpStatus = response.code,
                            errorCode = parseErr.reasonCode,
                            errorMessage = parseErr.message.orEmpty(),
                            requestSummary = "courseId=$courseId",
                            responseSnippet = html,
                            usedFallback = false,
                        )
                        throw parseErr
                    }
                    AuthCallOutcome.Success(parsed)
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
        private const val MAX_QUIZ_INPROGRESS_PAGES = 15
        const val METHOD_BLOCK_MYCOURSES = "block_mycourses_get_enrolled_courses_by_timeline_classification"
        const val METHOD_CORE_COURSES = "core_course_get_enrolled_courses_by_timeline_classification"
    }
}

data class CourseAnnouncementsFetchResult(
    val forumInfo: ParsedForumInfo?,
    val announcements: List<ParsedAnnouncement>,
    val hasMore: Boolean = false,
    val usedHtmlFallback: Boolean,
)

data class CourseFilesFetchResult(
    val files: List<ParsedCourseFile>,
    val usedHtmlFallback: Boolean,
)

data class CourseForumsFetchResult(
    val forums: List<ParsedForumInfo>,
    val usedHtmlFallback: Boolean,
)

data class ForumDiscussionsPageResult(
    val discussions: List<ParsedAnnouncement>,
    val hasMore: Boolean,
    val usedHtmlFallback: Boolean,
)

data class CourseAssignmentsFetchResult(
    val assignments: List<ParsedAssignment>,
    val usedHtmlFallback: Boolean,
)

data class CourseGradesFetchResult(
    val items: List<ParsedGradeItem>,
    val usedHtmlFallback: Boolean,
)

data class CourseQuizzesFetchResult(
    val quizzes: List<ParsedQuiz>,
    val usedHtmlFallback: Boolean,
)
