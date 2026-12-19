package com.betterbgu.app.core.network

import com.betterbgu.app.core.repository.VideoPageStreamRules
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private class StreamTestCredentials : CredentialProvider {
    private val flow = MutableStateFlow(true)
    override val hasCredentialsFlow: Flow<Boolean> = flow
    override suspend fun saveCredentials(username: String, password: String) = Unit
    override suspend fun getCredentials(): StoredCredentials = StoredCredentials("student", "pass")
    override suspend fun getUsername(): String = "student"
    override suspend fun hasCredentials(): Boolean = true
    override suspend fun saveMobileToken(token: String) = Unit
    override suspend fun getMobileToken(): String? = null
    override suspend fun clearMobileToken() = Unit
    override suspend fun clear() = Unit
}

class CourseVideosStreamingTest {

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

    private fun videosPageHtml(page: Int, maxPage: Int, lectureIds: List<Long>): String {
        val rows = lectureIds.joinToString("\n") { id ->
            """
            <tr>
              <td class="c0"><a href="/moodle/blocks/video/viewvideo.php?id=$id&amp;courseid=68513&amp;type=2"><img src="/thumb/$id.jpg"/></a></td>
              <td class="c1"><a href="/moodle/blocks/video/viewvideo.php?id=$id&amp;courseid=68513&amp;type=2">Lecture $id</a></td>
              <td class="c2">Group 01</td>
              <td class="c3">01:00:00</td>
              <td class="c4">Prof. BGU</td>
              <td class="c5">10/12/2026</td>
            </tr>
            """.trimIndent()
        }
        val pagination = (0..maxPage).joinToString("") { p ->
            """<li class="page-item"><a class="page-link" href="/moodle/blocks/video/videoslist.php?courseid=68513&amp;page=$p">${p + 1}</a></li>"""
        }
        return """
            <html>
              <body>
                <a href="/moodle/login/logout.php?sesskey=abc">Log out</a>
                <nav class="pagination"><ul>$pagination</ul></nav>
                <table class="generaltable"><tbody>$rows</tbody></table>
              </body>
            </html>
        """.trimIndent()
    }

    @Test
    fun `emits page 0 immediately while later pages are still in flight and preserves final order`() = runBlocking {
        val releasePage1 = CountDownLatch(1)
        val releasePage2 = CountDownLatch(1)
        val page0Emitted = CompletableDeferred<CourseVideosPageChunk>()
        val page2Emitted = CompletableDeferred<CourseVideosPageChunk>()
        val emittedPages = Collections.synchronizedList(mutableListOf<Int>())

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/my/") -> MockResponse().setBody(
                        """<html><body><script>M.cfg={"sesskey":"testkey123"};</script><a href="/moodle/login/logout.php?sesskey=testkey123">Log out</a></body></html>""",
                    )
                    path.contains("page=0") -> MockResponse().setBody(
                        videosPageHtml(page = 0, maxPage = 2, lectureIds = listOf(101L, 102L)),
                    )
                    path.contains("page=1") -> {
                        releasePage1.await(5, TimeUnit.SECONDS)
                        MockResponse().setBody(
                            videosPageHtml(page = 1, maxPage = 2, lectureIds = listOf(102L, 103L)),
                        )
                    }
                    path.contains("page=2") -> {
                        releasePage2.await(5, TimeUnit.SECONDS)
                        MockResponse().setBody(
                            videosPageHtml(page = 2, maxPage = 2, lectureIds = listOf(104L)),
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val jar = MoodleCookieJar()
        val http = MoodleHttpClient.create(jar)
        val base = server.url("/moodle").toString()
        val auth = MoodleAuthManager(http, jar, StreamTestCredentials(), base)
        val api = MoodleApiClient(http, auth, mobileClient = null, baseUrl = base)

        val crawlJob = async {
            api.fetchAllCourseVideos(68513L) { chunk ->
                emittedPages += chunk.pageIndex
                if (chunk.pageIndex == 0) page0Emitted.complete(chunk)
                if (chunk.pageIndex == 2) page2Emitted.complete(chunk)
            }
        }

        // Page 0 MUST arrive while page 1 and page 2 are still blocked on the server.
        val firstChunk = withTimeout(5_000L) { page0Emitted.await() }
        assertEquals(0, firstChunk.pageIndex)
        assertEquals(3, firstChunk.totalPages)
        assertEquals(1, firstChunk.loadedPagesCount)
        assertEquals(listOf(101L, 102L), firstChunk.pageLectures.map { it.id })

        // Release page 2 BEFORE page 1 — page 2 must stream immediately without waiting for page 1.
        releasePage2.countDown()
        val secondArrived = withTimeout(5_000L) { page2Emitted.await() }
        assertEquals(2, secondArrived.pageIndex)
        assertEquals(2, secondArrived.loadedPagesCount)
        assertEquals(listOf(104L), secondArrived.pageLectures.map { it.id })

        // Now release page 1 and check final deduplicated order: [101, 102, 103, 104].
        releasePage1.countDown()
        val finalLectures = withTimeout(5_000L) { crawlJob.await() }
        assertEquals(listOf(0, 2, 1), emittedPages)
        assertEquals(listOf(101L, 102L, 103L, 104L), finalLectures.map { it.id })
    }

    @Test
    fun `incremental crawl stops after page 0 when oldest item is already cached`() = runBlocking {
        val requestedPages = Collections.synchronizedList(mutableListOf<Int>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/my/") -> MockResponse().setBody(
                        """<html><body><script>M.cfg={"sesskey":"testkey123"};</script><a href="/moodle/login/logout.php?sesskey=testkey123">Log out</a></body></html>""",
                    )
                    path.contains("page=0") -> {
                        requestedPages += 0
                        MockResponse().setBody(
                            videosPageHtml(page = 0, maxPage = 3, lectureIds = listOf(201L, 101L)),
                        )
                    }
                    path.contains("page=1") -> {
                        requestedPages += 1
                        MockResponse().setBody(
                            videosPageHtml(page = 1, maxPage = 3, lectureIds = listOf(102L, 103L)),
                        )
                    }
                    else -> MockResponse().setResponseCode(500)
                }
            }
        }

        val jar = MoodleCookieJar()
        val http = MoodleHttpClient.create(jar)
        val base = server.url("/moodle").toString()
        val auth = MoodleAuthManager(http, jar, StreamTestCredentials(), base)
        val api = MoodleApiClient(http, auth, mobileClient = null, baseUrl = base)

        val cachedIds = setOf(101L, 102L, 103L, 104L)
        val result = api.fetchCourseVideosIncremental(
            courseId = 68513L,
            shouldStopAfterPage = { chunk ->
                VideoPageStreamRules.shouldStopIncrementalAfterPage(chunk.pageLectures, cachedIds)
            },
        )
        assertEquals(listOf(0), requestedPages)
        assertEquals(false, result.isCompleteCatalog)
        assertEquals(listOf(201L, 101L), result.lectures.map { it.id })
    }

    @Test
    fun `incremental crawl steps to page 1 when page 0 has only new lectures then stops`() = runBlocking {
        val requestedPages = Collections.synchronizedList(mutableListOf<Int>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/my/") -> MockResponse().setBody(
                        """<html><body><script>M.cfg={"sesskey":"testkey123"};</script><a href="/moodle/login/logout.php?sesskey=testkey123">Log out</a></body></html>""",
                    )
                    path.contains("page=0") -> {
                        requestedPages += 0
                        MockResponse().setBody(
                            videosPageHtml(page = 0, maxPage = 3, lectureIds = listOf(301L, 302L)),
                        )
                    }
                    path.contains("page=1") -> {
                        requestedPages += 1
                        MockResponse().setBody(
                            videosPageHtml(page = 1, maxPage = 3, lectureIds = listOf(303L, 101L)),
                        )
                    }
                    else -> MockResponse().setResponseCode(500)
                }
            }
        }

        val jar = MoodleCookieJar()
        val http = MoodleHttpClient.create(jar)
        val base = server.url("/moodle").toString()
        val auth = MoodleAuthManager(http, jar, StreamTestCredentials(), base)
        val api = MoodleApiClient(http, auth, mobileClient = null, baseUrl = base)

        val cachedIds = setOf(101L, 102L)
        val result = api.fetchCourseVideosIncremental(
            courseId = 68513L,
            shouldStopAfterPage = { chunk ->
                VideoPageStreamRules.shouldStopIncrementalAfterPage(chunk.pageLectures, cachedIds)
            },
        )
        assertEquals(listOf(0, 1), requestedPages)
        assertEquals(false, result.isCompleteCatalog)
        assertEquals(listOf(301L, 302L, 303L, 101L), result.lectures.map { it.id })
    }

    @Test
    fun `mergeIncrementalLectures prepends new lectures and reindexes older cached lectures contiguously`() {
        val existing = listOf(101L, 102L, 103L).mapIndexed { idx, id ->
            com.betterbgu.app.core.database.LectureEntity(
                id = id,
                courseId = 68513L,
                title = "Old $id",
                groupName = "G1",
                durationText = "01:00:00",
                durationSeconds = 3600L,
                lecturer = "Prof",
                createdDateText = "01/12/2026",
                createdAtEpochMs = 1_000L - idx,
                thumbnailUrl = null,
                viewUrl = "https://example/$id",
                isDualStream = false,
                orderIndex = idx,
                lastSyncedAt = 100L,
            )
        }
        val fetched = listOf(201L, 101L).map { id ->
            ParsedLecture(
                id = id,
                courseId = 68513L,
                title = "Fresh $id",
                groupName = "G1",
                durationText = "01:00:00",
                durationSeconds = 3600L,
                lecturer = "Prof",
                createdDateText = "15/12/2026",
                createdAtEpochMs = 2_000L,
                thumbnailUrl = null,
                viewUrl = "https://example/$id",
                isDualStream = false,
            )
        }
        val merged = VideoPageStreamRules.mergeIncrementalLectures(
            fetchedNewestFirst = fetched,
            existingOrdered = existing,
            courseId = 68513L,
            syncedAtMs = 500L,
        )
        assertEquals(listOf(201L, 101L, 102L, 103L), merged.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), merged.map { it.orderIndex })
        assertEquals("Fresh 101", merged[1].title)
        assertEquals("Old 102", merged[2].title)
    }

    @Test
    fun `provisionalOrderIndex keeps page ordering monotonic even when pages arrive out of order`() {
        val p0First = VideoPageStreamRules.provisionalOrderIndex(pageIndex = 0, indexInPage = 0, pageStride = 100)
        val p0Last = VideoPageStreamRules.provisionalOrderIndex(pageIndex = 0, indexInPage = 19, pageStride = 100)
        val p1First = VideoPageStreamRules.provisionalOrderIndex(pageIndex = 1, indexInPage = 0, pageStride = 100)
        val p2First = VideoPageStreamRules.provisionalOrderIndex(pageIndex = 2, indexInPage = 0, pageStride = 100)
        assertTrue(p0First < p0Last)
        assertTrue(p0Last < p1First)
        assertTrue(p1First < p2First)
    }
}
