package com.betterbgu.app.core.network

import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

private class FakeCredentialProvider(
    initial: StoredCredentials? = null,
) : CredentialProvider {
    private var stored: StoredCredentials? = initial
    private val flow = MutableStateFlow(initial != null)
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

class MoodleAuthManagerTest {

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
    fun `full login flow fetches logintoken, posts credentials, stores MoodleSession cookie, and extracts sesskey`() =
        runTest {
            val loginPosts = AtomicInteger(0)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path == "/moodle/login/index.php" && request.method == "GET" -> {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Set-Cookie", "MoodleSession=prelogin123; Path=/moodle")
                                .setBody(
                                    """
                                    <form id="login" method="post">
                                      <input type="hidden" name="logintoken" value="TOK_998877" />
                                      <input id="anchor" type="hidden" name="anchor" value="" />
                                    </form>
                                    """.trimIndent(),
                                )
                        }

                        path == "/moodle/login/index.php" && request.method == "POST" -> {
                            loginPosts.incrementAndGet()
                            val body = request.body.readUtf8()
                            assertTrue(body.contains("logintoken=TOK_998877"))
                            assertTrue(body.contains("username=student1"))
                            assertTrue(body.contains("password=secret123"))
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader("Set-Cookie", "MoodleSession=authsession777; Path=/moodle")
                                .addHeader("Location", "/moodle/my/")
                        }

                        path == "/moodle/my/" -> {
                            assertTrue(request.getHeader("Cookie")?.contains("MoodleSession=authsession777") == true)
                            MockResponse()
                                .setResponseCode(200)
                                .setBody(
                                    """
                                    <html><head>
                                      <script>M.cfg = {"sesskey":"SESS_KEY_1"};</script>
                                    </head><body>
                                      <a href="/moodle/login/logout.php?sesskey=SESS_KEY_1">Log out</a>
                                    </body></html>
                                    """.trimIndent(),
                                )
                        }

                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val creds = FakeCredentialProvider()
            val authManager = MoodleAuthManager(
                httpClient = httpClient,
                cookieJar = cookieJar,
                credentialProvider = creds,
                baseUrl = server.url("/moodle").toString(),
            )

            val result = authManager.login("student1", "secret123", saveCredentials = true)
            assertTrue(result.isSuccess)
            val session = result.getOrThrow()
            assertEquals("SESS_KEY_1", session.sesskey)
            assertEquals("student1", session.username)
            assertEquals(1, loginPosts.get())
            assertTrue(cookieJar.hasCookie("MoodleSession"))
            assertNotNull(creds.getCredentials())
        }

    @Test
    fun `single-flight silent relogin handles concurrent guest redirects with only one login POST`() =
        runTest {
            val loginPostCount = AtomicInteger(0)
            val sesskeyCounter = AtomicInteger(0)

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path == "/moodle/login/index.php" && request.method == "GET" -> {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""<form id="login"><input name="logintoken" value="TOKEN_A" /></form>""")
                        }

                        path == "/moodle/login/index.php" && request.method == "POST" -> {
                            val n = loginPostCount.incrementAndGet()
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader("Set-Cookie", "MoodleSession=fresh_$n; Path=/moodle")
                                .addHeader("Location", "/moodle/my/")
                        }

                        path == "/moodle/my/" -> {
                            val cookie = request.getHeader("Cookie").orEmpty()
                            if (cookie.contains("MoodleSession=fresh_")) {
                                val sk = "NEW_KEY_${sesskeyCounter.incrementAndGet()}"
                                MockResponse()
                                    .setResponseCode(200)
                                    .setBody(
                                        """
                                        <script>M.cfg = {"sesskey":"$sk"};</script>
                                        <a href="/moodle/login/logout.php?sesskey=$sk">Logout</a>
                                        """.trimIndent(),
                                    )
                            } else {
                                // Guest redirect
                                MockResponse()
                                    .setResponseCode(302)
                                    .addHeader("Location", "/moodle/local/mydashboard/")
                            }
                        }

                        path == "/moodle/local/mydashboard/" -> {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""<div class="logininfo"><a href="/moodle/login/index.php">Log in</a></div>""")
                        }

                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val cookieJar = MoodleCookieJar()
            val httpClient = MoodleHttpClient.create(cookieJar)
            val creds = FakeCredentialProvider(StoredCredentials("bguuser", "bgupass"))
            val authManager = MoodleAuthManager(
                httpClient = httpClient,
                cookieJar = cookieJar,
                credentialProvider = creds,
                baseUrl = server.url("/moodle").toString(),
            )

            // First call establishes initial session via silent relogin
            val initialKey = authManager.ensureSession().getOrThrow()
            assertEquals("NEW_KEY_1", initialKey)
            assertEquals(1, loginPostCount.get())

            // Now simulate 3 concurrent requests whose session expired on the server
            val results = (1..3).map { idx ->
                async {
                    var attempts = 0
                    authManager.executeAuthenticated { sesskey ->
                        attempts++
                        if (sesskey == "NEW_KEY_1") {
                            AuthCallOutcome.SessionExpired
                        } else {
                            AuthCallOutcome.Success("ok-$idx-$sesskey-attempts=$attempts")
                        }
                    }
                }
            }.awaitAll()

            // Only ONE additional login POST should have occurred across all 3 concurrent callers
            assertEquals(2, loginPostCount.get())
            assertTrue(results.all { it.contains("NEW_KEY_2") })
        }

    @Test
    fun `invalid credentials stop cleanly without infinite retry loop`() = runTest {
        val loginPostCount = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/moodle/login/index.php" && request.method == "GET" -> {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""<form id="login"><input name="logintoken" value="BAD_TOK" /></form>""")
                    }

                    path == "/moodle/login/index.php" && request.method == "POST" -> {
                        loginPostCount.incrementAndGet()
                        MockResponse()
                            .setResponseCode(200)
                            .setBody(
                                """
                                <div class="loginerrors"><div class="alert alert-danger">Invalid login, please try again</div></div>
                                <form id="login"><input name="logintoken" value="BAD_TOK_2" /></form>
                                """.trimIndent(),
                            )
                    }

                    path == "/moodle/my/" -> {
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Location", "/moodle/local/mydashboard/")
                    }

                    path == "/moodle/local/mydashboard/" -> {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""<div class="logininfo"><a href="/moodle/login/index.php">Log in</a></div>""")
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val cookieJar = MoodleCookieJar()
        val httpClient = MoodleHttpClient.create(cookieJar)
        val creds = FakeCredentialProvider(StoredCredentials("bguuser", "wrongpass"))
        val authManager = MoodleAuthManager(
            httpClient = httpClient,
            cookieJar = cookieJar,
            credentialProvider = creds,
            baseUrl = server.url("/moodle").toString(),
        )

        val invalidatedReasons = mutableListOf<String>()
        val collectJob = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            authManager.sessionInvalidated.collect { invalidatedReasons += it }
        }
        val result = authManager.ensureSession()
        collectJob.cancel()

        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue(ex is AuthenticationException)
        assertTrue((ex as AuthenticationException).isInvalidCredentials)
        assertTrue(ex.message.orEmpty().contains("Invalid login"))
        assertEquals(1, loginPostCount.get())
        assertEquals(null, creds.getCredentials())
        assertEquals(1, invalidatedReasons.size)
        assertTrue(invalidatedReasons.first().contains("Invalid login"))
    }
}
