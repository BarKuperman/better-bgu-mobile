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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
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
}
