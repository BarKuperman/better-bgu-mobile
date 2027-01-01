package com.betterbgu.app.core.network.bgu4u

import com.betterbgu.app.core.network.ApiErrorSink
import com.betterbgu.app.core.network.LogRedactor
import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

class Bgu4uAuthException(
    override val message: String,
    val isInvalidCredentials: Boolean = false,
    val isMissingId: Boolean = false,
) : IOException(message)

enum class Bgu4uTranscriptReport(val reportCode: String) {
    ENGLISH("SCRRE31W"),
    HEBREW("SCRR031W"),
}

enum class Bgu4uDistributionTerm(val gradeParam: Int, val hebrewLabel: String) {
    ALL(5, "כלל הנבחנים"),
    MOED_A(1, "מועד א'"),
    MOED_B(2, "מועד ב'"),
    MOED_C(3, "מועד ג'"),
    MOED_D(4, "מועד ד'"),
}

data class Bgu4uSessionBootstrap(
    val sessionId: String,
    val pKey: String,
    val page22Url: String,
    val page16Url: String?,
    val degrees: List<Bgu4uDegreeOption>,
    val institutionCode: Int? = null,
)

/**
 * Isolated OkHttp client for BGU's Oracle APEX student portal (`https://bgu4u22.bgu.ac.il`)
 * and Oracle Reports PDF server (`https://reports4u22.bgu.ac.il`).
 *
 * Uses its own encrypted [MoodleCookieJar] completely separate from Moodle and Gezer,
 * enforces strict origin validation on `GeneratePDF.php` -> `/reports/rwservlet`,
 * and recovers transparently from APEX `BGU-1202` / `Session expired...` timeouts.
 */
class Bgu4uClient(
    private val httpClient: OkHttpClient,
    private val cookieJar: MoodleCookieJar,
    private val credentialProvider: CredentialProvider,
    val portalBaseUrl: String = DEFAULT_PORTAL_BASE_URL,
    val reportsBaseUrl: String = DEFAULT_REPORTS_BASE_URL,
    private val errorSink: ApiErrorSink? = null,
) {
    private val normalizedPortalBase = portalBaseUrl.trimEnd('/')
    private val normalizedReportsBase = reportsBaseUrl.trimEnd('/')
    private val authMutex = Mutex()

    @Volatile
    private var cachedSession: Bgu4uSessionBootstrap? = null

    fun clearSession() {
        cachedSession = null
        cookieJar.clear()
    }

    suspend fun ensureSession(forceRefresh: Boolean = false): Bgu4uSessionBootstrap =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cachedSession?.let { return@withContext it }
            }
            authMutex.withLock {
                if (!forceRefresh) {
                    cachedSession?.let { return@withLock it }
                }
                val bootstrapped = loginAndBootstrapLocked()
                cachedSession = bootstrapped
                bootstrapped
            }
        }

    /**
     * Single-flight refresh that avoids redundant re-logins (and cookie wipes) when multiple
     * parallel requests observe the same expired session ID concurrently.
     */
    private suspend fun refreshSessionIfStale(failedSessionId: String): Bgu4uSessionBootstrap =
        withContext(Dispatchers.IO) {
            authMutex.withLock {
                val current = cachedSession
                if (current != null && current.sessionId != failedSessionId) {
                    return@withLock current
                }
                val bootstrapped = loginAndBootstrapLocked()
                cachedSession = bootstrapped
                bootstrapped
            }
        }

    /**
     * Fetches the official academic transcript PDF (`SCRRE31W` English or `SCRR031W` Hebrew)
     * via the verified 2-step `GeneratePDF.php` -> `/reports/rwservlet` flow.
     */
    suspend fun fetchTranscriptPdfBytes(
        report: Bgu4uTranscriptReport,
        includeMoeds: Boolean,
        degreeCode: String = "1",
    ): ByteArray = withContext(Dispatchers.IO) {
        executeWithSessionRetry { session ->
            val termsFlag = if (includeMoeds) 1 else 0
            val effectiveDegree = degreeCode.ifBlank { session.degrees.firstOrNull()?.code ?: "1" }
            val url = "$normalizedReportsBase/GeneratePDF.php" +
                "?server=$REPORTS_SERVER" +
                "/report=${report.reportCode}" +
                "/p_key=${session.pKey}" +
                "/p_terms=$termsFlag" +
                "/P_STUDENT_DEGREE=$effectiveDegree"
            downloadReportPdfBytes(url = url, endpointName = "bgu4u/${report.reportCode}")
        }
    }

    /**
     * Fetches the Official Registrar grade distribution PDF (`SCRR016w`) for [courseCode]
     * (`<dep>.<deg>.<course>`), [year], [semester], and [term].
     * Returns `null` if the server returns a blank/empty PDF (`< 4096` bytes).
     */
    suspend fun fetchRegistrarDistributionPdfBytes(
        courseCode: String,
        year: Int,
        semester: Int,
        term: Bgu4uDistributionTerm,
        institution: Int = 0,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val parts = courseCode.trim().split('.')
        if (parts.size != 3) {
            throw IOException("Invalid BGU course code format: $courseCode")
        }
        val (dep, degLevel, courseNum) = parts
        val bytes = executeWithSessionRetry { session ->
            val url = "$normalizedReportsBase/GeneratePDF.php" +
                "?server=$REPORTS_SERVER" +
                "/report=$REPORT_DISTRIBUTION" +
                "/p_key=${session.pKey}" +
                "/p_year=$year" +
                "/p_semester=$semester" +
                "/out_institution=$institution" +
                "/grade=${term.gradeParam}" +
                "/list_department=*$dep@" +
                "/list_degree_level=*$degLevel@" +
                "/list_course=*$courseNum@" +
                "/LIST_GROUP=*@" +
                "/P_FOR_STUDENT=1"
            downloadReportPdfBytes(url = url, endpointName = "bgu4u/$REPORT_DISTRIBUTION")
        }
        if (bytes.size < MIN_POPULATED_DISTRIBUTION_PDF_BYTES) null else bytes
    }

    /**
     * Submits Page 22 (`הציונים שלי`) for a single course on demand to retrieve lecturer-reported
     * exam rows and their `DAEvent` `<EXAM_ID>`s (needed for Page 35 raw exam distributions).
     */
    suspend fun fetchPage22ExamRows(
        courseCode: String,
        year: Int,
        semester: Int,
        institution: Int = 0,
    ): List<ParsedPage22ExamRow> = withContext(Dispatchers.IO) {
        val parts = courseCode.trim().split('.')
        if (parts.size != 3) return@withContext emptyList()
        val (dep, degLevel, courseNum) = parts

        executeWithSessionRetry { session ->
            val page22Resp = executeGetFollowingRedirects(session.page22Url, referer = null)
            if (Bgu4uParsers.isSessionExpired(page22Resp.body, page22Resp.finalUrl)) {
                return@executeWithSessionRetry SessionCallResult.SessionExpired
            }
            val tokens = Bgu4uParsers.parseApexFormTokens(page22Resp.body)
                ?: return@executeWithSessionRetry SessionCallResult.SessionExpired

            val overrides = linkedMapOf(
                "P22_YEAR" to year.toString(),
                "P22_SEMESTER" to semester.toString(),
                "P22_COURSE_LIST" to courseCode,
                "P22_COURSE_DEP" to dep,
                "P22_COURSE_DEG_LEVEL" to degLevel,
                "P22_COURSE" to courseNum,
                "P22_INSTITUTION" to institution.toString(),
                "P22_SHOW_REGION" to "1",
                "P22_TERM" to "5",
            )
            val pJson = Bgu4uParsers.buildApexSubmitJson(tokens = tokens, itemOverrides = overrides)
            val acceptUrl = resolveApexActionUrl(page22Resp.finalUrl, tokens.baseHref, tokens.formAction)
            val formBody = FormBody.Builder()
                .add("p_flow_id", tokens.flowId)
                .add("p_flow_step_id", tokens.stepId)
                .add("p_instance", tokens.instance.ifBlank { session.sessionId })
                .add("p_debug", "")
                .add("p_request", "P22_SUBMIT")
                .add("p_reload_on_submit", tokens.reloadOnSubmit)
                .add("p_page_submission_id", tokens.submissionId)
                .add("p_json", pJson)
                .build()

            val postResp = executePost(
                url = acceptUrl,
                body = formBody,
                referer = page22Resp.finalUrl,
                xhr = tokens.reloadOnSubmit.equals("A", ignoreCase = true),
            )
            if (Bgu4uParsers.isF5WafBlockPage(postResp.body)) {
                throw IOException("BGU4U request was rejected by firewall")
            }

            val nextUrl = postResp.location?.let { resolveUrl(postResp.finalUrl, it) }
                ?: Bgu4uParsers.extractRedirectUrlFromJson(postResp.body)?.let { resolveUrl(postResp.finalUrl, it) }
            if (nextUrl == null) {
                if (Bgu4uParsers.isSessionExpired(postResp.body, postResp.finalUrl)) {
                    return@executeWithSessionRetry SessionCallResult.SessionExpired
                }
                return@executeWithSessionRetry SessionCallResult.Value(Bgu4uParsers.parsePage22ExamRows(postResp.body))
            }

            val submittedResp = executeGetFollowingRedirects(nextUrl, referer = page22Resp.finalUrl)
            if (Bgu4uParsers.isSessionExpired(submittedResp.body, submittedResp.finalUrl)) {
                return@executeWithSessionRetry SessionCallResult.SessionExpired
            }
            val parsedRows = Bgu4uParsers.parsePage22ExamRows(submittedResp.body)
            if (parsedRows.isEmpty()) {
                val hasNoData = submittedResp.body.contains("nodatafound", ignoreCase = true)
                val hasTable = submittedResp.body.contains("my_published_grades", ignoreCase = true)
                val hasDaEvent = submittedResp.body.contains("DAEvent", ignoreCase = true)
                recordError(
                    endpoint = "bgu4u/page22_submit",
                    httpStatus = submittedResp.statusCode,
                    errorCode = "empty_rows",
                    message = "Page 22 returned 0 exam rows (hasTable=$hasTable, hasNoData=$hasNoData, hasDAEvent=$hasDaEvent)",
                )
            }
            SessionCallResult.Value(parsedRows)
        }
    }

    /**
     * Fetches Page 35 (`התפלגויות`) metadata/stats HTML and invokes the Oracle JET chart
     * `POST /apex/wwv_flow.ajax` JSON endpoint for a specific [examId] and [type] (`1` = exam grade,
     * `2` = lecturer final grade).
     */
    suspend fun fetchPage35Distribution(
        examId: String,
        type: Int,
        courseCode: String? = null,
        courseName: String? = null,
        year: Int? = null,
        semester: Int? = null,
        termLabel: String? = null,
    ): ParsedGradeDistribution? = withContext(Dispatchers.IO) {
        executeWithSessionRetry { session ->
            val page35Url = "$normalizedPortalBase/apex/f?p=1009:35:${session.sessionId}::NO::P35_EXAM,P35_TYPE:$examId,$type"
            val pageResp = executeGetFollowingRedirects(page35Url, referer = session.page22Url)
            if (Bgu4uParsers.isSessionExpired(pageResp.body, pageResp.finalUrl)) {
                return@executeWithSessionRetry SessionCallResult.SessionExpired
            }
            val parsedMeta = Bgu4uParsers.parsePage35Html(pageResp.body, type = type)
            val ajaxId = parsedMeta.chartAjaxIdentifier
            if (ajaxId == null) {
                val hasJet = pageResp.body.contains("jetChart", ignoreCase = true)
                val hasRegionId = pageResp.body.contains("R999602730319569417")
                val hasAjaxKey = pageResp.body.contains("ajaxIdentifier", ignoreCase = true)
                val hasRegionPrefix = pageResp.body.contains("UkVHSU9O")
                recordError(
                    endpoint = "bgu4u/page35",
                    httpStatus = pageResp.statusCode,
                    errorCode = "missing_jet_ajax_id",
                    message = "Page 35 missing chart ajaxIdentifier (len=${pageResp.body.length}, jet=$hasJet, regId=$hasRegionId, ajaxKey=$hasAjaxKey, regB64=$hasRegionPrefix)",
                )
                return@executeWithSessionRetry SessionCallResult.Value(null)
            }
            val tokens = Bgu4uParsers.parseApexFormTokens(pageResp.body)
            val salt = parsedMeta.salt ?: tokens?.salt.orEmpty()

            // Primary payload matches Oracle APEX 20.2 jetChart widget (`{"salt":"..."}`, ~290 bytes);
            // fall back once with full pageItems object if server returns non-chart JSON.
            val candidatePayloads = buildList {
                add(Bgu4uParsers.buildJetChartAjaxJson(salt = salt))
                if (tokens != null) {
                    add(
                        Bgu4uParsers.buildJetChartAjaxJson(
                            salt = salt,
                            protectedItems = tokens.protectedItems,
                            rowVersion = tokens.rowVersion,
                        ),
                    )
                }
            }

            var parsedDist: ParsedGradeDistribution? = null
            var lastStatus: Int? = null
            var lastBody = ""
            for (payload in candidatePayloads) {
                val ajaxBody = FormBody.Builder()
                    .add("p_flow_id", "1009")
                    .add("p_flow_step_id", "35")
                    .add("p_instance", session.sessionId)
                    .add("p_debug", "")
                    .add("p_request", "PLUGIN=$ajaxId")
                    .add("p_json", payload)
                    .build()

                val ajaxResp = executePost(
                    url = "$normalizedPortalBase/apex/wwv_flow.ajax",
                    body = ajaxBody,
                    referer = page35Url,
                    xhr = true,
                )
                if (Bgu4uParsers.isSessionExpired(ajaxResp.body, ajaxResp.finalUrl)) {
                    return@executeWithSessionRetry SessionCallResult.SessionExpired
                }
                lastStatus = ajaxResp.statusCode
                lastBody = ajaxResp.body
                parsedDist = Bgu4uParsers.parsePage35ChartJson(
                    jsonText = ajaxResp.body,
                    pageMeta = parsedMeta,
                    courseCode = courseCode,
                    courseName = courseName,
                    year = year,
                    semester = semester,
                    termLabel = termLabel,
                )
                if (parsedDist != null) break
            }
            if (parsedDist == null) {
                recordError(
                    endpoint = "bgu4u/page35_ajax",
                    httpStatus = lastStatus,
                    errorCode = "invalid_chart_json",
                    message = "Page 35 JET chart response could not be parsed: ${LogRedactor.redact(lastBody, 200)}",
                )
            }
            SessionCallResult.Value(parsedDist)
        }
    }

    private suspend fun <T> executeWithSessionRetry(
        block: suspend (Bgu4uSessionBootstrap) -> SessionCallResult<T>,
    ): T {
        val initialSession = ensureSession(forceRefresh = false)
        when (val first = block(initialSession)) {
            is SessionCallResult.Value -> return first.data
            SessionCallResult.SessionExpired -> Unit
        }

        val refreshedSession = refreshSessionIfStale(failedSessionId = initialSession.sessionId)
        return when (val second = block(refreshedSession)) {
            is SessionCallResult.Value -> second.data
            SessionCallResult.SessionExpired -> {
                cachedSession = null
                recordError(
                    endpoint = "bgu4u/session_retry",
                    httpStatus = null,
                    errorCode = "session_expired_after_retry",
                    message = "BGU4U request still reported session expired after silent re-login",
                )
                throw Bgu4uAuthException("BGU4U session expired. Please try again.")
            }
        }
    }

    private suspend fun loginAndBootstrapLocked(): Bgu4uSessionBootstrap {
        val creds = credentialProvider.getCredentials()
            ?: throw Bgu4uAuthException(
                message = "No saved credentials found. Please sign in again.",
                isInvalidCredentials = true,
            )
        val idNumber = credentialProvider.getGezerId()?.trim().orEmpty()
        if (idNumber.isEmpty()) {
            throw Bgu4uAuthException(
                message = "Please connect your ID number first.",
                isMissingId = true,
            )
        }

        cookieJar.clear()

        // Step 1: GET public login_desktop page to collect APEX form tokens + F5 cookies
        val loginUrl = "$normalizedPortalBase/apex/10g/r/f_login1004/login_desktop?p_lang="
        val loginPage = executeGetFollowingRedirects(loginUrl, referer = null)
        val tokens = Bgu4uParsers.parseApexFormTokens(loginPage.body)
            ?: throw IOException("Unable to read BGU4U login form")

        val orderedNames = listOf(
            "P0_PERSON",
            "P0_DEVICE",
            "P0_LANG",
            "P101_X1",
            "P101_X2",
            "P101_X3",
            "P101_PATH",
        )
        val pJson = Bgu4uParsers.buildApexSubmitJson(
            tokens = tokens,
            itemOverrides = mapOf(
                "P101_X1" to creds.username,
                "P101_X2" to creds.password,
                "P101_X3" to idNumber,
            ),
            orderedItemNames = orderedNames,
        )

        val acceptUrl = resolveApexActionUrl(loginPage.finalUrl, tokens.baseHref, tokens.formAction)
        val loginBody = FormBody.Builder()
            .add("p_flow_id", tokens.flowId)
            .add("p_flow_step_id", tokens.stepId)
            .add("p_instance", tokens.instance)
            .add("p_debug", "")
            .add("p_request", "P101_LOGIN")
            .add("p_reload_on_submit", tokens.reloadOnSubmit)
            .add("p_page_submission_id", tokens.submissionId)
            .add("p_json", pJson)
            .build()

        // Step 2: POST /apex/wwv_flow.accept
        val loginPost = executePost(
            url = acceptUrl,
            body = loginBody,
            referer = loginPage.finalUrl,
            xhr = tokens.reloadOnSubmit.equals("A", ignoreCase = true),
        )
        if (Bgu4uParsers.isF5WafBlockPage(loginPost.body)) {
            recordError("bgu4u/login", loginPost.statusCode, "waf_blocked", "F5 ASM rejected login POST")
            throw IOException("BGU4U login was rejected by firewall")
        }

        val redirectTarget = loginPost.location?.let { resolveUrl(loginPost.finalUrl, it) }
            ?: Bgu4uParsers.extractRedirectUrlFromJson(loginPost.body)?.let { resolveUrl(loginPost.finalUrl, it) }
            ?: run {
                val errMsg = Bgu4uParsers.extractLoginErrorMessage(loginPost.body)
                    ?: "BGU4U sign-in failed. Please verify your ID and password."
                throw Bgu4uAuthException(message = errMsg, isInvalidCredentials = true)
            }

        val homeResp = executeGetFollowingRedirects(redirectTarget, referer = loginPage.finalUrl)
        if (Bgu4uParsers.isSessionExpired(homeResp.body, homeResp.finalUrl)) {
            val errMsg = Bgu4uParsers.extractLoginErrorMessage(homeResp.body)
                ?: "BGU4U sign-in failed. Please verify your ID and password."
            throw Bgu4uAuthException(message = errMsg, isInvalidCredentials = true)
        }

        val sessionId = Bgu4uParsers.extractSessionIdFromUrl(homeResp.finalUrl)
            ?: Bgu4uParsers.parseApexFormTokens(homeResp.body)?.instance?.takeIf { it.isNotBlank() }
            ?: tokens.instance
        if (sessionId.isBlank()) {
            throw IOException("BGU4U login succeeded but session ID was missing")
        }

        // Step 3: Navigate directly to f_kiosk1009/home (no cs= required) and follow Page 22 link for p_key
        val kioskHomeUrl = "$normalizedPortalBase/apex/10g/r/f_kiosk1009/home?session=$sessionId"
        val kioskResp = executeGetFollowingRedirects(kioskHomeUrl, referer = homeResp.finalUrl)
        if (Bgu4uParsers.isSessionExpired(kioskResp.body, kioskResp.finalUrl)) {
            recordError("bgu4u/kiosk_home", kioskResp.statusCode, "session_expired", "f_kiosk1009/home returned session expired")
            throw Bgu4uAuthException("BGU4U academic portal session expired")
        }
        val sidebar = Bgu4uParsers.extractKioskSidebarLinks(kioskResp.body)
        val page22Href = sidebar.page22Href
            ?: throw IOException("Could not locate BGU4U grades link in academic portal")
        val page22Url = resolveApexHref(kioskResp.finalUrl, page22Href)
        val page16Url = sidebar.page16Href?.let { resolveApexHref(kioskResp.finalUrl, it) }

        val page22Resp = executeGetFollowingRedirects(page22Url, referer = kioskResp.finalUrl)
        if (Bgu4uParsers.isSessionExpired(page22Resp.body, page22Resp.finalUrl)) {
            recordError("bgu4u/page22_bootstrap", page22Resp.statusCode, "session_expired", "Page 22 bootstrap returned session expired")
            throw Bgu4uAuthException("BGU4U grades page session expired")
        }
        val pKey = Bgu4uParsers.extractPKey(page22Resp.body)
            ?: throw IOException("Could not extract BGU4U report key")
        val institutionCode = Bgu4uParsers.extractPage22Institution(page22Resp.body)

        // Optionally inspect Page 16 degrees if link is present (lightweight single GET)
        val degrees = if (page16Url != null) {
            runCatching {
                val p16Resp = executeGetFollowingRedirects(page16Url, referer = kioskResp.finalUrl)
                Bgu4uParsers.extractPage16Degrees(p16Resp.body)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        return Bgu4uSessionBootstrap(
            sessionId = sessionId,
            pKey = pKey,
            page22Url = page22Resp.finalUrl,
            page16Url = page16Url,
            degrees = degrees,
            institutionCode = institutionCode,
        )
    }

    private suspend fun downloadReportPdfBytes(
        url: String,
        endpointName: String,
    ): SessionCallResult<ByteArray> {
        // Step 1: GET GeneratePDF.php launcher form
        val launcherResp = executeGetFollowingRedirects(url, referer = null)
        if (Bgu4uParsers.isSessionExpired(launcherResp.body, launcherResp.finalUrl)) {
            return SessionCallResult.SessionExpired
        }
        val form = Bgu4uParsers.parseGeneratePdfForm(launcherResp.body)
            ?: throw IOException("Unexpected response from BGU4U report launcher")

        val rwUrl = resolveUrl(launcherResp.finalUrl, form.action)
        validateSameOrigin(expectedBase = normalizedReportsBase, candidateUrl = rwUrl)

        val formBuilder = FormBody.Builder()
        for ((k, v) in form.fields) {
            formBuilder.add(k, v)
        }

        // Step 2: POST /reports/rwservlet
        val req = Request.Builder()
            .url(rwUrl)
            .header("Origin", originOf(normalizedReportsBase))
            .header("Referer", launcherResp.finalUrl)
            .header("Accept", "application/pdf,*/*;q=0.8")
            .post(formBuilder.build())
            .build()

        httpClient.newCall(req).execute().use { response ->
            if (!response.isSuccessful) {
                val msg = "BGU4U report download failed (HTTP ${response.code})"
                recordError(endpointName, response.code, "http_${response.code}", msg)
                throw IOException(msg)
            }
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val contentType = response.header("Content-Type").orEmpty()
            if (!contentType.contains("pdf", ignoreCase = true) && !Bgu4uParsers.isValidPdfBytes(bytes)) {
                val text = bytes.toString(Charsets.UTF_8)
                if (Bgu4uParsers.isSessionExpired(text)) {
                    return SessionCallResult.SessionExpired
                }
                throw IOException("BGU4U report server did not return a PDF")
            }
            if (!Bgu4uParsers.isValidPdfBytes(bytes)) {
                throw IOException("BGU4U report PDF header validation failed")
            }
            return SessionCallResult.Value(bytes)
        }
    }

    private suspend fun executeGetFollowingRedirects(url: String, referer: String?): TextResponse {
        var currentUrl = url
        var currentRef = referer
        repeat(MAX_REDIRECTS) {
            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
            if (currentRef != null) {
                reqBuilder.header("Referer", currentRef)
            }
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val location = response.header("Location")
                if (response.code in 300..399 && !location.isNullOrBlank()) {
                    currentRef = currentUrl
                    currentUrl = resolveUrl(currentUrl, location)
                    return@repeat
                }
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = "BGU4U request failed (HTTP ${response.code})"
                    recordError("bgu4u/get", response.code, "http_${response.code}", msg)
                    throw IOException(msg)
                }
                return TextResponse(
                    finalUrl = currentUrl,
                    statusCode = response.code,
                    location = null,
                    body = body,
                )
            }
        }
        throw IOException("Too many redirects while loading BGU4U")
    }

    private suspend fun executePost(
        url: String,
        body: FormBody,
        referer: String?,
        xhr: Boolean,
    ): TextResponse {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Origin", originOf(url))
            .post(body)
        if (referer != null) reqBuilder.header("Referer", referer)
        if (xhr) {
            reqBuilder.header("X-Requested-With", "XMLHttpRequest")
            reqBuilder.header("Accept", "application/json, text/javascript, */*; q=0.01")
        } else {
            reqBuilder.header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        }
        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val location = response.header("Location")
            val text = response.body?.string().orEmpty()
            if (response.code !in 200..399) {
                val msg = "BGU4U POST failed (HTTP ${response.code})"
                recordError("bgu4u/post", response.code, "http_${response.code}", msg)
                throw IOException(msg)
            }
            return TextResponse(
                finalUrl = url,
                statusCode = response.code,
                location = location,
                body = text,
            )
        }
    }

    private fun resolveApexActionUrl(pageUrl: String, baseHref: String?, action: String): String {
        val pageUri = URI.create(pageUrl)
        if (!baseHref.isNullOrBlank()) {
            return pageUri.resolve(baseHref).resolve(action).toString()
        }
        if (action == "wwv_flow.accept" && pageUri.path.startsWith("/apex/")) {
            return pageUri.resolve("/apex/wwv_flow.accept").toString()
        }
        return pageUri.resolve(action).toString()
    }

    private fun resolveApexHref(baseUrl: String, href: String): String {
        val trimmed = href.trim()
        val normalized = if (trimmed.startsWith("10g/")) "/apex/$trimmed" else trimmed
        return URI.create(baseUrl).resolve(normalized).toString()
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        return URI.create(baseUrl).resolve(relativeOrAbsolute).toString()
    }

    private fun validateSameOrigin(expectedBase: String, candidateUrl: String) {
        val expected = expectedBase.toHttpUrlOrNull()
            ?: throw IOException("Invalid expected reports origin")
        val candidate = candidateUrl.toHttpUrlOrNull()
            ?: throw IOException("Invalid report form target URL")
        if (!candidate.scheme.equals(expected.scheme, ignoreCase = true) ||
            !candidate.host.equals(expected.host, ignoreCase = true) ||
            candidate.port != expected.port
        ) {
            throw IOException("Refusing cross-origin report form target")
        }
    }

    private fun originOf(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return normalizedPortalBase
        val defaultPort = if (parsed.scheme == "https") 443 else 80
        val portSuffix = if (parsed.port != defaultPort) ":${parsed.port}" else ""
        return "${parsed.scheme}://${parsed.host}$portSuffix"
    }

    private suspend fun recordError(endpoint: String, httpStatus: Int?, errorCode: String, message: String) {
        errorSink?.record(
            endpoint = endpoint,
            httpStatus = httpStatus,
            errorCode = errorCode,
            errorMessage = LogRedactor.redact(message),
            requestSummary = endpoint,
        )
    }

    private sealed interface SessionCallResult<out T> {
        data class Value<T>(val data: T) : SessionCallResult<T>
        data object SessionExpired : SessionCallResult<Nothing>
    }

    private data class TextResponse(
        val finalUrl: String,
        val statusCode: Int,
        val location: String?,
        val body: String,
    )

    companion object {
        const val DEFAULT_PORTAL_BASE_URL = "https://bgu4u22.bgu.ac.il"
        const val DEFAULT_REPORTS_BASE_URL = "https://reports4u22.bgu.ac.il"
        private const val REPORTS_SERVER = "aristo4stu419c"
        private const val REPORT_DISTRIBUTION = "SCRR016w"
        private const val MAX_REDIRECTS = 10
        private const val MIN_POPULATED_DISTRIBUTION_PDF_BYTES = 4096
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun createHttpClient(cookieJar: MoodleCookieJar): OkHttpClient {
            return OkHttpClient.Builder()
                .cookieJar(cookieJar)
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder()
                        .header("User-Agent", BROWSER_USER_AGENT)
                        .header("Accept-Language", "he-IL,he;q=0.9,en;q=0.8")
                        .build()
                    chain.proceed(req)
                }
                .build()
        }
    }
}
