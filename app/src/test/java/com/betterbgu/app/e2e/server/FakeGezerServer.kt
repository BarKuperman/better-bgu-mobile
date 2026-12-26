package com.betterbgu.app.e2e.server

import com.betterbgu.app.core.network.gezer.GezerExamsParsers
import com.betterbgu.app.e2e.fixtures.BguFixtures
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

data class RecordedGezerCall(
    val method: String,
    val path: String,
    val cookieHeader: String?,
    val body: String,
)

/**
 * Stateful local [MockWebServer] simulating BGU Gezer/Meser (`windows-1255` encoding,
 * `PHPSESSID` session cookies, historical semesters, and 2-step `tiflink.php` → `exam.php` PDF scans).
 */
class FakeGezerServer {

    private val server = MockWebServer()
    val recordedCalls = CopyOnWriteArrayList<RecordedGezerCall>()

    @Volatile
    var validId: String = BguFixtures.DEFAULT_GEZER_ID

    @Volatile
    var validUsername: String = BguFixtures.DEFAULT_USERNAME

    @Volatile
    var validPassword: String = BguFixtures.DEFAULT_PASSWORD

    @Volatile
    var offline: Boolean = false

    private val sessionCounter = AtomicInteger(1)
    private val activeSessions = CopyOnWriteArrayList<String>()

    val baseUrl: String
        get() = server.url("/meser").toString().trimEnd('/')

    fun start() {
        server.dispatcher = dispatcher
        server.start()
    }

    fun shutdown() {
        runCatching { server.shutdown() }
    }

    private val dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val method = request.method.orEmpty()
            val body = request.body.readUtf8()
            val cookieHeader = request.getHeader("Cookie")

            recordedCalls.add(
                RecordedGezerCall(
                    method = method,
                    path = path,
                    cookieHeader = cookieHeader,
                    body = body,
                ),
            )

            if (offline) {
                return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
            }

            return when {
                path == "/meser/main.php" && method == "POST" -> handleMainLogin(body)
                path.startsWith("/meser/crslist.php") && method == "GET" -> handleHistory(cookieHeader)
                path == "/meser/tiflink.php" && method == "POST" -> handleTifLink(cookieHeader)
                path.startsWith("/meser/exam.php") && method == "POST" -> handleExamPdf(cookieHeader)
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private fun handleMainLogin(body: String): MockResponse {
        val valid = body.contains("username=$validUsername") &&
            body.contains("pass=$validPassword") &&
            body.contains("id=$validId")
        if (!valid) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=windows-1255")
                .setBody(Buffer().write(BguFixtures.gezerInvalidIdHtmlBytes()))
        }
        val sessionId = "GEZER_SESS_${sessionCounter.getAndIncrement()}"
        activeSessions.add(sessionId)
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=windows-1255")
            .addHeader("Set-Cookie", "PHPSESSID=$sessionId; Path=/meser")
            .setBody(Buffer().write(BguFixtures.gezerRecentHtmlBytes()))
    }

    private fun handleHistory(cookieHeader: String?): MockResponse {
        if (!hasActiveSession(cookieHeader)) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=windows-1255")
                .setBody(Buffer().write(BguFixtures.gezerInvalidIdHtmlBytes()))
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=windows-1255")
            .setBody(Buffer().write(BguFixtures.gezerHistoryHtmlBytes()))
    }

    private fun handleTifLink(cookieHeader: String?): MockResponse {
        if (!hasActiveSession(cookieHeader)) {
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=windows-1255")
                .setBody(Buffer().write(BguFixtures.gezerInvalidIdHtmlBytes()))
        }
        val confirmFormHtml = """
            <html><body>
              <form action="exam.php" method="POST">
                <input type="hidden" name="expars" value="EXPARS_2027_TOKEN" />
                <input type="submit" name="toopen1" value="הורדה כקובץ PDF" />
              </form>
            </body></html>
        """.trimIndent().toByteArray(GezerExamsParsers.WINDOWS_1255)
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/html; charset=windows-1255")
            .setBody(Buffer().write(confirmFormHtml))
    }

    private fun handleExamPdf(cookieHeader: String?): MockResponse {
        if (!hasActiveSession(cookieHeader)) {
            return MockResponse().setResponseCode(403)
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "application/pdf")
            .setBody(Buffer().write(BguFixtures.minimalValidPdfBytesWithBguLeadingWhitespace()))
    }

    private fun hasActiveSession(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        return activeSessions.any { cookieHeader.contains("PHPSESSID=$it") }
    }
}
