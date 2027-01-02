package com.betterbgu.app.e2e.server

import com.betterbgu.app.core.network.MoodleApiClient
import com.betterbgu.app.e2e.fixtures.BguFixtures
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

data class RecordedMoodleCall(
    val method: String,
    val path: String,
    val wsFunction: String?,
    val cookieHeader: String?,
    val body: String,
)

/**
 * Stateful local [MockWebServer] simulating BGU Moodle 4.5 (`MOODLE_405_STABLE`):
 * - Web auth (`/moodle/login/index.php` + `/moodle/my/` + `MoodleSession` / `sesskey`)
 * - Mobile REST (`/moodle/login/token.php` + `/moodle/webservice/rest/server.php`)
 * - Course catalog AJAX (`block_mycourses` + `core_course` fallback)
 * - BGU custom video endpoints & `/webservice/pluginfile.php/` downloads
 * - Fault injection (offline, Akamai 403 WAF, REST 500, session expiry, password invalidation)
 * - Request audit trail for security and read-only quiz assertions
 */
class FakeMoodleServer {

    private val server = MockWebServer()

    val validCredentials = ConcurrentHashMap<String, String>().apply {
        put(BguFixtures.DEFAULT_USERNAME, BguFixtures.DEFAULT_PASSWORD)
        put(BguFixtures.SECOND_USERNAME, BguFixtures.SECOND_PASSWORD)
    }

    val coursesByUser = ConcurrentHashMap<String, List<BguFixtures.FakeCourse>>().apply {
        put(BguFixtures.DEFAULT_USERNAME, BguFixtures.defaultCourses())
        put(BguFixtures.SECOND_USERNAME, BguFixtures.student2Courses())
    }

    val recordedCalls = CopyOnWriteArrayList<RecordedMoodleCall>()

    @Volatile
    var offline: Boolean = false

    @Volatile
    var failBlockMyCourses: Boolean = false

    @Volatile
    var expireNextAuthenticatedRequest: Boolean = false

    val syllabusLinkOverrideByCourseId = ConcurrentHashMap<Long, String>()
    val coursesWithoutSyllabus = ConcurrentHashMap.newKeySet<Long>().apply {
        add(BguFixtures.COURSE_ALGO_ID)
    }
    val malformedCourseViewIds = ConcurrentHashMap.newKeySet<Long>()
    val syllabusHtmlOverride = ConcurrentHashMap<String, String>()
    val syllabus404Ids = ConcurrentHashMap.newKeySet<Long>()

    private val akamai403Remaining = AtomicInteger(0)
    private val rest500Functions = ConcurrentHashMap.newKeySet<String>()
    private val sessionToUser = ConcurrentHashMap<String, String>()
    private val tokenToUser = ConcurrentHashMap<String, String>()
    private val sessionCounter = AtomicInteger(1)
    private val tokenCounter = AtomicInteger(1)

    val baseUrl: String
        get() = server.url("/moodle").toString().trimEnd('/')

    fun start() {
        server.dispatcher = dispatcher
        server.start()
    }

    fun shutdown() {
        runCatching { server.shutdown() }
    }

    fun failNextWithAkamai403(count: Int = 1) {
        akamai403Remaining.set(count)
    }

    fun failRestFunctionWith500(wsFunction: String) {
        rest500Functions.add(wsFunction)
    }

    fun clearRest500Failures() {
        rest500Functions.clear()
    }

    fun invalidatePassword(username: String, newPassword: String) {
        validCredentials[username] = newPassword
        sessionToUser.entries.removeIf { it.value == username }
        tokenToUser.entries.removeIf { it.value == username }
    }

    fun expireAllSessions() {
        sessionToUser.clear()
    }

    fun seedActiveSession(
        username: String = BguFixtures.DEFAULT_USERNAME,
        sessionCookieValue: String = "seed_session_1",
        tokenValue: String = "SEED_WSTOKEN_1",
    ) {
        sessionToUser[sessionCookieValue] = username
        tokenToUser[tokenValue] = username
    }

    fun hasAnyQuizWriteAttempt(): Boolean {
        val forbiddenFunctions = setOf(
            "mod_quiz_start_attempt",
            "mod_quiz_save_attempt",
            "mod_quiz_process_attempt",
        )
        return recordedCalls.any { call ->
            call.wsFunction in forbiddenFunctions ||
                call.path.contains("/mod/quiz/startattempt.php", ignoreCase = true) ||
                call.path.contains("/mod/quiz/processattempt.php", ignoreCase = true)
        }
    }

    private val dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val method = request.method.orEmpty()
            val body = request.body.readUtf8()
            val params = parseFormBody(body)
            val wsFunction = params["wsfunction"]
            val cookieHeader = request.getHeader("Cookie")

            recordedCalls.add(
                RecordedMoodleCall(
                    method = method,
                    path = path,
                    wsFunction = wsFunction,
                    cookieHeader = cookieHeader,
                    body = body,
                ),
            )

            if (offline) {
                return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
            }

            if (akamai403Remaining.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                return MockResponse()
                    .setResponseCode(403)
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .setBody(BguFixtures.akamaiAccessDeniedHtml())
            }

            return when {
                path == "/moodle/login/index.php" && method == "GET" -> handleLoginGet()
                path == "/moodle/login/index.php" && method == "POST" -> handleLoginPost(params)
                path == "/moodle/login/token.php" -> handleTokenRequest(params)
                path.startsWith("/moodle/my/") -> handleMyDashboard(cookieHeader)
                path.startsWith("/moodle/lib/ajax/service.php") -> handleAjaxService(cookieHeader, body)
                path.startsWith("/moodle/webservice/rest/server.php") -> handleRestServer(params)
                path.startsWith("/moodle/webservice/pluginfile.php/") -> handlePluginFile(path)
                path.startsWith("/moodle/blocks/video/videoslist.php") ||
                    path.startsWith("/moodle/local/bguvideos/videoslist.php") -> handleVideosList(cookieHeader)
                path.startsWith("/moodle/blocks/video/viewvideo.php") ||
                    path.startsWith("/moodle/local/bguvideos/viewvideo.php") -> handleViewVideo(cookieHeader)
                path.startsWith("/moodle/mod/forum/view.php") -> handleForumHtmlFallback(cookieHeader)
                path.startsWith("/moodle/mod/zoom/") -> MockResponse().setBody(BguFixtures.zoomHtmlFallback(baseUrl))
                path.startsWith("/moodle/local/syllabus_creator/syllabus_view.php") ->
                    handleSyllabusView(path, cookieHeader)
                path.startsWith("/moodle/course/view.php") -> handleCourseView(path, cookieHeader)
                else -> MockResponse().setResponseCode(404).setBody("Not found: $path")
            }
        }
    }

    private fun handleCourseView(path: String, cookieHeader: String?): MockResponse {
        val courseId = Regex("[?&]id=(\\d+)").find(path)?.groupValues?.get(1)?.toLongOrNull() ?: BguFixtures.COURSE_OS_ID
        if (courseId in malformedCourseViewIds) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><body><div>Unexpected broken page without Moodle course wrapper</div></body></html>")
        }
        val syllabusHref = when {
            courseId in coursesWithoutSyllabus -> null
            syllabusLinkOverrideByCourseId.containsKey(courseId) -> syllabusLinkOverrideByCourseId[courseId]
            else -> "$baseUrl/local/syllabus_creator/syllabus_view.php?id=${BguFixtures.SYLLABUS_OS_ID}&amp;preview=1&amp;state=2"
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(BguFixtures.courseViewHtml(baseUrl = baseUrl, syllabusHref = syllabusHref))
    }

    private fun handleSyllabusView(path: String, cookieHeader: String?): MockResponse {
        if (resolveAuthenticatedUser(cookieHeader) == null) {
            return MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/moodle/login/index.php")
        }
        val syllabusId = Regex("[?&]id=(\\d+)").find(path)?.groupValues?.get(1)?.toLongOrNull() ?: BguFixtures.SYLLABUS_OS_ID
        val state = Regex("[?&]state=(\\d+)").find(path)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        if (syllabusId in syllabus404Ids) {
            return MockResponse().setResponseCode(404).setBody("Not found")
        }
        val override = syllabusHtmlOverride["$syllabusId:$state"] ?: syllabusHtmlOverride["$syllabusId"]
        val html = override ?: when {
            syllabusId == BguFixtures.SYLLABUS_SINGLE_LANG_ID && state == 1 ->
                BguFixtures.hebrewUnavailablePlaceholderHtml(baseUrl, syllabusId)
            syllabusId == BguFixtures.SYLLABUS_SINGLE_LANG_ID && state == 2 ->
                BguFixtures.englishSyllabusHtml(baseUrl, syllabusId, title = "Writing Love in Renaissance England")
            state == 1 -> BguFixtures.hebrewSyllabusHtml(baseUrl, syllabusId)
            else -> BguFixtures.englishSyllabusHtml(baseUrl, syllabusId)
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(html)
    }

    private fun handleLoginGet(): MockResponse {
        val preId = sessionCounter.getAndIncrement()
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .addHeader("Set-Cookie", "MoodleSession=prelogin_$preId; Path=/moodle")
            .setBody(
                """
                <html><body>
                <form id="login" method="post" action="/moodle/login/index.php">
                  <input type="hidden" name="logintoken" value="LOGIN_TOK_$preId" />
                  <input id="anchor" type="hidden" name="anchor" value="" />
                </form>
                </body></html>
                """.trimIndent(),
            )
    }

    private fun handleLoginPost(params: Map<String, String>): MockResponse {
        val username = params["username"].orEmpty()
        val password = params["password"].orEmpty()
        val expected = validCredentials[username]
        if (expected == null || expected != password) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .setBody(
                    """
                    <html><body>
                    <div class="alert alert-danger">Invalid login, please try again</div>
                    <form id="login" method="post">
                      <input type="hidden" name="logintoken" value="RETRY_TOK" />
                    </form>
                    </body></html>
                    """.trimIndent(),
                )
        }
        val sessionId = "auth_session_${sessionCounter.getAndIncrement()}"
        sessionToUser[sessionId] = username
        return MockResponse()
            .setResponseCode(302)
            .addHeader("Set-Cookie", "MoodleSession=$sessionId; Path=/moodle")
            .addHeader("Location", "/moodle/my/")
    }

    private fun handleTokenRequest(params: Map<String, String>): MockResponse {
        val username = params["username"].orEmpty()
        val password = params["password"].orEmpty()
        val expected = validCredentials[username]
        if (expected == null || expected != password) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":"Invalid login, please try again","errorcode":"invalidlogin"}""")
        }
        val token = "WSTOKEN_${tokenCounter.getAndIncrement()}"
        tokenToUser[token] = username
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody("""{"token":"$token"}""")
    }

    private fun handleMyDashboard(cookieHeader: String?): MockResponse {
        val user = resolveAuthenticatedUser(cookieHeader)
        if (user == null) {
            return MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/moodle/login/index.php")
        }
        val sk = "SESSKEY_${sessionCounter.getAndIncrement()}"
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(
                """
                <html><head>
                  <script>M.cfg = {"sesskey":"$sk"};</script>
                </head><body>
                  <a href="/moodle/login/logout.php?sesskey=$sk">Log out</a>
                </body></html>
                """.trimIndent(),
            )
    }

    private fun handleAjaxService(cookieHeader: String?, body: String): MockResponse {
        if (expireNextAuthenticatedRequest) {
            expireNextAuthenticatedRequest = false
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""[{"error":true,"exception":{"errorcode":"servicerequireslogin","message":"Session expired"}}]""")
        }
        val user = resolveAuthenticatedUser(cookieHeader)
            ?: return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""[{"error":true,"exception":{"errorcode":"servicerequireslogin","message":"Not logged in"}}]""")

        if (failBlockMyCourses && body.contains(MoodleApiClient.METHOD_BLOCK_MYCOURSES)) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""[{"error":true,"exception":{"errorcode":"invalidrecord","message":"block unavailable"}}]""")
        }

        val allCourses = coursesByUser[user].orEmpty()
        val filtered = when {
            body.contains("\"classification\":\"favourites\"") -> allCourses.filter { it.isFavourite }
            body.contains("\"classification\":\"inprogress\"") -> allCourses.filter { it.isInProgress }
            else -> allCourses
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(BguFixtures.coursesAjaxJson(filtered, baseUrl))
    }

    private fun handleRestServer(params: Map<String, String>): MockResponse {
        val token = params["wstoken"].orEmpty()
        val wsFunction = params["wsfunction"].orEmpty()
        val user = tokenToUser[token]
        if (user == null) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"exception":"moodle_exception","errorcode":"invalidtoken","message":"Invalid token"}""")
        }
        if (wsFunction in rest500Functions) {
            return MockResponse()
                .setResponseCode(500)
                .addHeader("Content-Type", "text/html")
                .setBody("Internal Server Error")
        }
        val responseBody = when (wsFunction) {
            "core_webservice_get_site_info" -> BguFixtures.siteInfoJson(username = user)
            "core_course_get_contents" -> {
                val courseId = params["courseid"]?.toLongOrNull() ?: BguFixtures.COURSE_OS_ID
                BguFixtures.courseContentsJson(courseId = courseId, baseUrl = baseUrl)
            }
            "mod_forum_get_forums_by_courses" -> {
                val courseId = params["courseids[0]"]?.toLongOrNull() ?: BguFixtures.COURSE_OS_ID
                BguFixtures.forumsByCoursesJson(courseId = courseId)
            }
            "mod_forum_get_forum_discussions" -> {
                val forumId = params["forumid"]?.toLongOrNull() ?: BguFixtures.FORUM_NEWS_ID
                BguFixtures.discussionsJson(forumId = forumId)
            }
            "mod_forum_get_discussion_posts" -> {
                val discussionId = params["discussionid"]?.toLongOrNull() ?: BguFixtures.DISCUSSION_WELCOME_ID
                BguFixtures.discussionPostsJson(discussionId = discussionId)
            }
            "mod_assign_get_assignments" -> {
                val courseId = params["courseids[0]"]?.toLongOrNull() ?: BguFixtures.COURSE_OS_ID
                BguFixtures.assignmentsJson(courseId = courseId)
            }
            "mod_assign_get_submission_status" -> BguFixtures.assignmentSubmissionStatusJson()
            "mod_quiz_get_quizzes_by_courses" -> {
                val courseId = params["courseids[0]"]?.toLongOrNull() ?: BguFixtures.COURSE_OS_ID
                BguFixtures.quizzesByCoursesJson(courseId = courseId)
            }
            "mod_quiz_get_user_attempts" -> {
                val quizId = params["quizid"]?.toLongOrNull() ?: BguFixtures.QUIZ_1_ID
                BguFixtures.quizUserAttemptsJson(quizId)
            }
            "mod_quiz_get_user_best_grade" -> {
                val quizId = params["quizid"]?.toLongOrNull() ?: BguFixtures.QUIZ_1_ID
                if (quizId == BguFixtures.QUIZ_1_ID) {
                    """{"hasgrade":true,"grade":90.0,"warnings":[]}"""
                } else {
                    """{"hasgrade":false,"warnings":[]}"""
                }
            }
            "mod_quiz_get_quiz_access_information" -> """{"canattempt":true,"canmanage":false,"canpreview":false,"canreviewmyattempts":true,"canviewreports":false,"accessrules":[],"activerulenames":[],"preventaccessreasons":[],"warnings":[]}"""
            "mod_quiz_get_attempt_review" -> BguFixtures.quizAttemptReviewJson()
            "gradereport_user_get_grade_items" -> {
                val courseId = params["courseid"]?.toLongOrNull() ?: BguFixtures.COURSE_OS_ID
                BguFixtures.gradeItemsJson(courseId = courseId)
            }
            else -> """{"exception":"dml_missing_record_exception","errorcode":"invalidrecord","message":"Unhandled wsfunction: $wsFunction"}"""
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(responseBody)
    }

    private fun handlePluginFile(path: String): MockResponse {
        val bytes = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n".toByteArray(Charsets.US_ASCII)
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/pdf")
            .setBody(Buffer().write(bytes))
    }

    private fun handleVideosList(cookieHeader: String?): MockResponse {
        if (resolveAuthenticatedUser(cookieHeader) == null) {
            return MockResponse().setResponseCode(302).addHeader("Location", "/moodle/login/index.php")
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(BguFixtures.videosListHtml(baseUrl))
    }

    private fun handleViewVideo(cookieHeader: String?): MockResponse {
        if (resolveAuthenticatedUser(cookieHeader) == null) {
            return MockResponse().setResponseCode(302).addHeader("Location", "/moodle/login/index.php")
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(BguFixtures.viewVideoHtml(baseUrl))
    }

    private fun handleForumHtmlFallback(cookieHeader: String?): MockResponse {
        if (resolveAuthenticatedUser(cookieHeader) == null) {
            return MockResponse().setResponseCode(302).addHeader("Location", "/moodle/login/index.php")
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .setBody(BguFixtures.boostAnnouncementsFallbackHtml(baseUrl))
    }

    private fun resolveAuthenticatedUser(cookieHeader: String?): String? {
        if (cookieHeader.isNullOrBlank()) return null
        val cookieValue = cookieHeader.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("MoodleSession=") }
            ?.substringAfter("MoodleSession=")
            ?: return null
        return sessionToUser[cookieValue]
    }

    private fun parseFormBody(body: String): Map<String, String> {
        if (body.isBlank() || body.trimStart().startsWith("[") || body.trimStart().startsWith("{")) {
            return emptyMap()
        }
        val result = LinkedHashMap<String, String>()
        for (pair in body.split('&')) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            result[urlDecode(key)] = urlDecode(value)
        }
        return result
    }

    private fun urlDecode(raw: String): String =
        runCatching { URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
}
