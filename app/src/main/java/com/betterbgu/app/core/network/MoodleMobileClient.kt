package com.betterbgu.app.core.network

import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class MoodleRestException(
    val endpoint: String,
    val httpStatus: Int?,
    val errorCode: String?,
    override val message: String,
    val responseSnippet: String? = null,
    val isWafOrRateLimit: Boolean = false,
    val isCooldownShortCircuit: Boolean = false,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * High-efficiency Moodle Mobile REST API client (`login/token.php` + `webservice/rest/server.php`).
 * Live-verified enabled on BGU Moodle (`enablemobilewebservice=1`, `typeoflogin=1`).
 * Automatically paces requests to stay within Akamai Edge WAF burst thresholds, short-circuits
 * briefly when Akamai returns HTTP 403/429, and logs failures into `ApiErrorSink` with secrets redacted.
 */
class MoodleMobileClient(
    private val httpClient: OkHttpClient,
    private val credentialProvider: CredentialProvider,
    private val errorSink: ApiErrorSink? = null,
    val baseUrl: String = MoodleHttpClient.BASE_URL,
    maxConcurrentRequests: Int = DEFAULT_MAX_CONCURRENT_REQUESTS,
    private val minRequestSpacingMs: Long = DEFAULT_MIN_REQUEST_SPACING_MS,
    private val wafCooldownMs: Long = DEFAULT_WAF_COOLDOWN_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val onInvalidLogin: (suspend (failedPassword: String, reason: String) -> Unit)? = null,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val baseHttpUrl: HttpUrl? = normalizedBaseUrl.toHttpUrlOrNull()
    private val tokenMutex = Mutex()
    private val restSemaphore = Semaphore(maxConcurrentRequests.coerceAtLeast(1))
    private val pacingMutex = Mutex()
    private var lastDispatchMs: Long = 0L

    @Volatile
    private var wafCooldownUntilMs: Long = 0L

    @Volatile
    private var cachedToken: String? = null

    fun isInWafCooldown(): Boolean = clockMs() < wafCooldownUntilMs

    private suspend fun awaitPacedDispatchSlot(endpoint: String) {
        val now = clockMs()
        if (now < wafCooldownUntilMs) {
            throw createCooldownException(endpoint)
        }
        pacingMutex.withLock {
            val current = clockMs()
            if (current < wafCooldownUntilMs) {
                throw createCooldownException(endpoint)
            }
            if (minRequestSpacingMs > 0L && lastDispatchMs > 0L) {
                val waitMs = (lastDispatchMs + minRequestSpacingMs) - current
                if (waitMs > 0L) {
                    delay(waitMs)
                }
            }
            val afterDelay = clockMs()
            if (afterDelay < wafCooldownUntilMs) {
                throw createCooldownException(endpoint)
            }
            lastDispatchMs = afterDelay
        }
    }

    private fun createCooldownException(endpoint: String): MoodleRestException = MoodleRestException(
        endpoint = endpoint,
        httpStatus = 403,
        errorCode = "rate_limited",
        message = "Moodle temporarily rate-limited requests (Akamai). Wait a few seconds and try again.",
        isWafOrRateLimit = true,
        isCooldownShortCircuit = true,
    )

    private fun tripWafCooldownIfNeeded(endpoint: String, httpCode: Int, body: String): MoodleRestException {
        val wafBlocked = isWafOrRateLimitResponse(httpCode, body)
        if (wafBlocked && wafCooldownMs > 0L) {
            wafCooldownUntilMs = clockMs() + wafCooldownMs
        }
        return MoodleRestException(
            endpoint = endpoint,
            httpStatus = httpCode,
            errorCode = "http_$httpCode",
            message = if (wafBlocked) {
                "$endpoint temporarily blocked by Moodle/Akamai rate limit (HTTP $httpCode). Wait a few seconds and try again."
            } else {
                "$endpoint returned HTTP $httpCode"
            },
            responseSnippet = body,
            isWafOrRateLimit = wafBlocked,
        )
    }

    suspend fun getOrAcquireToken(forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            cachedToken?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        }
        var invalidLoginDetails: Pair<String, String>? = null
        val tokenOrFailure: Pair<String?, MoodleRestException?> = tokenMutex.withLock {
            if (!forceRefresh) {
                cachedToken?.takeIf { it.isNotBlank() }?.let { return@withLock it to null }
                credentialProvider.getMobileToken()?.takeIf { it.isNotBlank() }?.let { stored ->
                    cachedToken = stored
                    return@withLock stored to null
                }
            }

            val creds = credentialProvider.getCredentials()
                ?: return@withLock null to MoodleRestException(
                    endpoint = ENDPOINT_LOGIN_TOKEN,
                    httpStatus = null,
                    errorCode = "no_credentials",
                    message = "No stored BGU credentials available to acquire mobile token",
                )

            val form = FormBody.Builder()
                .add("username", creds.username)
                .add("password", creds.password)
                .add("service", SERVICE_MOBILE_APP)
                .build()

            val request = Request.Builder()
                .url("$normalizedBaseUrl/$ENDPOINT_LOGIN_TOKEN")
                .post(form)
                .build()

            val bodyAndCode = restSemaphore.withPermit {
                awaitPacedDispatchSlot(ENDPOINT_LOGIN_TOKEN)
                try {
                    httpClient.newCall(request).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                } catch (e: IOException) {
                    throw MoodleRestException(
                        endpoint = ENDPOINT_LOGIN_TOKEN,
                        httpStatus = null,
                        errorCode = "network_error",
                        message = e.message ?: "Network error requesting mobile token",
                        cause = e,
                    )
                }
            }

            val (code, body) = bodyAndCode
            if (code !in 200..299) {
                return@withLock null to tripWafCooldownIfNeeded(ENDPOINT_LOGIN_TOKEN, code, body)
            }

            val (token, err) = MoodleAnnouncementParsers.parseMobileTokenResponse(body)
            if (token != null) {
                cachedToken = token
                credentialProvider.saveMobileToken(token)
                return@withLock token to null
            }

            if (err?.errorCode.equals("invalidlogin", ignoreCase = true)) {
                cachedToken = null
                cachedUserId = null
                invalidLoginDetails = creds.password to (err?.message ?: "Invalid BGU username or password")
            }

            null to MoodleRestException(
                endpoint = ENDPOINT_LOGIN_TOKEN,
                httpStatus = code,
                errorCode = err?.errorCode ?: "token_error",
                message = err?.message ?: "Failed to obtain Moodle mobile token",
                responseSnippet = body,
            )
        }

        invalidLoginDetails?.let { (failedPassword, reason) ->
            onInvalidLogin?.invoke(failedPassword, reason)
        }

        tokenOrFailure.first ?: throw tokenOrFailure.second!!
    }

    /**
     * Fetches ALL forums (news + general/qanda/etc.) across courses in 1 single JSON request.
     */
    suspend fun getAllForumsByCourses(courseIds: List<Long>): Map<Long, List<ParsedForumInfo>> {
        if (courseIds.isEmpty()) return emptyMap()
        val params = courseIds.mapIndexed { idx, id -> "courseids[$idx]" to id.toString() }
        val summary = "courseIds=${courseIds.take(15)}${if (courseIds.size > 15) "+${courseIds.size - 15}" else ""}"
        val rawJson = callRestFunction(
            wsFunction = FN_GET_FORUMS_BY_COURSES,
            params = params,
            requestSummary = summary,
        )
        val forums = MoodleAnnouncementParsers.parseForumsByCoursesJson(rawJson)
        val byCourse = linkedMapOf<Long, MutableList<ParsedForumInfo>>()
        for (forum in forums) {
            byCourse.getOrPut(forum.courseId) { mutableListOf() }.add(forum)
        }
        return byCourse
    }

    /**
     * Fetches all courses' `type == "news"` (Announcements) forums in 1 single JSON request.
     */
    suspend fun getNewsForumsByCourses(courseIds: List<Long>): Map<Long, ParsedForumInfo> {
        val allByCourse = getAllForumsByCourses(courseIds)
        val byCourse = linkedMapOf<Long, ParsedForumInfo>()
        for ((courseId, forums) in allByCourse) {
            forums.firstOrNull { it.isNewsForum }?.let { byCourse[courseId] = it }
        }
        return byCourse
    }

    /**
     * Fetches discussions for a forum WITH full HTML bodies, attachments, and exact Unix timestamps in 1 call.
     */
    suspend fun getForumDiscussions(
        forumId: Long,
        forumCmId: Long,
        courseId: Long,
        page: Int = 0,
        perPage: Int = 25,
    ): List<ParsedAnnouncement> {
        return getForumDiscussionsWithWarnings(
            forumId = forumId,
            forumCmId = forumCmId,
            courseId = courseId,
            page = page,
            perPage = perPage,
        ).discussions
    }

    /**
     * Fetches a page of discussions along with the count of Moodle `warnings` (e.g., hidden Q&A/group items)
     * so pagination `hasMore` stays accurate when Moodle skips invisible items on a full page.
     */
    suspend fun getForumDiscussionsWithWarnings(
        forumId: Long,
        forumCmId: Long,
        courseId: Long,
        page: Int = 0,
        perPage: Int = 25,
    ): ParsedForumDiscussionsPage {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_FORUM_DISCUSSIONS,
            params = listOf(
                "forumid" to forumId.toString(),
                "sortorder" to "1",
                "page" to page.coerceAtLeast(0).toString(),
                "perpage" to perPage.toString(),
            ),
            requestSummary = "courseId=$courseId, forumId=$forumId, page=$page, perPage=$perPage",
        )
        return MoodleAnnouncementParsers.parseForumDiscussionsPageJson(
            rawJson = rawJson,
            courseId = courseId,
            forumId = forumId,
            forumCmId = forumCmId,
            baseUrl = normalizedBaseUrl,
        )
    }

    /**
     * Fetches the full discussion (root post body + attachments + all follow-up replies) in 1 JSON call.
     */
    suspend fun getDiscussionDetail(discussionId: Long): ParsedDiscussionDetail {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_DISCUSSION_POSTS,
            params = listOf(
                "discussionid" to discussionId.toString(),
                "sortby" to "created",
                "sortdirection" to "ASC",
            ),
            requestSummary = "discussionId=$discussionId",
        )
        return MoodleAnnouncementParsers.parseDiscussionDetailJson(rawJson)
    }

    /**
     * Fetches follow-up replies for a discussion (only needed when `replyCount > 0`).
     */
    suspend fun getDiscussionReplies(discussionId: Long): List<AnnouncementReply> {
        return getDiscussionDetail(discussionId).replies
    }

    /**
     * Fetches the full course contents JSON once and parses both the Course Page outline
     * (sections, summaries, labels, pages, activities) and the Course Files index.
     */
    suspend fun getCourseContentsBundle(courseId: Long): ParsedCourseContentsBundle {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_COURSE_CONTENTS,
            params = listOf("courseid" to courseId.toString()),
            requestSummary = "courseId=$courseId",
        )
        val parsedRoot = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(rawJson) }.getOrNull()
        if (parsedRoot !is kotlinx.serialization.json.JsonArray) {
            throw IOException("Invalid course contents response from Moodle")
        }
        return ParsedCourseContentsBundle(
            coursePage = MoodleCoursePageParsers.parseCoursePageJson(
                rawJson = rawJson,
                courseId = courseId,
                baseUrl = normalizedBaseUrl,
            ),
            files = MoodleCourseFilesParsers.parseCourseContentsJson(
                rawJson = rawJson,
                courseId = courseId,
                baseUrl = normalizedBaseUrl,
            ),
        )
    }

    /**
     * Fetches all course sections with resources, folders, and external URLs in 1 JSON request.
     */
    suspend fun getCourseContents(courseId: Long): List<ParsedCourseFile> =
        getCourseContentsBundle(courseId).files

    /**
     * Fetches full HTML bodies for all `mod_page` modules in a course (`mod_page_get_pages_by_courses`).
     */
    suspend fun getPagesByCourses(courseId: Long): Map<Long, ParsedModPageContent> {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_PAGES_BY_COURSES,
            params = listOf("courseids[0]" to courseId.toString()),
            requestSummary = "pages courseId=$courseId",
        )
        return MoodleCoursePageParsers.parsePagesByCoursesJson(rawJson)
    }

    /**
     * Downloads an authenticated text/HTML pluginfile (such as `mod_page` `index.html`) using the mobile token.
     */
    suspend fun fetchAuthenticatedTextFile(fileUrl: String): String = withContext(Dispatchers.IO) {
        if (!isSameMoodleOrigin(fileUrl)) {
            throw IOException("Refusing to fetch authenticated Moodle text file from untrusted URL")
        }
        if (isInWafCooldown()) {
            throw createCooldownException("pluginfile")
        }
        val authedUrl = authenticatePluginFileUrl(fileUrl)
        val request = Request.Builder().url(authedUrl).get().build()
        val (code, body) = restSemaphore.withPermit {
            awaitPacedDispatchSlot("pluginfile")
            try {
                httpClient.newCall(request).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
            } catch (e: IOException) {
                throw MoodleRestException(
                    endpoint = "pluginfile",
                    httpStatus = null,
                    errorCode = "network_error",
                    message = e.message ?: "Network error loading page content",
                    cause = e,
                )
            }
        }
        if (code !in 200..299) {
            throw tripWafCooldownIfNeeded("pluginfile", code, body)
        }
        body
    }

    @Volatile
    private var cachedUserId: Long? = null

    /**
     * Fetches authenticated site info (`core_webservice_get_site_info`) and caches the student's `userid`.
     */
    suspend fun getSiteInfo(): ParsedSiteInfo {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_SITE_INFO,
            params = emptyList(),
            requestSummary = "siteInfo",
        )
        val parsed = MoodleAssignmentsGradesParsers.parseSiteInfoJson(rawJson)
            ?: throw MoodleRestException(
                endpoint = FN_GET_SITE_INFO,
                httpStatus = 200,
                errorCode = "invalid_site_info",
                message = "Could not parse userid from core_webservice_get_site_info",
                responseSnippet = rawJson,
            )
        cachedUserId = parsed.userId
        credentialProvider.saveMoodleUserId(parsed.userId)
        return parsed
    }

    suspend fun getOrResolveUserId(): Long {
        cachedUserId?.takeIf { it > 0L }?.let { return it }
        credentialProvider.getMoodleUserId()?.takeIf { it > 0L }?.let { stored ->
            cachedUserId = stored
            return stored
        }
        return getSiteInfo().userId
    }

    /**
     * Fetches all assignments across one or more courses in 1 batch JSON request (`mod_assign_get_assignments`).
     */
    suspend fun getAssignmentsByCourses(courseIds: List<Long>): Map<Long, List<ParsedAssignment>> {
        val distinctIds = courseIds.distinct()
        val params = buildList {
            distinctIds.forEachIndexed { idx, id -> add("courseids[$idx]" to id.toString()) }
            if (distinctIds.isNotEmpty()) {
                add("includenotenrolledcourses" to "1")
            }
        }
        val summary = "courseIds=${distinctIds.take(15)}${if (distinctIds.size > 15) "+${distinctIds.size - 15}" else ""}"
        val rawJson = callRestFunction(
            wsFunction = FN_GET_ASSIGNMENTS,
            params = params,
            requestSummary = summary,
        )
        return MoodleAssignmentsGradesParsers.parseAssignmentsByCoursesJson(
            rawJson = rawJson,
            requestedCourseIds = distinctIds,
            baseUrl = normalizedBaseUrl,
        )
    }

    /**
     * Fetches the current student's submission status, extensions, submitted files, grade & feedback
     * for a single assignment (`mod_assign_get_submission_status`).
     */
    suspend fun getAssignmentSubmissionStatus(assignId: Long): ParsedAssignmentStatus {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_SUBMISSION_STATUS,
            params = listOf("assignid" to assignId.toString()),
            requestSummary = "assignId=$assignId",
        )
        return MoodleAssignmentsGradesParsers.parseSubmissionStatusJson(rawJson)
    }

    /**
     * Fetches detailed grade items & categories for a course (`gradereport_user_get_grade_items`).
     * Automatically supplies the student's `userid` (required by Moodle 4.5 when lacking `grade:viewall`).
     */
    suspend fun getCourseGradeItems(
        courseId: Long,
        courseName: String,
    ): List<ParsedGradeItem> {
        val userId = getOrResolveUserId()
        val rawJson = callRestFunction(
            wsFunction = FN_GET_GRADE_ITEMS,
            params = listOf(
                "courseid" to courseId.toString(),
                "userid" to userId.toString(),
            ),
            requestSummary = "courseId=$courseId, userId=$userId",
        )
        val root = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(rawJson) }.getOrNull()
            as? kotlinx.serialization.json.JsonObject
            ?: throw IOException("Invalid grade items response from Moodle")
        val userGrades = root["usergrades"] as? kotlinx.serialization.json.JsonArray
            ?: throw IOException("Missing usergrades array in Moodle grade items response")
        val firstUser = userGrades.firstOrNull()
        if (firstUser != null) {
            val userObj = firstUser as? kotlinx.serialization.json.JsonObject
                ?: throw IOException("Malformed usergrades entry in Moodle grade items response")
            if (userObj["gradeitems"] !is kotlinx.serialization.json.JsonArray) {
                throw IOException("Missing gradeitems array in Moodle grade items response")
            }
        }
        return MoodleAssignmentsGradesParsers.parseCourseGradeItemsJson(
            rawJson = rawJson,
            courseId = courseId,
            courseName = courseName,
        )
    }

    /**
     * Fetches final course grade totals across all enrolled courses in 1 batch call (`gradereport_overview_get_course_grades`).
     */
    suspend fun getOverviewCourseGrades(): List<ParsedCourseGradeOverview> {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_OVERVIEW_GRADES,
            params = emptyList(),
            requestSummary = "overviewGrades",
        )
        return MoodleAssignmentsGradesParsers.parseOverviewCourseGradesJson(rawJson)
    }

    /**
     * Fetches all visible quizzes across one or more courses in 1 batch JSON call (`mod_quiz_get_quizzes_by_courses`).
     */
    suspend fun getQuizzesByCourses(
        courseIds: List<Long>,
        courseNamesById: Map<Long, String> = emptyMap(),
    ): Map<Long, List<ParsedQuiz>> {
        val params = courseIds.mapIndexed { idx, id -> "courseids[$idx]" to id.toString() }
        val summary = "courseIds=${courseIds.take(15)}${if (courseIds.size > 15) "+${courseIds.size - 15}" else ""}"
        val rawJson = callRestFunction(
            wsFunction = FN_GET_QUIZZES_BY_COURSES,
            params = params,
            requestSummary = summary,
        )
        return MoodleQuizParsers.parseQuizzesByCoursesJson(
            rawJson = rawJson,
            requestedCourseIds = courseIds,
            baseUrl = normalizedBaseUrl,
            courseNamesById = courseNamesById,
        )
    }

    /**
     * Fetches the current student's attempts for a quiz (`mod_quiz_get_user_attempts`, read-only).
     */
    suspend fun getQuizUserAttempts(
        quizId: Long,
        maxGrade: Double = 0.0,
        sumGradesMax: Double = 0.0,
    ): List<QuizAttemptSummary> {
        val userId = getOrResolveUserId()
        val rawJson = callRestFunction(
            wsFunction = FN_GET_QUIZ_USER_ATTEMPTS,
            params = listOf(
                "quizid" to quizId.toString(),
                "userid" to userId.toString(),
                "status" to "all",
                "includepreviews" to "0",
            ),
            requestSummary = "quizId=$quizId, userId=$userId",
        )
        return MoodleQuizParsers.parseUserAttemptsJson(
            rawJson = rawJson,
            maxGrade = maxGrade,
            sumGradesMax = sumGradesMax,
        )
    }

    /**
     * Fetches the current student's best grade for a quiz (`mod_quiz_get_user_best_grade`, read-only).
     */
    suspend fun getQuizUserBestGrade(
        quizId: Long,
        maxGrade: Double = 0.0,
    ): ParsedQuizBestGrade {
        val userId = getOrResolveUserId()
        val rawJson = callRestFunction(
            wsFunction = FN_GET_QUIZ_USER_BEST_GRADE,
            params = listOf(
                "quizid" to quizId.toString(),
                "userid" to userId.toString(),
            ),
            requestSummary = "quizId=$quizId, userId=$userId",
        )
        return MoodleQuizParsers.parseUserBestGradeJson(
            rawJson = rawJson,
            maxGrade = maxGrade,
        )
    }

    /**
     * Fetches quiz access rules, review capability, and prevent-access reasons (`mod_quiz_get_quiz_access_information`).
     */
    suspend fun getQuizAccessInformation(quizId: Long): ParsedQuizAccessInfo {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_QUIZ_ACCESS_INFO,
            params = listOf("quizid" to quizId.toString()),
            requestSummary = "quizId=$quizId",
        )
        return MoodleQuizParsers.parseQuizAccessInfoJson(rawJson)
    }

    /**
     * Fetches read-only review questions, answers, marks & feedback for a finished attempt
     * (`mod_quiz_get_attempt_review` with `page = -1` to load all questions in 1 call).
     */
    suspend fun getQuizAttemptReview(
        attemptId: Long,
        maxGrade: Double = 0.0,
    ): ParsedQuizAttemptPayload {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_QUIZ_ATTEMPT_REVIEW,
            params = listOf(
                "attemptid" to attemptId.toString(),
                "page" to "-1",
            ),
            requestSummary = "attemptId=$attemptId, page=-1",
        )
        return MoodleQuizParsers.parseAttemptReviewJson(
            rawJson = rawJson,
            baseUrl = normalizedBaseUrl,
            maxGrade = maxGrade,
        ) ?: throw MoodleRestException(
            endpoint = FN_GET_QUIZ_ATTEMPT_REVIEW,
            httpStatus = 200,
            errorCode = "empty_review",
            message = "Could not parse attempt review response",
            responseSnippet = rawJson,
        )
    }

    /**
     * Fetches read-only question HTML for a single page of an ALREADY IN-PROGRESS attempt
     * (`mod_quiz_get_attempt_data`). Never creates or modifies attempts.
     */
    suspend fun getQuizAttemptData(
        attemptId: Long,
        page: Int,
    ): ParsedQuizAttemptPayload {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_QUIZ_ATTEMPT_DATA,
            params = listOf(
                "attemptid" to attemptId.toString(),
                "page" to page.toString(),
            ),
            requestSummary = "attemptId=$attemptId, page=$page",
        )
        return MoodleQuizParsers.parseAttemptDataJson(
            rawJson = rawJson,
            baseUrl = normalizedBaseUrl,
        ) ?: throw MoodleRestException(
            endpoint = FN_GET_QUIZ_ATTEMPT_DATA,
            httpStatus = 200,
            errorCode = "empty_attempt_data",
            message = "Could not parse attempt data response",
            responseSnippet = rawJson,
        )
    }

    /**
     * Returns `true` only when [url] matches this Moodle server's exact scheme, host, and port
     * (without embedded userinfo credentials). Prevents token/session leakage to external hosts,
     * lookalike domains, or scheme downgrades (`http://` when [baseUrl] is `https://`).
     */
    fun isSameMoodleOrigin(url: HttpUrl): Boolean {
        val base = baseHttpUrl ?: return false
        return url.username.isEmpty() &&
            url.password.isEmpty() &&
            url.scheme.equals(base.scheme, ignoreCase = true) &&
            url.host.equals(base.host, ignoreCase = true) &&
            url.port == base.port
    }

    fun isSameMoodleOrigin(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        return isSameMoodleOrigin(parsed)
    }

    /**
     * Normalizes Moodle `/pluginfile.php/` URLs (such as `mod_forum_get_discussion_posts`
     * `stored_file_exporter` attachments) to `/webservice/pluginfile.php/` and appends `token=<wstoken>`.
     * Only operates on URLs strictly matching this Moodle origin; external or downgraded URLs are
     * returned unchanged without acquiring or appending any token.
     */
    suspend fun authenticatePluginFileUrl(
        url: String,
        forceRefreshToken: Boolean = false,
    ): String {
        if (url.isBlank()) return url
        val wsUrl = toWebservicePluginFileUrl(url) ?: return url
        val parsedWs = wsUrl.toHttpUrlOrNull() ?: return url
        if (!forceRefreshToken && hasQueryParam(parsedWs, "token")) return wsUrl
        if (forceRefreshToken) {
            cachedToken = null
        }
        val token = runCatching { getOrAcquireToken(forceRefresh = forceRefreshToken) }.getOrNull() ?: return wsUrl
        val builder = parsedWs.newBuilder()
        removeQueryParamIgnoreCase(builder, parsedWs, "token")
        return builder.addQueryParameter("token", token).build().toString()
    }

    /**
     * Converts either a `/pluginfile.php/...` URL on this Moodle origin or an existing
     * `/webservice/pluginfile.php/...` URL on this Moodle origin into its
     * `/webservice/pluginfile.php/...` form.
     * Returns `null` if [url] does not belong to this Moodle origin or is not a pluginfile path.
     */
    fun toWebservicePluginFileUrl(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (!isSameMoodleOrigin(parsed)) return null
        val encodedPath = parsed.encodedPath
        if (WEBSERVICE_PLUGINFILE_PATH_REGEX.containsMatchIn(encodedPath)) {
            return parsed.toString()
        }
        if (!PLUGINFILE_PATH_REGEX.containsMatchIn(encodedPath)) return null
        val rewrittenPath = encodedPath.replaceFirst(PLUGINFILE_PATH_REPLACE_REGEX, "/webservice/pluginfile.php")
        return parsed.newBuilder()
            .encodedPath(rewrittenPath)
            .build()
            .toString()
    }

    /**
     * Converts a `/webservice/pluginfile.php/...` URL (with optional `token=`) to a cookie-authenticated
     * `/pluginfile.php/...` URL for MoodleSession fallback downloads.
     */
    fun toCookiePluginFileUrl(url: String): String {
        val parsed = url.trim().toHttpUrlOrNull()
        if (parsed != null && isSameMoodleOrigin(parsed)) {
            val builder = parsed.newBuilder()
            removeQueryParamIgnoreCase(builder, parsed, "token")
            val rewrittenPath = parsed.encodedPath.replaceFirst(
                WEBSERVICE_PLUGINFILE_PATH_REPLACE_REGEX,
                "/pluginfile.php",
            )
            return builder.encodedPath(rewrittenPath).build().toString()
        }
        val withoutToken = stripQueryParam(url, "token")
        return withoutToken.replaceFirst(Regex("(?i)/webservice/pluginfile\\.php(?=/|$)"), "/pluginfile.php")
    }

    private fun hasQueryParam(url: HttpUrl, paramName: String): Boolean {
        for (i in 0 until url.querySize) {
            if (url.queryParameterName(i).equals(paramName, ignoreCase = true) &&
                !url.queryParameterValue(i).isNullOrBlank()
            ) {
                return true
            }
        }
        return false
    }

    private fun removeQueryParamIgnoreCase(
        builder: HttpUrl.Builder,
        original: HttpUrl,
        paramName: String,
    ) {
        val matchingNames = linkedSetOf<String>()
        for (i in 0 until original.querySize) {
            val name = original.queryParameterName(i)
            if (name.equals(paramName, ignoreCase = true)) {
                matchingNames.add(name)
            }
        }
        for (name in matchingNames) {
            builder.removeAllQueryParameters(name)
        }
    }

    private fun stripQueryParam(url: String, paramName: String): String {
        val cleaned = url.replace(Regex("(?i)([?&])$paramName=[^&#]*"), "$1")
            .replace("?&", "?")
            .replace("&&", "&")
        return cleaned.trimEnd('?', '&')
    }

    fun clearCachedToken() {
        cachedToken = null
        cachedUserId = null
        wafCooldownUntilMs = 0L
    }

    private suspend fun callRestFunction(
        wsFunction: String,
        params: List<Pair<String, String>>,
        requestSummary: String,
    ): String = withContext(Dispatchers.IO) {
        if (isInWafCooldown()) {
            throw createCooldownException(wsFunction)
        }
        var attempt = 0
        while (true) {
            val token = getOrAcquireToken(forceRefresh = attempt > 0)
            val formBuilder = FormBody.Builder()
                .add("wstoken", token)
                .add("wsfunction", wsFunction)
                .add("moodlewsrestformat", "json")
            for ((k, v) in params) {
                formBuilder.add(k, v)
            }

            val request = Request.Builder()
                .url("$normalizedBaseUrl/$ENDPOINT_REST_SERVER")
                .post(formBuilder.build())
                .header("Accept", "application/json")
                .build()

            val (code, body) = restSemaphore.withPermit {
                awaitPacedDispatchSlot(wsFunction)
                try {
                    httpClient.newCall(request).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                } catch (e: IOException) {
                    throw MoodleRestException(
                        endpoint = wsFunction,
                        httpStatus = null,
                        errorCode = "network_error",
                        message = e.message ?: "Network error calling $wsFunction",
                        cause = e,
                    )
                }
            }

            if (code !in 200..299) {
                throw tripWafCooldownIfNeeded(wsFunction, code, body)
            }

            val restErr = MoodleAnnouncementParsers.parseRestException(body)
            if (restErr == null) {
                return@withContext body
            }

            // Single-flight refresh once on invalidtoken/accessexception
            if (restErr.isTokenError && attempt == 0) {
                cachedToken = null
                credentialProvider.clearMobileToken()
                attempt++
                continue
            }

            throw MoodleRestException(
                endpoint = wsFunction,
                httpStatus = code,
                errorCode = restErr.errorCode,
                message = restErr.message,
                responseSnippet = body,
            )
        }
        error("Unreachable")
    }

    suspend fun logFailure(
        error: Throwable,
        fallbackEndpoint: String,
        requestSummary: String,
        usedFallback: Boolean,
    ) {
        if (error is MoodleRestException && error.isCooldownShortCircuit) {
            return
        }
        val sink = errorSink ?: return
        when (error) {
            is MoodleRestException -> sink.record(
                endpoint = error.endpoint,
                httpStatus = error.httpStatus,
                errorCode = error.errorCode,
                errorMessage = error.message,
                requestSummary = requestSummary,
                responseSnippet = error.responseSnippet,
                usedFallback = usedFallback,
            )
            is IncompleteDeadlineResponse -> sink.record(
                endpoint = fallbackEndpoint,
                httpStatus = null,
                errorCode = "incomplete_deadline:${error.reasonCode}",
                errorMessage = error.message ?: "Moodle returned incomplete deadline data. Cached items were kept.",
                requestSummary = requestSummary,
                responseSnippet = null,
                usedFallback = usedFallback,
            )
            else -> sink.record(
                endpoint = fallbackEndpoint,
                httpStatus = null,
                errorCode = error::class.simpleName,
                errorMessage = error.message ?: "Unexpected REST API error",
                requestSummary = requestSummary,
                responseSnippet = null,
                usedFallback = usedFallback,
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT_REQUESTS = 2
        const val DEFAULT_MIN_REQUEST_SPACING_MS = 150L
        const val DEFAULT_WAF_COOLDOWN_MS = 15_000L

        const val SERVICE_MOBILE_APP = "moodle_mobile_app"
        const val ENDPOINT_LOGIN_TOKEN = "login/token.php"
        const val ENDPOINT_REST_SERVER = "webservice/rest/server.php"
        const val FN_GET_FORUMS_BY_COURSES = "mod_forum_get_forums_by_courses"
        const val FN_GET_FORUM_DISCUSSIONS = "mod_forum_get_forum_discussions"
        const val FN_GET_DISCUSSION_POSTS = "mod_forum_get_discussion_posts"
        const val FN_GET_COURSE_CONTENTS = "core_course_get_contents"
        const val FN_GET_PAGES_BY_COURSES = "mod_page_get_pages_by_courses"
        const val FN_GET_SITE_INFO = "core_webservice_get_site_info"
        const val FN_GET_ASSIGNMENTS = "mod_assign_get_assignments"
        const val FN_GET_SUBMISSION_STATUS = "mod_assign_get_submission_status"
        const val FN_GET_GRADE_ITEMS = "gradereport_user_get_grade_items"
        const val FN_GET_OVERVIEW_GRADES = "gradereport_overview_get_course_grades"
        const val FN_GET_QUIZZES_BY_COURSES = "mod_quiz_get_quizzes_by_courses"
        const val FN_GET_QUIZ_USER_ATTEMPTS = "mod_quiz_get_user_attempts"
        const val FN_GET_QUIZ_USER_BEST_GRADE = "mod_quiz_get_user_best_grade"
        const val FN_GET_QUIZ_ACCESS_INFO = "mod_quiz_get_quiz_access_information"
        const val FN_GET_QUIZ_ATTEMPT_REVIEW = "mod_quiz_get_attempt_review"
        const val FN_GET_QUIZ_ATTEMPT_DATA = "mod_quiz_get_attempt_data"

        private val WEBSERVICE_PLUGINFILE_PATH_REGEX = Regex("(?i)/webservice/pluginfile\\.php(?:/|$)")
        private val WEBSERVICE_PLUGINFILE_PATH_REPLACE_REGEX = Regex("(?i)/webservice/pluginfile\\.php(?=/|$)")
        private val PLUGINFILE_PATH_REGEX = Regex("(?i)/pluginfile\\.php(?:/|$)")
        private val PLUGINFILE_PATH_REPLACE_REGEX = Regex("(?i)/pluginfile\\.php(?=/|$)")

        /**
         * Identifies Akamai Edge / WAF / rate-limit blocks (HTTP 429 or HTML HTTP 403 Access Denied).
         * Normal Moodle REST API errors return HTTP 200 JSON.
         */
        fun isWafOrRateLimitResponse(httpStatus: Int, body: String): Boolean {
            if (httpStatus == 429) return true
            if (httpStatus != 403) return false
            val lower = body.lowercase()
            return lower.contains("edgesuite.net") ||
                lower.contains("access denied") ||
                lower.contains("reference&#32;&#35;") ||
                lower.contains("reference #") ||
                lower.contains("akamai") ||
                lower.contains("<html")
        }
    }
}
