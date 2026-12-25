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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

private class InMemoryCredentials(
    private var stored: StoredCredentials? = StoredCredentials("student", "pass123"),
) : CredentialProvider {
    private val flow = MutableStateFlow(stored != null)
    override val hasCredentialsFlow: Flow<Boolean> = flow
    override suspend fun saveCredentials(username: String, password: String) {
        stored = StoredCredentials(username, password)
        flow.value = true
    }

    override suspend fun getCredentials(): StoredCredentials? = stored
    override suspend fun getUsername(): String? = stored?.username
    override suspend fun hasCredentials(): Boolean = stored != null
    override suspend fun clear() {
        stored = null
        flow.value = false
    }
}

class MoodleApiClientTest {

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

    private fun createClient(): Pair<MoodleApiClient, MoodleAuthManager> {
        val cookieJar = MoodleCookieJar()
        val httpClient = MoodleHttpClient.create(cookieJar)
        val authManager = MoodleAuthManager(
            httpClient = httpClient,
            cookieJar = cookieJar,
            credentialProvider = InMemoryCredentials(),
            baseUrl = server.url("/moodle").toString(),
        )
        val apiClient = MoodleApiClient(
            httpClient = httpClient,
            authManager = authManager,
            baseUrl = server.url("/moodle").toString(),
        )
        return apiClient to authManager
    }

    @Test
    fun `fetchCourses falls back to core_course when block_mycourses returns non-auth error`() = runTest {
        val methodsCalled = mutableListOf<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/moodle/my/" -> MockResponse().setBody(
                        """<script>M.cfg={"sesskey":"SK_INIT_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_INIT_1">Out</a>""",
                    )

                    path.startsWith("/moodle/lib/ajax/service.php") -> {
                        val body = request.body.readUtf8()
                        when {
                            body.contains(MoodleApiClient.METHOD_BLOCK_MYCOURSES) -> {
                                methodsCalled.add(MoodleApiClient.METHOD_BLOCK_MYCOURSES)
                                MockResponse().setBody(
                                    """[{"error":true,"exception":{"errorcode":"invalidrecord","message":"block unavailable"}}]""",
                                )
                            }

                            body.contains(MoodleApiClient.METHOD_CORE_COURSES) -> {
                                methodsCalled.add(MoodleApiClient.METHOD_CORE_COURSES)
                                MockResponse().setBody(
                                    """
                                    [{
                                      "error": false,
                                      "data": {
                                        "courses": [{
                                          "id": 99001,
                                          "fullname": "Fallback Core Course",
                                          "shortname": "CORE-1",
                                          "coursecategory": "CS",
                                          "viewurl": "https://moodle.bgu.ac.il/moodle/course/view.php?id=99001",
                                          "courseimage": "",
                                          "isfavourite": true,
                                          "startdate": 1730000000,
                                          "enddate": 0,
                                          "visible": true
                                        }],
                                        "nextoffset": 1
                                      }
                                    }]
                                    """.trimIndent(),
                                )
                            }

                            else -> MockResponse().setResponseCode(400)
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (apiClient, _) = createClient()
        val courses = apiClient.fetchCourses(CourseClassification.IN_PROGRESS)

        assertEquals(
            listOf(MoodleApiClient.METHOD_BLOCK_MYCOURSES, MoodleApiClient.METHOD_CORE_COURSES),
            methodsCalled,
        )
        assertEquals(1, courses.size)
        assertEquals(99001L, courses[0].id)
        assertEquals("Fallback Core Course", courses[0].fullname)
        assertTrue(courses[0].isFavourite)
    }

    @Test
    fun `fetchCourses triggers silent relogin when AJAX returns invalidsesskey`() = runTest {
        val loginPosts = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/moodle/my/" && request.getHeader("Cookie").orEmpty().contains("MoodleSession=fresh") -> {
                        MockResponse().setBody(
                            """<script>M.cfg={"sesskey":"SK_FRESH_2"};</script><a href="/moodle/login/logout.php?sesskey=SK_FRESH_2">Out</a>""",
                        )
                    }

                    path == "/moodle/my/" -> {
                        MockResponse().setBody(
                            """<script>M.cfg={"sesskey":"SK_STALE_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_STALE_1">Out</a>""",
                        )
                    }

                    path == "/moodle/login/index.php" && request.method == "GET" -> {
                        MockResponse().setBody("""<form id="login"><input name="logintoken" value="T1" /></form>""")
                    }

                    path == "/moodle/login/index.php" && request.method == "POST" -> {
                        loginPosts.incrementAndGet()
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Set-Cookie", "MoodleSession=fresh; Path=/moodle")
                            .addHeader("Location", "/moodle/my/")
                    }

                    path.contains("sesskey=SK_STALE_1") -> {
                        MockResponse().setBody(
                            """[{"error":true,"exception":{"errorcode":"invalidsesskey","message":"Invalid sesskey"}}]""",
                        )
                    }

                    path.contains("sesskey=SK_FRESH_2") -> {
                        MockResponse().setBody(
                            """
                            [{
                              "error": false,
                              "data": {
                                "courses": [{
                                  "id": 68800,
                                  "fullname": "Data Communications",
                                  "shortname": "DC",
                                  "coursecategory": "CS",
                                  "viewurl": "https://moodle.bgu.ac.il/moodle/course/view.php?id=68800",
                                  "courseimage": "",
                                  "isfavourite": false,
                                  "startdate": 1730000000,
                                  "enddate": 0,
                                  "visible": true
                                }],
                                "nextoffset": 1
                              }
                            }]
                            """.trimIndent(),
                        )
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (apiClient, _) = createClient()
        val courses = apiClient.fetchCourses(CourseClassification.ALL)

        assertEquals(1, loginPosts.get())
        assertEquals(1, courses.size)
        assertEquals(68800L, courses[0].id)
    }

    @Test
    fun `fetchAllCourseVideos crawls all pages, deduplicates preserving order, and recovers mid-crawl guest redirect`() =
        runTest {
            val page2Hits = AtomicInteger(0)
            val loginPosts = AtomicInteger(0)

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path == "/moodle/my/" -> MockResponse().setBody(
                            """<script>M.cfg={"sesskey":"SK_VID_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_VID_1">Out</a>""",
                        )

                        path == "/moodle/login/index.php" && request.method == "GET" -> {
                            MockResponse().setBody("""<form id="login"><input name="logintoken" value="VID_TOK" /></form>""")
                        }

                        path == "/moodle/login/index.php" && request.method == "POST" -> {
                            loginPosts.incrementAndGet()
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader("Set-Cookie", "MoodleSession=reauth; Path=/moodle")
                                .addHeader("Location", "/moodle/my/")
                        }

                        path == "/moodle/blocks/video/videoslist.php?courseid=68800&page=0" -> {
                            MockResponse().setBody(
                                """
                                <table class="generaltable"><tbody>
                                  <tr>
                                    <td class="cell c0"><a href="viewvideo.php?id=300&courseid=68800&type=2"><img src="/moodle/local/video_directory/thumb.php?id=300"/></a></td>
                                    <td class="cell c1">Lecture 3</td><td class="cell c2">G1</td><td class="cell c3">50:00</td><td class="cell c4">Prof A</td><td class="cell c5">20-11-2025 10:00:00</td>
                                  </tr>
                                  <tr>
                                    <td class="cell c0"><a href="viewvideo.php?id=200&courseid=68800&type=2"><img src="/moodle/local/video_directory/thumb.php?id=200"/></a></td>
                                    <td class="cell c1">Lecture 2</td><td class="cell c2">G1</td><td class="cell c3">45:00</td><td class="cell c4">Prof A</td><td class="cell c5">13-11-2025 10:00:00</td>
                                  </tr>
                                </tbody></table>
                                <nav class="pagination">
                                  <a href="videoslist.php?courseid=68800&page=0">1</a>
                                  <a href="videoslist.php?courseid=68800&page=1">2</a>
                                  <a href="videoslist.php?courseid=68800&page=2">3</a>
                                </nav>
                                """.trimIndent(),
                            )
                        }

                        path == "/moodle/blocks/video/videoslist.php?courseid=68800&page=1" -> {
                            // Includes duplicate id=200 plus new id=150
                            MockResponse().setBody(
                                """
                                <table class="generaltable"><tbody>
                                  <tr>
                                    <td class="cell c0"><a href="viewvideo.php?id=200&courseid=68800&type=2"></a></td>
                                    <td class="cell c1">Lecture 2 Duplicate</td><td class="cell c2">G1</td><td class="cell c3">45:00</td><td class="cell c4">Prof A</td><td class="cell c5">13-11-2025 10:00:00</td>
                                  </tr>
                                  <tr>
                                    <td class="cell c0"><a href="viewvideo.php?id=150&courseid=68800&type=2&dual=1"></a></td>
                                    <td class="cell c1">Lecture 1.5 Dual</td><td class="cell c2">G2</td><td class="cell c3">1:10:00</td><td class="cell c4">Prof B</td><td class="cell c5">10-11-2025 10:00:00</td>
                                  </tr>
                                </tbody></table>
                                """.trimIndent(),
                            )
                        }

                        path == "/moodle/blocks/video/videoslist.php?courseid=68800&page=2" -> {
                            if (page2Hits.incrementAndGet() == 1) {
                                // Simulate mid-crawl session expiry redirecting to guest dashboard
                                MockResponse()
                                    .setResponseCode(302)
                                    .addHeader("Location", "/moodle/local/mydashboard/")
                            } else {
                                MockResponse().setBody(
                                    """
                                    <table class="generaltable"><tbody>
                                      <tr>
                                        <td class="cell c0"><a href="viewvideo.php?id=100&courseid=68800&type=2"></a></td>
                                        <td class="cell c1">Lecture 1</td><td class="cell c2">G1</td><td class="cell c3">40:00</td><td class="cell c4">Prof A</td><td class="cell c5">01-11-2025 10:00:00</td>
                                      </tr>
                                    </tbody></table>
                                    """.trimIndent(),
                                )
                            }
                        }

                        path == "/moodle/local/mydashboard/" -> {
                            MockResponse().setBody("""<div class="logininfo"><a href="/moodle/login/index.php">Log in</a></div>""")
                        }

                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val (apiClient, _) = createClient()
            val lectures = apiClient.fetchAllCourseVideos(68800L)

            assertEquals(1, loginPosts.get())
            assertEquals(listOf(300L, 200L, 150L, 100L), lectures.map { it.id })
            assertEquals("Lecture 2", lectures[1].title) // First occurrence preserved
            assertTrue(lectures[2].isDualStream)
            assertFalse(lectures[0].isDualStream)
        }

    @Test
    fun `resolveVideoSources passes dual=1 query param and extracts both streams and subtitles`() = runTest {
        var requestedPath: String? = null

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/moodle/my/" -> MockResponse().setBody(
                        """<script>M.cfg={"sesskey":"SK_PLAY_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_PLAY_1">Out</a>""",
                    )

                    path.startsWith("/moodle/blocks/video/viewvideo.php") -> {
                        requestedPath = path
                        MockResponse().setBody(
                            """
                            <section id="region-main"><div role="main">
                              <h3>הרצאה כפולה</h3>
                              <div class="dual-resize-container">
                                <video id="player-base">
                                  <source src="https://dn70lgttucvdk.cloudfront.net/11/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.mp4" type="video/mp4" />
                                  <track label="Hebrew" kind="subtitles" srclang="he" src="/moodle/local/video_directory/subs.php?video_id=501&amp;language=he" default />
                                </video>
                                <video id="player-dual">
                                  <source src="https://dn70lgttucvdk.cloudfront.net/22/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.mp4" type="video/mp4" />
                                </video>
                              </div>
                            </div></section>
                            """.trimIndent(),
                        )
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (apiClient, _) = createClient()
        val resolved = apiClient.resolveVideoSources(videoId = 501L, courseId = 68800L, isDual = true)

        assertTrue(requestedPath.orEmpty().contains("dual=1"))
        assertTrue(resolved.isDualStream)
        assertEquals("הרצאה כפולה", resolved.title)
        assertEquals(1, resolved.subtitles.size)
        assertTrue(resolved.subtitles[0].src.endsWith("/moodle/local/video_directory/subs.php?video_id=501&language=he"))
    }

    @Test
    fun `fetchZoomActivityMeetings parses meetings table and recovers from expired session redirect`() = runTest {
        val zoomHits = AtomicInteger(0)
        val loginPosts = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/moodle/my/" -> MockResponse().setBody(
                        """<script>M.cfg={"sesskey":"SK_ZOOM_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_ZOOM_1">Out</a>""",
                    )

                    path == "/moodle/login/index.php" && request.method == "GET" -> {
                        MockResponse().setBody("""<form id="login"><input name="logintoken" value="Z_TOK" /></form>""")
                    }

                    path == "/moodle/login/index.php" && request.method == "POST" -> {
                        loginPosts.incrementAndGet()
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Set-Cookie", "MoodleSession=zoomauth; Path=/moodle")
                            .addHeader("Location", "/moodle/my/")
                    }

                    path == "/moodle/mod/zoom/view.php?id=3378739" -> {
                        if (zoomHits.incrementAndGet() == 1) {
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader("Location", "/moodle/login/index.php")
                        } else {
                            MockResponse().setBody(
                                """
                                <div class="page-header-headings"><h1 class="h2">Zoom Links</h1></div>
                                <div id="Meetings">
                                  <table class="generaltable mod_index"><tbody>
                                    <tr>
                                      <td class="cell c0">Systems Lecture G1</td>
                                      <td class="cell c1">Marina</td>
                                      <td class="cell c2">10-12-2026 16:00</td>
                                      <td class="cell c3">היברידי (0)</td>
                                      <td class="cell c4">120</td>
                                      <td class="cell c5"><a href="https://us02web.zoom.us/j/86289037181?pwd=xyz">Join</a></td>
                                    </tr>
                                  </tbody></table>
                                </div>
                                """.trimIndent(),
                            )
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (apiClient, _) = createClient()
        val page = apiClient.fetchZoomActivityMeetings(
            courseId = 68513L,
            cmId = 3378739L,
            activityName = "Zoom Links",
        )

        assertEquals(1, loginPosts.get())
        assertEquals("Zoom Links", page.activityName)
        assertEquals(1, page.meetings.size)
        assertEquals("Systems Lecture G1", page.meetings[0].topic)
        assertEquals("https://us02web.zoom.us/j/86289037181?pwd=xyz", page.meetings[0].joinUrl)
    }

    @Test
    fun `fetchCourses treats Akamai 403 on AJAX as rate-limit without triggering re-login`() = runTest {
        val loginPosts = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/moodle/my/" -> MockResponse().setBody(
                        """<script>M.cfg={"sesskey":"SK_WAF_1"};</script><a href="/moodle/login/logout.php?sesskey=SK_WAF_1">Out</a>""",
                    )

                    path.startsWith("/moodle/login/index.php") -> {
                        if (request.method == "POST") loginPosts.incrementAndGet()
                        MockResponse().setBody("""<input name="logintoken" value="TOK_WAF" />""")
                    }

                    path.startsWith("/moodle/lib/ajax/service.php") -> {
                        MockResponse()
                            .setResponseCode(403)
                            .setBody("<html><head><title>Access Denied</title></head><body>Reference #18.abc.edgesuite.net</body></html>")
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (apiClient, _) = createClient()
        val failure = runCatching { apiClient.fetchCourses(CourseClassification.ALL) }.exceptionOrNull()

        assertTrue("Expected MoodleRestException, got $failure", failure is MoodleRestException)
        assertTrue((failure as MoodleRestException).isWafOrRateLimit)
        assertEquals(0, loginPosts.get())
    }
}
