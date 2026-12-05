package com.betterbgu.app.core.network

import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class MoodleRestException(
    val endpoint: String,
    val httpStatus: Int?,
    val errorCode: String?,
    override val message: String,
    val responseSnippet: String? = null,
) : IOException(message)

/**
 * High-efficiency Moodle Mobile REST API client (`login/token.php` + `webservice/rest/server.php`).
 * Live-verified enabled on BGU Moodle (`enablemobilewebservice=1`, `typeoflogin=1`).
 * Automatically logs any failed REST call into `ApiErrorSink` with secrets redacted.
 */
class MoodleMobileClient(
    private val httpClient: OkHttpClient,
    private val credentialProvider: CredentialProvider,
    private val errorSink: ApiErrorSink? = null,
    val baseUrl: String = MoodleHttpClient.BASE_URL,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val tokenMutex = Mutex()

    @Volatile
    private var cachedToken: String? = null

    suspend fun getOrAcquireToken(forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            cachedToken?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        }
        tokenMutex.withLock {
            if (!forceRefresh) {
                cachedToken?.takeIf { it.isNotBlank() }?.let { return@withLock it }
                credentialProvider.getMobileToken()?.takeIf { it.isNotBlank() }?.let { stored ->
                    cachedToken = stored
                    return@withLock stored
                }
            }

            val creds = credentialProvider.getCredentials()
                ?: throw MoodleRestException(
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

            val bodyAndCode = try {
                httpClient.newCall(request).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
            } catch (e: IOException) {
                throw MoodleRestException(
                    endpoint = ENDPOINT_LOGIN_TOKEN,
                    httpStatus = null,
                    errorCode = "network_error",
                    message = e.message ?: "Network error requesting mobile token",
                )
            }

            val (code, body) = bodyAndCode
            if (code !in 200..299) {
                throw MoodleRestException(
                    endpoint = ENDPOINT_LOGIN_TOKEN,
                    httpStatus = code,
                    errorCode = "http_$code",
                    message = "login/token.php returned HTTP $code",
                    responseSnippet = body,
                )
            }

            val (token, err) = MoodleAnnouncementParsers.parseMobileTokenResponse(body)
            if (token != null) {
                cachedToken = token
                credentialProvider.saveMobileToken(token)
                return@withLock token
            }

            throw MoodleRestException(
                endpoint = ENDPOINT_LOGIN_TOKEN,
                httpStatus = code,
                errorCode = err?.errorCode ?: "token_error",
                message = err?.message ?: "Failed to obtain Moodle mobile token",
                responseSnippet = body,
            )
        }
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
     * Fetches all course sections with resources, folders, and external URLs in 1 JSON request.
     */
    suspend fun getCourseContents(courseId: Long): List<ParsedCourseFile> {
        val rawJson = callRestFunction(
            wsFunction = FN_GET_COURSE_CONTENTS,
            params = listOf("courseid" to courseId.toString()),
            requestSummary = "courseId=$courseId",
        )
        return MoodleCourseFilesParsers.parseCourseContentsJson(
            rawJson = rawJson,
            courseId = courseId,
            baseUrl = normalizedBaseUrl,
        )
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
    suspend fun getAssignmentsByCourses(courseIds: List<Long>): List<ParsedAssignment> {
        val params = courseIds.mapIndexed { idx, id -> "courseids[$idx]" to id.toString() }
        val summary = "courseIds=${courseIds.take(15)}${if (courseIds.size > 15) "+${courseIds.size - 15}" else ""}"
        val rawJson = callRestFunction(
            wsFunction = FN_GET_ASSIGNMENTS,
            params = params,
            requestSummary = summary,
        )
        return MoodleAssignmentsGradesParsers.parseAssignmentsByCoursesJson(
            rawJson = rawJson,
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
     * Normalizes Moodle `/pluginfile.php/` URLs (such as `mod_forum_get_discussion_posts`
     * `stored_file_exporter` attachments) to `/webservice/pluginfile.php/` and appends `token=<wstoken>`.
     */
    suspend fun authenticatePluginFileUrl(
        url: String,
        forceRefreshToken: Boolean = false,
    ): String {
        if (url.isBlank()) return url
        val wsUrl = toWebservicePluginFileUrl(url) ?: return url
        if (!forceRefreshToken && wsUrl.contains("token=", ignoreCase = true)) return wsUrl
        if (forceRefreshToken) {
            cachedToken = null
        }
        val token = runCatching { getOrAcquireToken(forceRefresh = forceRefreshToken) }.getOrNull() ?: return wsUrl
        val stripped = stripQueryParam(wsUrl, "token")
        val separator = if (stripped.contains("?")) "&" else "?"
        return "$stripped${separator}token=$token"
    }

    /**
     * Converts either a `/pluginfile.php/...` URL on this Moodle base URL or an existing
     * `/webservice/pluginfile.php/...` URL into its `/webservice/pluginfile.php/...` form.
     * Returns `null` if [url] is not a Moodle pluginfile URL.
     */
    fun toWebservicePluginFileUrl(url: String): String? {
        if (url.isBlank()) return null
        if (url.contains("/webservice/pluginfile.php", ignoreCase = true)) return url
        if (!url.contains("/pluginfile.php", ignoreCase = true)) return null
        val isOwnMoodleHost = url.startsWith(normalizedBaseUrl, ignoreCase = true) ||
            runCatching {
                java.net.URI(url).host.equals(java.net.URI(normalizedBaseUrl).host, ignoreCase = true)
            }.getOrDefault(false)
        if (!isOwnMoodleHost) return null
        return url.replaceFirst(Regex("(?i)/pluginfile\\.php"), "/webservice/pluginfile.php")
    }

    /**
     * Converts a `/webservice/pluginfile.php/...` URL (with optional `token=`) to a cookie-authenticated
     * `/pluginfile.php/...` URL for MoodleSession fallback downloads.
     */
    fun toCookiePluginFileUrl(url: String): String {
        val withoutToken = stripQueryParam(url, "token")
        return withoutToken.replaceFirst(Regex("(?i)/webservice/pluginfile\\.php"), "/pluginfile.php")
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
    }

    private suspend fun callRestFunction(
        wsFunction: String,
        params: List<Pair<String, String>>,
        requestSummary: String,
    ): String = withContext(Dispatchers.IO) {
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

            val (code, body) = try {
                httpClient.newCall(request).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
            } catch (e: IOException) {
                throw MoodleRestException(
                    endpoint = wsFunction,
                    httpStatus = null,
                    errorCode = "network_error",
                    message = e.message ?: "Network error calling $wsFunction",
                )
            }

            if (code !in 200..299) {
                throw MoodleRestException(
                    endpoint = wsFunction,
                    httpStatus = code,
                    errorCode = "http_$code",
                    message = "$wsFunction returned HTTP $code",
                    responseSnippet = body,
                )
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
        const val SERVICE_MOBILE_APP = "moodle_mobile_app"
        const val ENDPOINT_LOGIN_TOKEN = "login/token.php"
        const val ENDPOINT_REST_SERVER = "webservice/rest/server.php"
        const val FN_GET_FORUMS_BY_COURSES = "mod_forum_get_forums_by_courses"
        const val FN_GET_FORUM_DISCUSSIONS = "mod_forum_get_forum_discussions"
        const val FN_GET_DISCUSSION_POSTS = "mod_forum_get_discussion_posts"
        const val FN_GET_COURSE_CONTENTS = "core_course_get_contents"
        const val FN_GET_SITE_INFO = "core_webservice_get_site_info"
        const val FN_GET_ASSIGNMENTS = "mod_assign_get_assignments"
        const val FN_GET_SUBMISSION_STATUS = "mod_assign_get_submission_status"
        const val FN_GET_GRADE_ITEMS = "gradereport_user_get_grade_items"
        const val FN_GET_OVERVIEW_GRADES = "gradereport_overview_get_course_grades"
    }
}
