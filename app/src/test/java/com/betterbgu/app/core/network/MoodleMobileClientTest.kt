package com.betterbgu.app.core.network

import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

private class FakeMobileCredentials(
    private var creds: StoredCredentials? = StoredCredentials("bguuser", "secretpass"),
    private var token: String? = null,
) : CredentialProvider {
    private val flow = MutableStateFlow(creds != null)
    override val hasCredentialsFlow: Flow<Boolean> = flow
    override suspend fun saveCredentials(username: String, password: String) {
        creds = StoredCredentials(username, password)
        flow.value = true
    }

    override suspend fun getCredentials(): StoredCredentials? = creds
    override suspend fun getUsername(): String? = creds?.username
    override suspend fun hasCredentials(): Boolean = creds != null
    override suspend fun saveMobileToken(token: String) {
        this.token = token
    }

    override suspend fun getMobileToken(): String? = token
    override suspend fun clearMobileToken() {
        token = null
    }

    override suspend fun clear() {
        creds = null
        token = null
        flow.value = false
    }
}

private data class RecordedApiError(
    val endpoint: String,
    val httpStatus: Int?,
    val errorCode: String?,
    val errorMessage: String,
    val usedFallback: Boolean,
)

private class FakeApiErrorSink : ApiErrorSink {
    val entries = mutableListOf<RecordedApiError>()
    override suspend fun record(
        endpoint: String,
        httpStatus: Int?,
        errorCode: String?,
        errorMessage: String,
        requestSummary: String,
        responseSnippet: String?,
        usedFallback: Boolean,
    ) {
        entries.add(RecordedApiError(endpoint, httpStatus, errorCode, errorMessage, usedFallback))
    }
}

class MoodleMobileClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `acquires token, refreshes once on invalidtoken, and fetches batch news forums and discussions`() =
        runTest {
            val tokenHits = AtomicInteger(0)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val body = request.body.readUtf8()
                    return when {
                        path == "/moodle/login/token.php" -> {
                            val n = tokenHits.incrementAndGet()
                            assertTrue(body.contains("service=moodle_mobile_app"))
                            MockResponse().setBody("""{"token":"TOKEN_$n"}""")
                        }

                        path == "/moodle/webservice/rest/server.php" && body.contains("wstoken=TOKEN_1") -> {
                            MockResponse().setBody("""{"exception":"moodle_exception","errorcode":"invalidtoken","message":"Invalid token"}""")
                        }

                        path == "/moodle/webservice/rest/server.php" && body.contains("wsfunction=mod_forum_get_forums_by_courses") -> {
                            MockResponse().setBody(
                                """[{"id":501,"course":68800,"type":"news","name":"הודעות","cmid":9001,"numdiscussions":2,"timemodified":1763200000}]""",
                            )
                        }

                        path == "/moodle/webservice/rest/server.php" && body.contains("wsfunction=mod_forum_get_forum_discussions") -> {
                            MockResponse().setBody(
                                """{"discussions":[{"discussion":7001,"subject":"Welcome","message":"<p>Hello class!</p>","userfullname":"Prof X","created":1763200000,"timemodified":1763200000,"numreplies":0,"pinned":true,"locked":false,"attachments":[]}]}""",
                            )
                        }

                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val creds = FakeMobileCredentials()
            val errorSink = FakeApiErrorSink()
            val mobile = MoodleMobileClient(
                httpClient = httpClient,
                credentialProvider = creds,
                errorSink = errorSink,
                baseUrl = server.url("/moodle").toString(),
            )

            val forums = mobile.getNewsForumsByCourses(listOf(68800L))
            assertEquals(2, tokenHits.get())
            assertEquals("TOKEN_2", creds.getMobileToken())
            assertEquals(501L, forums[68800L]?.forumId)

            val discussions = mobile.getForumDiscussions(forumId = 501L, forumCmId = 9001L, courseId = 68800L)
            assertEquals(1, discussions.size)
            assertEquals("Welcome", discussions[0].subject)
            assertTrue(errorSink.entries.isEmpty())
        }

    @Test
    fun `falls back to HTML scraping and logs failed REST call when Mobile REST returns error`() =
        runTest {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path == "/moodle/login/token.php" -> {
                            MockResponse().setBody("""{"error":"Web services disabled","errorcode":"servicenotavailable"}""")
                        }

                        path == "/moodle/my/" -> {
                            MockResponse().setBody(
                                """<script>M.cfg={"sesskey":"SK_OK_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_OK_1">Out</a>""",
                            )
                        }

                        path == "/moodle/course/view.php?id=68800" -> {
                            MockResponse().setBody(
                                """<div id="section-0"><li class="activity modtype_forum"><a href="/moodle/mod/forum/view.php?id=4444">הודעות</a></li></div>""",
                            )
                        }

                        path == "/moodle/mod/forum/view.php?id=4444" -> {
                            MockResponse().setBody(
                                """
                                <table class="discussion-list"><tbody>
                                  <tr class="discussion">
                                    <th class="topic"><a href="/moodle/mod/forum/discuss.php?d=999">Fallback Notice</a></th>
                                    <td class="author">Prof Y</td>
                                    <td class="created"><time datetime="2025-11-20T08:00:00Z">20/11/2025</time></td>
                                    <td class="replies">0</td>
                                  </tr>
                                </tbody></table>
                                """.trimIndent(),
                            )
                        }

                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val creds = FakeMobileCredentials()
            val errorSink = FakeApiErrorSink()
            val baseUrl = server.url("/moodle").toString()
            val authManager = MoodleAuthManager(httpClient, cookieJar, creds, baseUrl)
            val mobileClient = MoodleMobileClient(httpClient, creds, errorSink, baseUrl)
            val apiClient = MoodleApiClient(httpClient, authManager, mobileClient, baseUrl)

            val result = apiClient.fetchCourseAnnouncements(courseId = 68800L)

            assertTrue(result.usedHtmlFallback)
            assertEquals(1, result.announcements.size)
            assertEquals("Fallback Notice", result.announcements[0].subject)
            assertEquals(1, errorSink.entries.size)
            assertEquals("login/token.php", errorSink.entries[0].endpoint)
            assertEquals("servicenotavailable", errorSink.entries[0].errorCode)
            assertTrue(errorSink.entries[0].usedFallback)
        }

    @Test
    fun `rewrites Moodle pluginfile URLs from stored_file_exporter to authenticated webservice URLs and restores cookie URL`() =
        runTest {
            val tokenHits = AtomicInteger(0)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return if (request.path == "/moodle/login/token.php") {
                        MockResponse().setBody("""{"token":"TOK_${tokenHits.incrementAndGet()}"}""")
                    } else {
                        MockResponse().setResponseCode(404)
                    }
                }
            }

            val baseUrl = server.url("/moodle").toString().trimEnd('/')
            val mobile = MoodleMobileClient(
                httpClient = MoodleHttpClient.create(MoodleCookieJar()),
                credentialProvider = FakeMobileCredentials(),
                baseUrl = baseUrl,
            )

            // stored_file_exporter returns /pluginfile.php/...?forcedownload=1
            val rawAttachmentUrl = "$baseUrl/pluginfile.php/123/mod_forum/attachment/456/hw1.pdf?forcedownload=1"
            val authed1 = mobile.authenticatePluginFileUrl(rawAttachmentUrl)
            assertEquals(
                "$baseUrl/webservice/pluginfile.php/123/mod_forum/attachment/456/hw1.pdf?forcedownload=1&token=TOK_1",
                authed1,
            )

            // forceRefreshToken replaces token cleanly without duplicating token=
            val authed2 = mobile.authenticatePluginFileUrl(authed1, forceRefreshToken = true)
            assertEquals(
                "$baseUrl/webservice/pluginfile.php/123/mod_forum/attachment/456/hw1.pdf?forcedownload=1&token=TOK_2",
                authed2,
            )

            // Cookie fallback strips token and restores /pluginfile.php/
            assertEquals(
                "$baseUrl/pluginfile.php/123/mod_forum/attachment/456/hw1.pdf?forcedownload=1",
                mobile.toCookiePluginFileUrl(authed2),
            )

            // External host URLs are never rewritten or given Moodle tokens
            val external = "https://other.example.com/pluginfile.php/1/file.pdf"
            assertEquals(external, mobile.authenticatePluginFileUrl(external))
        }

    @Test
    fun `fetchForumDiscussionsPage accounts for skipped Moodle warnings in hasMore`() =
        runTest {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path == "/moodle/login/token.php" -> MockResponse().setBody("""{"token":"TOK_1"}""")
                        path == "/moodle/webservice/rest/server.php" -> MockResponse().setBody(
                            """
                            {
                              "discussions": [
                                {"discussion": 101, "subject": "Visible Q", "message": "<p>Hi</p>", "userfullname": "A", "created": 1763200000, "timemodified": 1763200000, "numreplies": 0, "pinned": false, "locked": false}
                              ],
                              "warnings": [
                                {"item": "post", "itemid": 102, "warningcode": "1", "message": "You can't see this discussion"}
                              ]
                            }
                            """.trimIndent(),
                        )
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val creds = FakeMobileCredentials()
            val baseUrl = server.url("/moodle").toString()
            val authManager = MoodleAuthManager(httpClient, cookieJar, creds, baseUrl)
            val mobileClient = MoodleMobileClient(httpClient, creds, null, baseUrl)
            val apiClient = MoodleApiClient(httpClient, authManager, mobileClient, baseUrl)

            val page = apiClient.fetchForumDiscussionsPage(
                courseId = 10L,
                forumId = 20L,
                forumCmId = 30L,
                page = 0,
                perPage = 2,
            )
            assertEquals(1, page.discussions.size)
            assertTrue("1 visible + 1 skipped warning == perPage(2) must keep hasMore=true", page.hasMore)
        }

    @Test
    fun `akamai 403 triggers cooldown circuit breaker, skips HTML fallback, and recovers after cooldown`() =
        runTest {
            val restHits = AtomicInteger(0)
            val htmlHits = AtomicInteger(0)
            var nowMs = 1_000_000L
            var blockWithAkamai = true

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path == "/moodle/login/token.php" -> {
                            MockResponse().setBody("""{"token":"TOK_AKAMAI"}""")
                        }

                        path == "/moodle/webservice/rest/server.php" -> {
                            restHits.incrementAndGet()
                            if (blockWithAkamai) {
                                MockResponse()
                                    .setResponseCode(403)
                                    .setBody(
                                        """
                                        <HTML><HEAD><TITLE>Access Denied</TITLE></HEAD><BODY>
                                        <H1>Access Denied</H1>
                                        You don't have permission to access "http&#58;&#47;&#47;moodle&#46;bgu&#46;ac&#46;il&#47;moodle&#47;webservice&#47;rest&#47;server&#46;php" on this server.<P>
                                        Reference&#32;&#35;18&#46;5ecac7d4&#46;1796723634&#46;218ab587
                                        <P>https&#58;&#47;&#47;errors&#46;edgesuite&#46;net&#47;18&#46;5ecac7d4&#46;1796723634&#46;218ab587</P>
                                        </BODY></HTML>
                                        """.trimIndent(),
                                    )
                            } else {
                                MockResponse().setBody(
                                    """[{"id":901,"course":68282,"type":"general","name":"Q&A","cmid":555,"numdiscussions":1,"timemodified":1763200000}]""",
                                )
                            }
                        }

                        else -> {
                            htmlHits.incrementAndGet()
                            MockResponse().setResponseCode(403).setBody("<HTML><TITLE>Access Denied</TITLE></HTML>")
                        }
                    }
                }
            }

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val creds = FakeMobileCredentials()
            val errorSink = FakeApiErrorSink()
            val baseUrl = server.url("/moodle").toString()
            val authManager = MoodleAuthManager(httpClient, cookieJar, creds, baseUrl)
            val mobileClient = MoodleMobileClient(
                httpClient = httpClient,
                credentialProvider = creds,
                errorSink = errorSink,
                baseUrl = baseUrl,
                minRequestSpacingMs = 0L,
                wafCooldownMs = 15_000L,
                clockMs = { nowMs },
            )
            val apiClient = MoodleApiClient(httpClient, authManager, mobileClient, baseUrl)

            // 1) First call hits Akamai 403 -> throws MoodleRestException(isWafOrRateLimit=true), NO HTML fallback!
            val firstErr = runCatching { apiClient.fetchCourseForums(courseId = 68282L) }.exceptionOrNull()
            assertTrue("Expected MoodleRestException, got $firstErr", firstErr is MoodleRestException)
            assertTrue((firstErr as MoodleRestException).isWafOrRateLimit)
            assertEquals(1, restHits.get())
            assertEquals("Must NOT hit HTML fallback on Akamai 403", 0, htmlHits.get())
            assertEquals(1, errorSink.entries.size)
            assertTrue(mobileClient.isInWafCooldown())

            // 2) Second call inside cooldown short-circuits locally -> 0 extra network hits, 0 extra error log spam
            nowMs += 3_000L
            val secondErr = runCatching { apiClient.fetchCourseForums(courseId = 68282L) }.exceptionOrNull()
            assertTrue(secondErr is MoodleRestException)
            assertTrue((secondErr as MoodleRestException).isCooldownShortCircuit)
            assertEquals("Cooldown call must not hit network", 1, restHits.get())
            assertEquals(0, htmlHits.get())
            assertEquals("Cooldown short-circuit must not spam error log", 1, errorSink.entries.size)

            // 3) Once cooldown expires, requests resume normally
            nowMs += 15_000L
            blockWithAkamai = false
            val recovered = apiClient.fetchCourseForums(courseId = 68282L)
            assertEquals(2, restHits.get())
            assertEquals(1, recovered.forums.size)
            assertEquals("Q&A", recovered.forums.first().name)
        }

    @Test
    fun `incomplete deadline responses do not trigger destructive HTML fallback`() = runTest {
        val jar = MoodleCookieJar()
        val http = MoodleHttpClient.create(jar)
        val creds = FakeMobileCredentials(token = "fixture")
        val base = server.url("/moodle").toString()
        val errorSink = FakeApiErrorSink()
        val mobile = MoodleMobileClient(http, creds, baseUrl = base, minRequestSpacingMs = 0, errorSink = errorSink)
        val api = MoodleApiClient(http, MoodleAuthManager(http, jar, creds, base), mobile, base)
        server.enqueue(MockResponse().setBody("""{"courses":[]}"""))
        server.enqueue(MockResponse().setBody("""{"quizzes":[],"warnings":[{"item":"course","itemid":1}]}"""))
        server.enqueue(MockResponse().setBody("<html>Unavailable</html>"))
        server.enqueue(
            MockResponse().setBody(
                """{"courses":[{"id":68311,"assignments":[{"id":55,"cmid":550,"course":68311,"name":"HW 1"}]}],"warnings":[{"item":"module","itemid":999,"warningcode":"1","message":"No access rights in module context"}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(500))
        assertTrue(runCatching { api.fetchCourseAssignments(1, "Test") }.exceptionOrNull() is IncompleteDeadlineResponse)
        assertTrue(runCatching { api.fetchCourseQuizzes(1, "Test") }.exceptionOrNull() is IncompleteDeadlineResponse)
        assertTrue(runCatching { api.fetchCourseQuizzes(1, "Test") }.exceptionOrNull() is IncompleteDeadlineResponse)
        val fetchedWithHiddenModule = api.fetchCourseAssignments(68311, "Course 68311")
        assertEquals(listOf(55L), fetchedWithHiddenModule.assignments.map { it.assignId })
        assertEquals(4, server.requestCount)
        assertEquals(
            listOf(
                "incomplete_deadline:missing_requested_course",
                "incomplete_deadline:missing_requested_course",
                "incomplete_deadline:invalid_json",
            ),
            errorSink.entries.map { it.errorCode },
        )
    }

    @Test
    fun `isWafOrRateLimitResponse detects Akamai 403 and HTTP 429 accurately`() {
        assertTrue(MoodleMobileClient.isWafOrRateLimitResponse(429, "Too Many Requests"))
        assertTrue(
            MoodleMobileClient.isWafOrRateLimitResponse(
                403,
                "<HTML><TITLE>Access Denied</TITLE>https://errors.edgesuite.net/18.abc</HTML>",
            ),
        )
        assertTrue(!MoodleMobileClient.isWafOrRateLimitResponse(500, "Internal Server Error"))
        assertTrue(!MoodleMobileClient.isWafOrRateLimitResponse(404, "Not Found"))
        assertTrue(!MoodleMobileClient.isWafOrRateLimitResponse(403, """{"errorcode":"nopermission"}"""))
    }

    @Test
    fun `invalidlogin from token endpoint clears cached token and notifies onInvalidLogin outside token lock`() =
        runTest {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return when (request.path) {
                        "/moodle/login/token.php" -> MockResponse().setBody(
                            """{"error":"Invalid login, please try again","errorcode":"invalidlogin"}""",
                        )
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val creds = FakeMobileCredentials(
                creds = StoredCredentials("bguuser", "old_password"),
                token = "STALE_TOKEN",
            )
            val invalidLoginEvents = mutableListOf<Pair<String, String>>()
            val client = MoodleMobileClient(
                httpClient = MoodleHttpClient.create(MoodleCookieJar()),
                credentialProvider = creds,
                baseUrl = server.url("/moodle").toString(),
                minRequestSpacingMs = 0L,
                onInvalidLogin = { failedPassword, reason ->
                    invalidLoginEvents += failedPassword to reason
                },
            )

            val failure = runCatching { client.getOrAcquireToken(forceRefresh = true) }.exceptionOrNull()
            assertTrue(failure is MoodleRestException)
            assertEquals("invalidlogin", (failure as MoodleRestException).errorCode)
            assertEquals(1, invalidLoginEvents.size)
            assertEquals("old_password", invalidLoginEvents.first().first)
            assertTrue(invalidLoginEvents.first().second.contains("Invalid login"))
        }

    @Test
    fun `toWebservicePluginFileUrl and authenticatePluginFileUrl reject external, lookalike, downgraded, and query-spoofed URLs`() =
        runTest {
            val mobile = MoodleMobileClient(
                httpClient = MoodleHttpClient.create(MoodleCookieJar()),
                credentialProvider = FakeMobileCredentials(token = "SECRET_WSTOKEN"),
                baseUrl = "https://moodle.bgu.ac.il/moodle",
            )

            val untrustedUrls = listOf(
                // External host mimicking /webservice/pluginfile.php (previously bypassed host check)
                "https://attacker.example/webservice/pluginfile.php/123/mod_forum/post/1/img.png",
                "https://attacker.example/moodle/webservice/pluginfile.php/123/file.pdf",
                // Lookalike suffix & subdomain hosts
                "https://moodle.bgu.ac.il.attacker.example/webservice/pluginfile.php/1/img.png",
                "https://evil-moodle.bgu.ac.il/pluginfile.php/1/img.png",
                // Scheme downgrade (http instead of https)
                "http://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/1/img.png",
                "http://moodle.bgu.ac.il/moodle/pluginfile.php/1/img.png",
                // Non-matching port
                "https://moodle.bgu.ac.il:8443/moodle/webservice/pluginfile.php/1/img.png",
                // Embedded userinfo credentials
                "https://user@moodle.bgu.ac.il/moodle/webservice/pluginfile.php/1/img.png",
                // Pluginfile string only inside query parameter, not path
                "https://moodle.bgu.ac.il/moodle/mod/url/view.php?next=/webservice/pluginfile.php/1/img.png",
                "https://moodle.bgu.ac.il/moodle/mod/url/view.php?next=/pluginfile.php/1/img.png",
                // Non-segment filename suffix
                "https://moodle.bgu.ac.il/moodle/pluginfile.php.evil/1/img.png",
            )

            for (url in untrustedUrls) {
                assertNull("Expected null for untrusted URL: $url", mobile.toWebservicePluginFileUrl(url))
                val result = mobile.authenticatePluginFileUrl(url)
                assertEquals("Must not modify untrusted URL: $url", url, result)
                assertFalse("Must never leak token into untrusted URL: $url", result.contains("SECRET_WSTOKEN"))
            }

            // Valid same-origin HTTPS Moodle URLs still work (including mytoken= query param that is not `token`)
            val validWs = "https://moodle.bgu.ac.il/moodle/webservice/pluginfile.php/12/mod_forum/post/3/a.png?mytoken=1"
            assertEquals(validWs, mobile.toWebservicePluginFileUrl(validWs))
            assertEquals(
                "$validWs&token=SECRET_WSTOKEN",
                mobile.authenticatePluginFileUrl(validWs),
            )
        }

    @Test
    fun `isSameMoodleOrigin enforces exact scheme, host, and port and fetchAuthenticatedTextFile rejects external URLs`() =
        runTest {
            val mobile = MoodleMobileClient(
                httpClient = MoodleHttpClient.create(MoodleCookieJar()),
                credentialProvider = FakeMobileCredentials(token = "SECRET_WSTOKEN"),
                baseUrl = "https://moodle.bgu.ac.il/moodle",
            )

            assertTrue(mobile.isSameMoodleOrigin("https://moodle.bgu.ac.il/moodle/blocks/video/thumb.php?id=1"))
            assertTrue(mobile.isSameMoodleOrigin("https://MOODLE.BGU.AC.IL:443/moodle/my/"))
            assertFalse(mobile.isSameMoodleOrigin("http://moodle.bgu.ac.il/moodle/my/"))
            assertFalse(mobile.isSameMoodleOrigin("https://moodle.bgu.ac.il.attacker.example/moodle/my/"))
            assertFalse(mobile.isSameMoodleOrigin("https://attacker.example/moodle/my/"))
            assertFalse(mobile.isSameMoodleOrigin("https://moodle.bgu.ac.il:8443/moodle/my/"))

            val err = runCatching {
                mobile.fetchAuthenticatedTextFile("https://attacker.example/webservice/pluginfile.php/1/index.html")
            }.exceptionOrNull()
            assertTrue("Expected IOException for external text file URL", err is IOException)
        }
}
