package com.betterbgu.app.e2e.server

import com.betterbgu.app.core.network.bgu4u.PdfTextExtractor
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class RecordedBgu4uCall(
    val method: String,
    val path: String,
    val cookieHeader: String?,
    val body: String,
)

/**
 * Stateful local [MockWebServer] simulating BGU4U Oracle APEX 20.2 (`f_login1004`, `f_kiosk1009`)
 * and Oracle Reports (`GeneratePDF.php` -> `/reports/rwservlet`) for emulator-free E2E tests.
 *
 * Fake PDF responses embed UTF-8 text after `%PDF-1.4\n` (padded past the 4 KB blank-PDF guard),
 * extracted cleanly via [plainTextPdfExtractor] so real [com.betterbgu.app.core.network.bgu4u.Bgu4uPdfParsers]
 * run end-to-end without requiring Android font assets.
 */
class FakeBgu4uServer {

    private val server = MockWebServer()
    val recordedCalls = CopyOnWriteArrayList<RecordedBgu4uCall>()

    @Volatile
    var offline: Boolean = false

    @Volatile
    var institutionCode: Int = 0 // 0 = Beer-Sheva, 4 = Eilat

    @Volatile
    var institutionNameEn: String = "Ben-Gurion University Of The Negev"

    @Volatile
    var algorithmsGrade: Int = 94

    @Volatile
    var operatingSystemsGrade: Int? = 86

    @Volatile
    var officialGpa: Double = 90.25

    /**
     * Custom distribution overrides keyed by `"courseCode|year|semester|gradeParam"`
     * (e.g. `"202.1.2041|2027|1|5"`).
     */
    val customDistributions = ConcurrentHashMap<String, String>()

    val baseUrl: String
        get() = server.url("").toString().trimEnd('/')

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
                RecordedBgu4uCall(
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
                path.startsWith("/apex/10g/r/f_login1004/login_desktop") -> handleLoginDesktop()
                path.startsWith("/apex/wwv_flow.accept") && method == "POST" -> handleLoginAccept()
                path.startsWith("/apex/10g/r/f_login1004/home") ->
                    MockResponse().setBody("<html><title>דף הבית</title></html>")
                path.startsWith("/apex/10g/r/f_kiosk1009/home") -> handleKioskHome()
                path.startsWith("/apex/10g/r/f_kiosk1009/22") -> handlePage22()
                path.startsWith("/apex/10g/r/f_kiosk1009/16") ->
                    MockResponse().setBody("""<select id="P16_DEGREE"><option value="1">B.Sc</option></select>""")
                path.startsWith("/GeneratePDF.php") -> handleGeneratePdfForm(path)
                path.startsWith("/reports/rwservlet") && method == "POST" -> handleRwServlet(body)
                path.startsWith("/catalog/") -> MockResponse().setResponseCode(404)
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private fun handleLoginDesktop(): MockResponse = MockResponse()
        .addHeader("Set-Cookie", "BGU_SC=e2e_bgu4u_cookie; Path=/apex/; HttpOnly")
        .setBody(
            """
            <html><head><base href="/apex/" /></head><body>
            <form id="wwvFlowForm" action="wwv_flow.accept" method="post">
              <input type="hidden" id="pFlowId" name="p_flow_id" value="1004" />
              <input type="hidden" id="pFlowStepId" name="p_flow_step_id" value="101" />
              <input type="hidden" id="pInstance" name="p_instance" value="888777666" />
              <input type="hidden" id="pPageSubmissionId" name="p_page_submission_id" value="101" />
              <input type="hidden" id="pReloadOnSubmit" name="p_reload_on_submit" value="A" />
              <input type="hidden" id="pSalt" value="salt_e2e" />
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
        )

    private fun handleLoginAccept(): MockResponse = MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "/apex/10g/r/f_login1004/home?session=888777666")

    private fun handleKioskHome(): MockResponse = MockResponse().setBody(
        """
        <a href="/apex/10g/r/f_kiosk1009/22?p0_lang=he&amp;session=888777666&amp;cs=CS22">הציונים שלי</a>
        <a href="/apex/10g/r/f_kiosk1009/16?p0_lang=he&amp;session=888777666&amp;cs=CS16">גליון</a>
        """.trimIndent(),
    )

    private fun handlePage22(): MockResponse = MockResponse().setBody(
        """
        <html><body>
          <input type="hidden" id="P22_INSTITUTION" name="P22_INSTITUTION" value="$institutionCode" />
          <script>window.open('$baseUrl/GeneratePDF.php?server=aristo4stu419c/report=SCRR016w/p_key=0123456789ABCDEF0123456789ABCDEF/p_year=2027/out_institution=$institutionCode')</script>
          <table id="my_published_grades">
            <tbody></tbody>
          </table>
        </body></html>
        """.trimIndent(),
    )

    private fun handleGeneratePdfForm(path: String): MockResponse {
        val query = path.substringAfter('?', "")
        val params = LinkedHashMap<String, String>()
        for (part in query.split('&', '/')) {
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = URLDecoder.decode(part.substring(0, eq), "UTF-8")
                val v = URLDecoder.decode(part.substring(eq + 1), "UTF-8")
                params[k] = v
            }
        }
        val inputs = params.entries.joinToString("\n") { (k, v) ->
            """<input type="hidden" name="$k" value="$v" />"""
        }
        return MockResponse().setBody(
            """
            <html><body>
              <form id="generatedform" action="$baseUrl/reports/rwservlet" method="post">
                $inputs
              </form>
            </body></html>
            """.trimIndent(),
        )
    }

    private fun handleRwServlet(body: String): MockResponse {
        val fields = parseFormBody(body)
        val report = fields["report"].orEmpty()
        val payloadText = when (report) {
            "SCRRE31W" -> buildEnglishTranscriptText()
            "SCRR031W" -> buildHebrewTranscriptText()
            "SCRR016w" -> {
                val dep = fields["out_dep"].orEmpty()
                val deg = fields["out_deg"].orEmpty()
                val crs = fields["out_course"].orEmpty()
                val courseCode = "$dep.$deg.$crs"
                val year = fields["out_year"]?.toIntOrNull() ?: 2026
                val sem = fields["out_semester"]?.toIntOrNull() ?: 1
                val gradeParam = fields["p_grade"]?.toIntOrNull() ?: 5
                buildDistributionText(courseCode, year, sem, gradeParam)
            }
            else -> null
        }

        if (payloadText == null) {
            // Blank Registrar PDF (< 4096 bytes)
            val blank = "%PDF-1.4\n% blank\n%%EOF\n".toByteArray(Charsets.UTF_8)
            return MockResponse()
                .addHeader("Content-Type", "application/pdf")
                .setBody(Buffer().write(blank))
        }

        val paddedPdf = buildPaddedFakePdfBytes(payloadText)
        return MockResponse()
            .addHeader("Content-Type", "application/pdf")
            .setBody(Buffer().write(paddedPdf))
    }

    private fun buildEnglishTranscriptText(): String {
        val osLine = operatingSystemsGrade?.let { grade ->
            "2027 - 1 1 202.1.2081 Operating Systems Prof. Cohen Lecture  $grade    5 6\nTerm One: $grade"
        } ?: "2027 - 1 1 202.1.2081 Operating Systems Prof. Cohen Lecture ====    5 6"
        return """
            Ben-Gurion University of the Negev 01/01/27 12:00:00
            Student Administration Page Number: 1
            Academic Secretariat
            To: Example Student
            ID. Number: 123456789
            Academic Record
            Year/
            Semester Group Course Course Name Lecturer  Type Grade Credits Hours Comments
            Institution: $institutionNameEn
            Department: 202 Computer Science Degree: .B.Sc in Computer Science
            Completed Studies
            $osLine
            1 202.1.2041 Algorithms Dr. Levi Lecture  $algorithmsGrade    5 6
            Term One: $algorithmsGrade
            2026 - 2 2 202.1.1011 Intro to CS Dr. Dana Lecture  90    5 6
            Term One: 90
            Path Credits:   15.00 Path Average:   ${String.format(java.util.Locale.US, "%.2f", officialGpa)}
            .B.Sc in Computer Science - Credits: 15  Total Average: ${String.format(java.util.Locale.US, "%.2f", officialGpa)}
            Note:
            This document is for internal use only.
        """.trimIndent()
    }

    private fun buildHebrewTranscriptText(): String = """
        אוניברסיטת בן-גוריון בנגב
        2027 - 1 1 202.1.2081 מערכות הפעלה פרופ' כהן הרצאה 86 5 6
        2027 - 1 1 202.1.2041 אלגוריתמים ד"ר לוי הרצאה $algorithmsGrade 5 6
        2026 - 2 2 202.1.1011 מבוא למדעי המחשב ד"ר דנה הרצאה 90 5 6
    """.trimIndent()

    private fun buildDistributionText(
        courseCode: String,
        year: Int,
        semester: Int,
        gradeParam: Int,
    ): String? {
        customDistributions["$courseCode|$year|$semester|$gradeParam"]?.let { return it }
        if (year < 2020) return null
        val meanBase = when {
            semester == 1 && year == 2027 -> 81.40
            semester == 1 && year == 2026 -> 79.80
            semester == 1 && year == 2025 -> 82.10
            semester == 1 && year == 2024 -> 77.50
            semester == 2 && year == 2026 -> 73.20
            semester == 2 && year == 2025 -> 72.40
            else -> 76.50
        } + when (gradeParam) {
            1 -> -2.5
            2 -> -4.0
            else -> 0.0
        }
        val title = when (courseCode) {
            "202.1.2041" -> "אלגוריתמים"
            "202.1.2081", "232.1.2082" -> "מעבדה מורחבת בתכנות מערכות"
            "232.1.3051", "202.1.3051" -> "מערכות הפעלה"
            else -> "קורס $courseCode"
        }
        return """
            $year/$semester (ציון סופי לכלל הנבחנים)   קורס $courseCode -$title
            10 0-55
            5 56-59
            10 60-64
            12 65-69
            18 70-74
            25 75-79
            30 80-84
            22 85-89
            18 90-94
            10 94<
            160 סך תלמידים
            ממוצע ${String.format(java.util.Locale.US, "%.2f", meanBase)}
            סטיית תקן 12.40
        """.trimIndent()
    }

    private fun buildPaddedFakePdfBytes(text: String): ByteArray {
        val header = "%PDF-1.4\n$TEXT_START_MARKER\n$text\n$TEXT_END_MARKER\n"
        val raw = header.toByteArray(Charsets.UTF_8)
        if (raw.size >= 4300) return raw
        val padLen = 4300 - raw.size
        val padding = ("% " + " ".repeat(padLen) + "\n%%EOF\n").toByteArray(Charsets.US_ASCII)
        return raw + padding
    }

    private fun parseFormBody(body: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (pair in body.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
                val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                result[k] = v
            }
        }
        return result
    }

    companion object {
        private const val TEXT_START_MARKER = "%BGU_E2E_TEXT_START"
        private const val TEXT_END_MARKER = "%BGU_E2E_TEXT_END"

        fun plainTextPdfExtractor(): PdfTextExtractor = PdfTextExtractor { pdfBytes ->
            val raw = pdfBytes.toString(Charsets.UTF_8)
            val start = raw.indexOf(TEXT_START_MARKER)
            val end = raw.indexOf(TEXT_END_MARKER)
            if (start >= 0 && end > start) {
                raw.substring(start + TEXT_START_MARKER.length, end).trim()
            } else {
                raw
            }
        }
    }
}
