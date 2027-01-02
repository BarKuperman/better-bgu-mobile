package com.betterbgu.app.core.network.mobitti

import com.betterbgu.app.core.security.StoredCredentials
import com.betterbgu.app.e2e.harness.InMemoryCredentialProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger

class MobittiClientTest {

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
    fun fetchExamsList_logsInOnceReusesTokenAndSendsRequiredHeaders() = runBlocking {
        val loginCalls = AtomicInteger(0)
        val examCalls = AtomicInteger(0)
        val capturedBodies = mutableListOf<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                capturedBodies += "${request.path}::$body"
                return when (request.path) {
                    "/servlet/RashimAppSrv" -> {
                        loginCalls.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody(
                            """
                            <?xml version="1.0" encoding="utf-8" ?>
                            <app>
                              <result><ret_code>0</ret_code><text></text></result>
                              <data>
                                <id>tok-live-1</id>
                                <name>Student</name>
                                <user_id>alice</user_id>
                                <relogin_timeout>15</relogin_timeout>
                                <club_id>256</club_id>
                              </data>
                            </app>
                            """.trimIndent(),
                        )
                    }
                    "/servlet/MobittiController/1.0/mobitti/getExamsList" -> {
                        examCalls.incrementAndGet()
                        assertEquals("https://www.mobitti.com", request.getHeader("Origin"))
                        assertEquals("XMLHttpRequest", request.getHeader("X-Requested-With"))
                        MockResponse().setResponseCode(200).setBody(
                            """
                            {
                              "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
                              "data": [
                                {
                                  "id": "1",
                                  "name": "מבני נתונים",
                                  "term": "א'",
                                  "date": "10/02/2027",
                                  "startTime": "09:00",
                                  "endTime": null,
                                  "room": "חדר 105",
                                  "building": "בנין 32",
                                  "campus": "מרכז"
                                }
                              ]
                            }
                            """.trimIndent(),
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val creds = InMemoryCredentialProvider(
            initialCredentials = StoredCredentials(username = "alice", password = "P&<1>"),
            initialMobittiDeviceId = "abcdef0123456789",
        )
        val client = MobittiClient(
            httpClient = MobittiClient.createHttpClient(),
            credentialProvider = creds,
            baseUrl = server.url("/").toString(),
        )

        val first = client.fetchExamsList()
        val second = client.fetchExamsList()

        assertEquals(1, loginCalls.get())
        assertEquals(2, examCalls.get())
        assertEquals(1, first.size)
        assertEquals("חדר 105", first.single().room)
        assertEquals(1, second.size)
        assertEquals("tok-live-1", creds.getMobittiToken())

        val decodedLoginBody = URLDecoder.decode(capturedBodies.first(), "UTF-8")
        assertTrue(decodedLoginBody.contains("<club>56</club>"))
        assertTrue(decodedLoginBody.contains("<pass>P&amp;&lt;1&gt;</pass>"))
        assertTrue(decodedLoginBody.contains("<device_id>abcdef0123456789</device_id>"))
    }

    @Test
    fun fetchExamsList_refreshesOnceOnEr1004AndRetries() = runBlocking {
        val loginCalls = AtomicInteger(0)
        val examCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                return when (request.path) {
                    "/servlet/RashimAppSrv" -> {
                        val n = loginCalls.incrementAndGet()
                        val decoded = URLDecoder.decode(body, "UTF-8")
                        assertTrue(decoded.contains("<usingStoredCredentials>false</usingStoredCredentials>"))
                        assertEquals("application/x-www-form-urlencoded; charset=UTF-8", request.getHeader("Content-Type"))
                        MockResponse().setResponseCode(200).setBody(
                            """
                            <?xml version="1.0" encoding="utf-8" ?>
                            <app>
                              <result><ret_code>0</ret_code><text></text></result>
                              <data><id>tok-refreshed-$n</id><club_id>256</club_id></data>
                            </app>
                            """.trimIndent(),
                        )
                    }
                    "/servlet/MobittiController/1.0/mobitti/getExamsList" -> {
                        val callNum = examCalls.incrementAndGet()
                        if (callNum == 1) {
                            MockResponse().setResponseCode(200).setBody(
                                """{"status":{"errorCode":"er1004","errorMessage":"Expired"},"data":null}""",
                            )
                        } else {
                            assertTrue(body.contains("token=tok-refreshed-1"))
                            MockResponse().setResponseCode(200).setBody(
                                """{"status":{"errorCode":"","errorMessage":""},"data":[]}""",
                            )
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val creds = InMemoryCredentialProvider(
            initialCredentials = StoredCredentials("alice", "secret"),
            initialMobittiToken = "stale-token",
        )
        val client = MobittiClient(
            httpClient = MobittiClient.createHttpClient(),
            credentialProvider = creds,
            baseUrl = server.url("/").toString(),
        )

        val exams = client.fetchExamsList()
        assertEquals(0, exams.size)
        assertEquals(1, loginCalls.get())
        assertEquals(2, examCalls.get())
        assertEquals("tok-refreshed-1", creds.getMobittiToken())
    }

    @Test
    fun fetchExamsList_clearsRejectedRefreshedTokenWhenRetryAlsoReturnsEr1004() = runBlocking {
        val loginCalls = AtomicInteger(0)
        val examCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/servlet/RashimAppSrv" -> {
                        val n = loginCalls.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody(
                            """
                            <?xml version="1.0" encoding="utf-8" ?>
                            <app>
                              <result><ret_code>0</ret_code><text></text></result>
                              <data><id>tok-attempt-$n</id><club_id>256</club_id></data>
                            </app>
                            """.trimIndent(),
                        )
                    }
                    "/servlet/MobittiController/1.0/mobitti/getExamsList" -> {
                        val callNum = examCalls.incrementAndGet()
                        if (callNum <= 2) {
                            MockResponse().setResponseCode(200).setBody(
                                """{"status":{"errorCode":"er1004","errorMessage":"Expired","developerErrorMessage":"invalid"},"data":null}""",
                            )
                        } else {
                            assertTrue(request.body.readUtf8().contains("token=tok-attempt-2"))
                            MockResponse().setResponseCode(200).setBody(
                                """{"status":{"errorCode":"","errorMessage":""},"data":[]}""",
                            )
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val creds = InMemoryCredentialProvider(
            initialCredentials = StoredCredentials("alice", "secret"),
            initialMobittiToken = "stale-token",
        )
        val client = MobittiClient(
            httpClient = MobittiClient.createHttpClient(),
            credentialProvider = creds,
            baseUrl = server.url("/").toString(),
        )

        // First call fails both initial + single retry -> must clear the rejected token
        try {
            client.fetchExamsList()
            fail("Expected MobittiAuthException")
        } catch (err: MobittiAuthException) {
            assertTrue(err.isSessionExpired)
        }
        assertNull("Rejected refreshed token must be cleared for next retry", creds.getMobittiToken())

        // Manual retry immediately performs a clean fresh login and succeeds
        val result = client.fetchExamsList()
        assertEquals(0, result.size)
        assertEquals(2, loginCalls.get())
        assertEquals("tok-attempt-2", creds.getMobittiToken())
    }

    @Test
    fun fetchPrivateMessages_reloginsTransparentlyOnErrorCode1008SessionExpired() = runBlocking {
        val loginCalls = AtomicInteger(0)
        val messageCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                return when (request.path) {
                    "/servlet/RashimAppSrv" -> {
                        val n = loginCalls.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody(
                            """
                            <?xml version="1.0" encoding="utf-8" ?>
                            <app>
                              <result><ret_code>0</ret_code><text></text></result>
                              <data><id>tok-fresh-$n</id><club_id>256</club_id></data>
                            </app>
                            """.trimIndent(),
                        )
                    }
                    "/servlet/MobittiController/1.0/mobitti/getClientMessages" -> {
                        val callNum = messageCalls.incrementAndGet()
                        if (callNum == 1) {
                            MockResponse().setResponseCode(200).setBody(
                                """{"status":{"errorCode":"1008","errorMessage":"Session Expired","developerErrorMessage":""},"data":null}""",
                            )
                        } else {
                            assertTrue(body.contains("token=tok-fresh-1"))
                            MockResponse().setResponseCode(200).setBody(
                                """
                                {
                                  "status": { "errorCode": "", "errorMessage": "" },
                                  "data": [
                                    { "messageId": "m99", "sender": "מדור בחינות", "title": "הודעה לאחר התחברות מחדש", "time": "2027-01-02 02:50", "fields": [] }
                                  ],
                                  "offset": { "endOfSearch": true, "currentOffset": 1 }
                                }
                                """.trimIndent(),
                            )
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val creds = InMemoryCredentialProvider(
            initialCredentials = StoredCredentials("alice", "secret"),
            initialMobittiToken = "expired-15min-token",
        )
        val client = MobittiClient(
            httpClient = MobittiClient.createHttpClient(),
            credentialProvider = creds,
            baseUrl = server.url("/").toString(),
        )

        val messages = client.fetchAllPrivateMessages()
        assertEquals(1, loginCalls.get())
        assertEquals(2, messageCalls.get())
        assertEquals(listOf("m99"), messages.map { it.messageId })
        assertEquals("tok-fresh-1", creds.getMobittiToken())
    }

    @Test
    fun loginRetCode13_pausesMobittiAuthAndBlocksFurtherNetworkRetriesUntilCredentialsUpdated() = runBlocking {
        val loginCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/servlet/RashimAppSrv") {
                    val n = loginCalls.incrementAndGet()
                    return if (n == 1) {
                        MockResponse().setResponseCode(200).setBody(
                            """
                            <?xml version="1.0" encoding="utf-8" ?>
                            <app>
                              <result><ret_code>13</ret_code><text>Wrong password</text></result>
                            </app>
                            """.trimIndent(),
                        )
                    } else {
                        MockResponse().setResponseCode(200).setBody(
                            """
                            <?xml version="1.0" encoding="utf-8" ?>
                            <app>
                              <result><ret_code>0</ret_code><text></text></result>
                              <data><id>tok-after-update</id><club_id>256</club_id></data>
                            </app>
                            """.trimIndent(),
                        )
                    }
                }
                return MockResponse().setResponseCode(200).setBody(
                    """{"status":{"errorCode":"","errorMessage":""},"data":[]}""",
                )
            }
        }

        val creds = InMemoryCredentialProvider(
            initialCredentials = StoredCredentials("alice", "old-pass"),
        )
        val client = MobittiClient(
            httpClient = MobittiClient.createHttpClient(),
            credentialProvider = creds,
            baseUrl = server.url("/").toString(),
        )

        // First attempt hits ret_code=13 -> sets auth paused
        try {
            client.fetchExamsList()
            fail("Expected MobittiAuthException")
        } catch (err: MobittiAuthException) {
            assertTrue(err.isInvalidCredentials)
            assertTrue(err.isAuthPaused)
        }
        assertTrue(creds.isMobittiAuthPaused())
        assertNull(creds.getMobittiToken())
        assertEquals(1, loginCalls.get())

        // Second attempt must fail fast locally with ZERO network calls
        try {
            client.fetchExamsList()
            fail("Expected paused MobittiAuthException")
        } catch (err: MobittiAuthException) {
            assertTrue(err.isAuthPaused)
        }
        assertEquals(1, loginCalls.get())

        // Updating saved credentials resets pause flag and allows login again
        creds.saveCredentials("alice", "new-pass")
        assertFalse(creds.isMobittiAuthPaused())

        val result = client.fetchExamsList()
        assertEquals(0, result.size)
        assertEquals(2, loginCalls.get())
        assertEquals("tok-after-update", creds.getMobittiToken())
    }

    @Test
    fun fetchAllPrivateMessages_enforcesOnlyInFeedFalseAndPaginates() = runBlocking {
        val requestedForms = mutableListOf<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                return when (request.path) {
                    "/servlet/MobittiController/1.0/mobitti/getClientMessages" -> {
                        requestedForms += body
                        assertTrue("moduleId=646 is required", body.contains("moduleId=646"))
                        assertTrue("onlyInFeed=false must be enforced", body.contains("onlyInFeed=false"))
                        assertFalse("never fetch public campus feed", body.contains("onlyInFeed=true"))

                        if (body.contains("offset=0")) {
                            MockResponse().setResponseCode(200).setBody(
                                """
                                {
                                  "status": { "errorCode": "" },
                                  "data": [
                                    { "messageId": "m1", "sender": "מזכירות", "title": "הודעה 1", "time": "2027-01-01 09:00", "fields": [] },
                                    { "messageId": "m2", "sender": "מזכירות", "title": "הודעה 2", "time": "2027-01-01 08:00", "fields": [] }
                                  ],
                                  "offset": { "endOfSearch": false, "currentOffset": 2 }
                                }
                                """.trimIndent(),
                            )
                        } else {
                            MockResponse().setResponseCode(200).setBody(
                                """
                                {
                                  "status": { "errorCode": "" },
                                  "data": [
                                    { "messageId": "m2", "sender": "מזכירות", "title": "הודעה 2", "time": "2027-01-01 08:00", "fields": [] },
                                    { "messageId": "m3", "sender": "מדור בחינות", "title": "הודעה 3", "time": "2026-12-30 12:00", "fields": [] }
                                  ],
                                  "offset": { "endOfSearch": true, "currentOffset": 3 }
                                }
                                """.trimIndent(),
                            )
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val creds = InMemoryCredentialProvider(
            initialCredentials = StoredCredentials("alice", "secret"),
            initialMobittiToken = "valid-token",
        )
        val client = MobittiClient(
            httpClient = MobittiClient.createHttpClient(),
            credentialProvider = creds,
            baseUrl = server.url("/").toString(),
        )

        val messages = client.fetchAllPrivateMessages(pageSize = 2)
        assertEquals(2, requestedForms.size)
        assertEquals(listOf("m1", "m2", "m3"), messages.map { it.messageId })
    }
}
