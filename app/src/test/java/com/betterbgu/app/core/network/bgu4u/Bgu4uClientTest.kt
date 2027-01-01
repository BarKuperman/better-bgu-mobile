package com.betterbgu.app.core.network.bgu4u

import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Bgu4uClientTest {

    private lateinit var server: MockWebServer
    private lateinit var cookieJar: MoodleCookieJar
    private lateinit var client: Bgu4uClient

    private val fakeCreds = object : CredentialProvider {
        override val hasCredentialsFlow = kotlinx.coroutines.flow.flowOf(true)
        override suspend fun saveCredentials(username: String, password: String) = Unit
        override suspend fun getCredentials(): StoredCredentials = StoredCredentials("student1", "secret123")
        override suspend fun getUsername(): String = "student1"
        override suspend fun hasCredentials(): Boolean = true
        override suspend fun getGezerId(): String = "123456789"
        override suspend fun clear() = Unit
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cookieJar = MoodleCookieJar()
        val baseUrl = server.url("").toString().trimEnd('/')
        client = Bgu4uClient(
            httpClient = Bgu4uClient.createHttpClient(cookieJar),
            cookieJar = cookieJar,
            credentialProvider = fakeCreds,
            portalBaseUrl = baseUrl,
            reportsBaseUrl = baseUrl,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun loginBootstrap_andTwoStepTranscriptPdf_succeeds() = runTest {
        enqueueBootstrapResponses()

        // Step 1: GeneratePDF.php launcher HTML
        val baseUrl = server.url("").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                <html><body>
                <form id="generatedform" action="$baseUrl/reports/rwservlet" method="post">
                  <input type="hidden" name="server" value="aristo4stu419c" />
                  <input type="hidden" name="report" value="SCRRE31W" />
                  <input type="hidden" name="p_key" value="0123456789ABCDEF0123456789ABCDEF" />
                  <input type="hidden" name="cmdkey" value="prod" />
                </form>
                </body></html>
                """.trimIndent(),
            ),
        )
        // Step 2: rwservlet PDF bytes
        val pdfBytes = "%PDF-1.4\nFAKE_PDF_CONTENT".toByteArray()
        server.enqueue(
            MockResponse()
                .addHeader("Content-Type", "application/pdf")
                .setBody(okio.Buffer().write(pdfBytes)),
        )

        val result = client.fetchTranscriptPdfBytes(
            report = Bgu4uTranscriptReport.ENGLISH,
            includeMoeds = true,
            degreeCode = "1",
        )
        assertArrayEquals(pdfBytes, result)
    }

    @Test
    fun registrarDistribution_returnsNullForSmallBlankPdf() = runTest {
        enqueueBootstrapResponses()
        val baseUrl = server.url("").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """<form id="generatedform" action="$baseUrl/reports/rwservlet" method="post"><input type="hidden" name="report" value="SCRR016w"/></form>""",
            ),
        )
        val tinyBlankPdf = ("%PDF-1.4\n" + " ".repeat(1900)).toByteArray()
        server.enqueue(
            MockResponse()
                .addHeader("Content-Type", "application/pdf")
                .setBody(okio.Buffer().write(tinyBlankPdf)),
        )

        val bytes = client.fetchRegistrarDistributionPdfBytes(
            courseCode = "101.1.2031",
            year = 2026,
            semester = 1,
            term = Bgu4uDistributionTerm.MOED_B,
        )
        assertNull(bytes)
    }

    @Test
    fun expiredPKey_triggersSingleSilentReloginAndRetries() = runTest {
        enqueueBootstrapResponses()
        // First GeneratePDF.php returns expired session text
        server.enqueue(MockResponse().setBody("Session expired..."))
        // Silent re-login bootstrap
        enqueueBootstrapResponses()
        val baseUrl = server.url("").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """<form id="generatedform" action="$baseUrl/reports/rwservlet" method="post"><input type="hidden" name="report" value="SCRRE31W"/></form>""",
            ),
        )
        val pdfBytes = "%PDF-1.4\nOK".toByteArray()
        server.enqueue(
            MockResponse()
                .addHeader("Content-Type", "application/pdf")
                .setBody(okio.Buffer().write(pdfBytes)),
        )

        val bytes = client.fetchTranscriptPdfBytes(Bgu4uTranscriptReport.ENGLISH, includeMoeds = false)
        assertTrue(Bgu4uParsers.isValidPdfBytes(bytes))
    }

    @Test
    fun page35Distribution_fetchesHtmlStatsAndJetChartJson() = runTest {
        enqueueBootstrapResponses()
        server.enqueue(
            MockResponse().setBody(
                """
                <span id="P35_COURSE_DETAILS">101.1.2031-קורס (מועד 1)</span>
                <span id="P35_AVG_1">75.20</span>
                <span id="P35_STD_1">13.10</span>
                <input type="hidden" id="pSalt" value="SALT35" />
                <script>apex.widget.jetChart("R999602730319569417",{"ajaxIdentifier":"JET\u002FTOKEN"});</script>
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse()
                .addHeader("Content-Type", "application/json")
                .setBody("""{"series":[{"items":[{"name":"0-55","value":5},{"name":"80-84","value":20}]}]}"""),
        )

        val dist = client.fetchPage35Distribution(examId = "1000001", type = 1)
        assertEquals(25, dist?.totalExaminees)
        assertEquals(75.20, dist!!.mean!!, 0.01)
        assertEquals(20, dist.buckets[6].count)
    }

    @Test
    fun page35Distribution_returnsNullWithoutThrowingSessionExpired_whenChartMissing() = runTest {
        enqueueBootstrapResponses()
        server.enqueue(
            MockResponse().setBody(
                """
                <span id="P35_COURSE_DETAILS">101.1.2031-קורס</span>
                <input type="hidden" id="pSalt" value="SALT35" />
                <div>No chart script rendered</div>
                """.trimIndent(),
            ),
        )

        val dist = client.fetchPage35Distribution(examId = "1000001", type = 1)
        assertNull(dist)
        // Bootstrap (6 requests) + 1 Page 35 GET = 7 total (must NOT silently re-login!)
        assertEquals(7, server.requestCount)
    }

    @Test
    fun page22ExamRows_parsesHtmlEscapedDaEventInsideDivWrapper() = runTest {
        enqueueBootstrapResponses()
        // GET Page 22 form
        server.enqueue(
            MockResponse().setBody(
                """
                <html><head><base href="/apex/" /></head><body>
                <form id="wwvFlowForm" action="wwv_flow.accept" method="post">
                  <input type="hidden" id="pFlowId" name="p_flow_id" value="1009" />
                  <input type="hidden" id="pFlowStepId" name="p_flow_step_id" value="22" />
                  <input type="hidden" id="pInstance" name="p_instance" value="555111222" />
                  <input type="hidden" id="pPageSubmissionId" name="p_page_submission_id" value="999" />
                  <input type="hidden" id="pReloadOnSubmit" name="p_reload_on_submit" value="S" />
                  <input type="hidden" id="pSalt" value="salt22" />
                  <input type="hidden" id="pPageFormRegionChecksums" value="[]" />
                  <input type="hidden" id="pPageItemsRowVersion" value="" />
                  <input type="hidden" id="pPageItemsProtected" value="PROT22" />
                  <input type="hidden" name="P22_COURSE_DEP" value="" />
                  <input type="hidden" name="P22_COURSE_DEG_LEVEL" value="" />
                  <input type="hidden" name="P22_COURSE" value="" />
                  <input type="hidden" name="P22_INSTITUTION" value="0" />
                  <input type="hidden" name="P22_SHOW_REGION" value="0" />
                </form></body></html>
                """.trimIndent(),
            ),
        )
        // POST wwv_flow.accept -> 302 to Page 22 with p22_show_region=1
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/apex/10g/r/f_kiosk1009/22?p22_show_region=1&session=555111222&cs=NEWCS"),
        )
        // GET submitted Page 22 with div#my_published_grades wrapper and &#x27; entities
        server.enqueue(
            MockResponse().setBody(
                """
                <div id="my_published_grades">
                  <table class="t-Report-report">
                    <tbody>
                      <tr>
                        <td>1(א')</td>
                        <td>01/02/2026</td>
                        <td>86</td>
                        <td>89</td>
                        <td><a href="javascript:$.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;2525392&#x27;,1]]);">התפלגות בחינה</a></td>
                        <td><a href="javascript:$.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;2525392&#x27;,2]]);">התפלגות סופי</a></td>
                        <td></td>
                      </tr>
                    </tbody>
                  </table>
                </div>
                """.trimIndent(),
            ),
        )

        val rows = client.fetchPage22ExamRows(courseCode = "101.1.2031", year = 2026, semester = 1)
        assertEquals(1, rows.size)
        assertEquals(1, rows[0].moedNumber)
        assertEquals("2525392", rows[0].examDistributionId)
        assertEquals("2525392", rows[0].finalDistributionId)
    }

    private fun enqueueBootstrapResponses() {
        // 1. GET login_desktop
        server.enqueue(
            MockResponse()
                .addHeader("Set-Cookie", "BGU_SC=abc123; Path=/apex/; HttpOnly")
                .setBody(
                    """
                    <html><head><base href="/apex/" /></head><body>
                    <form id="wwvFlowForm" action="wwv_flow.accept" method="post">
                      <input type="hidden" id="pFlowId" name="p_flow_id" value="1004" />
                      <input type="hidden" id="pFlowStepId" name="p_flow_step_id" value="101" />
                      <input type="hidden" id="pInstance" name="p_instance" value="555111222" />
                      <input type="hidden" id="pPageSubmissionId" name="p_page_submission_id" value="999" />
                      <input type="hidden" id="pReloadOnSubmit" name="p_reload_on_submit" value="A" />
                      <input type="hidden" id="pSalt" value="salt1" />
                      <input type="hidden" id="pPageFormRegionChecksums" value="&#x5B;&#x5D;" />
                      <input type="hidden" id="pPageItemsRowVersion" value="" />
                      <input type="hidden" id="pPageItemsProtected" value="PROT&#x2F;1" />
                      <input type="hidden" name="P0_LANG" value="he" />
                      <input type="hidden" name="P101_PATH" value="" />
                      <input type="hidden" data-for="P101_PATH" value="CK&#x2F;1" />
                      <input type="text" name="P101_X1" value="" />
                      <input type="password" name="P101_X2" value="" />
                      <input type="text" name="P101_X3" value="" />
                    </form></body></html>
                    """.trimIndent(),
                ),
        )
        // 2. POST wwv_flow.accept -> 302 home
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/apex/10g/r/f_login1004/home?session=555111222"),
        )
        // 3. GET home
        server.enqueue(MockResponse().setBody("<html><title>דף הבית</title></html>"))
        // 4. GET f_kiosk1009/home
        server.enqueue(
            MockResponse().setBody(
                """
                <a href="/apex/10g/r/f_kiosk1009/22?p0_lang=he&amp;session=555111222&amp;cs=CS22">הציונים שלי</a>
                <a href="/apex/10g/r/f_kiosk1009/16?p0_lang=he&amp;session=555111222&amp;cs=CS16">גליון</a>
                """.trimIndent(),
            ),
        )
        // 5. GET Page 22 (contains p_key)
        server.enqueue(
            MockResponse().setBody(
                """<script>window.open('https://reports4u22.bgu.ac.il/GeneratePDF.php?server=aristo4stu419c/report=SCRR016w/p_key=0123456789ABCDEF0123456789ABCDEF/p_year=2026')</script>""",
            ),
        )
        // 6. GET Page 16 (degree selector)
        server.enqueue(
            MockResponse().setBody(
                """<select id="P16_DEGREE"><option value="1">B.Sc</option></select>""",
            ),
        )
    }
}
