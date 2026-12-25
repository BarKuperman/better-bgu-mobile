package com.betterbgu.app.core.network.gezer

import com.betterbgu.app.core.network.ApiErrorSink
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
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class GezerAuthException(
    override val message: String,
    val isInvalidCredentials: Boolean = false,
    val isMissingId: Boolean = false,
) : IOException(message)

/**
 * Isolated OkHttp client for BGU's Gezer / Meser exam portal (`https://gezer1.bgu.ac.il/meser/`).
 *
 * Uses its own [MoodleCookieJar] (`PHPSESSID`), `windows-1255` form encoding & HTML decoding,
 * and never touches Moodle's session cookies, Akamai WAF circuit breaker, or Moodle credentials.
 */
class GezerClient(
    private val httpClient: OkHttpClient,
    private val cookieJar: MoodleCookieJar,
    private val credentialProvider: CredentialProvider,
    val baseUrl: String = DEFAULT_BASE_URL,
    private val errorSink: ApiErrorSink? = null,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val authMutex = Mutex()

    /**
     * Verifies [candidateId] against Gezer (`POST /meser/main.php`) using an isolated temporary
     * cookie jar so a wrong ID never disturbs an existing valid Gezer session.
     * On success, commits the verified session cookies and returns parsed recent semesters.
     */
    suspend fun verifyIdAndFetchRecent(candidateId: String): List<ParsedGezerSemester> =
        withContext(Dispatchers.IO) {
            val trimmedId = candidateId.trim()
            if (trimmedId.isEmpty()) {
                throw GezerAuthException(
                    message = "Please enter your ID or passport number.",
                    isMissingId = true,
                )
            }
            val creds = credentialProvider.getCredentials()
                ?: throw GezerAuthException(
                    message = "No saved credentials found. Please sign in again.",
                    isInvalidCredentials = true,
                )

            authMutex.withLock {
                val tempJar = MoodleCookieJar()
                val isolatedClient = httpClient.newBuilder()
                    .cookieJar(tempJar)
                    .build()
                val html = postMainLoginLocked(
                    client = isolatedClient,
                    username = creds.username,
                    password = creds.password,
                    idNumber = trimmedId,
                )
                cookieJar.replaceAllFrom(tempJar)
                GezerExamsParsers.parseExamListPage(html = html, baseSemesterOrder = 0)
            }
        }

    /**
     * Fetches all historical semesters (`GET /meser/crslist.php?moresemesters=1&isheb=1`)
     * reusing the active authenticated `PHPSESSID` session (silently re-logging in once if expired).
     */
    suspend fun fetchHistoricalExams(baseSemesterOrder: Int): List<ParsedGezerSemester> =
        withContext(Dispatchers.IO) {
            val historicalHtml = executeAuthenticatedGet(
                url = "$normalizedBaseUrl/crslist.php?moresemesters=1&isheb=1",
                referer = "$normalizedBaseUrl/main.php",
            )
            GezerExamsParsers.parseExamListPage(
                html = historicalHtml,
                baseSemesterOrder = baseSemesterOrder,
            )
        }

    /**
     * Fetches current & previous semesters (`POST /meser/main.php`) and optionally all
     * historical semesters (`GET /meser/crslist.php?moresemesters=1&isheb=1`).
     */
    suspend fun fetchAllExams(includeHistory: Boolean = true): List<ParsedGezerSemester> =
        withContext(Dispatchers.IO) {
            val recentHtml = loginAndFetchMainHtml()
            val recentSemesters = GezerExamsParsers.parseExamListPage(
                html = recentHtml,
                baseSemesterOrder = 0,
            )
            if (!includeHistory) {
                return@withContext recentSemesters
            }

            val historicalSemesters = fetchHistoricalExams(baseSemesterOrder = recentSemesters.size)
            recentSemesters + historicalSemesters
        }

    /**
     * Executes the verified 2-step PDF download (`tiflink.php` → `exam.php`) and streams the
     * validated PDF binary into [targetPartFile], stripping BGU PHP's leading whitespace
     * (`0x20 0x0D 0x0A`) before `%PDF-` so strict PDF viewers open the file cleanly.
     */
    suspend fun downloadExamPdfToFile(
        scanInputName: String,
        scanInputValue: String,
        targetPartFile: File,
    ) = withContext(Dispatchers.IO) {
        if (scanInputName.isBlank()) {
            throw IOException("Missing Gezer scan token for this exam")
        }
        if (!cookieJar.hasCookie("PHPSESSID")) {
            loginAndFetchMainHtml()
        }

        val origin = originHeader()
        executeWithSessionRetry {
            // Step 1: POST tiflink.php to resolve the exam.php confirmation form.
            val tiflinkFormBody = FormBody.Builder(GezerExamsParsers.WINDOWS_1255)
                .add(scanInputName, scanInputValue.ifBlank { "קובץ המחברת" })
                .add("isheb", "1")
                .build()
            val tiflinkRequest = Request.Builder()
                .url("$normalizedBaseUrl/tiflink.php")
                .header("Origin", origin)
                .header("Referer", "$normalizedBaseUrl/main.php")
                .post(tiflinkFormBody)
                .build()

            val tiflinkHtml = executeHtmlRequest(httpClient, tiflinkRequest)
            val pdfForm = when (val authState = GezerExamsParsers.inspectAuthState(tiflinkHtml)) {
                GezerAuthPageState.SessionExpired -> return@executeWithSessionRetry null
                is GezerAuthPageState.InvalidCredentials -> {
                    throw GezerAuthException(authState.message, isInvalidCredentials = true)
                }
                GezerAuthPageState.Authenticated -> {
                    GezerExamsParsers.parseTiflinkPdfForm(tiflinkHtml)
                        ?: return@executeWithSessionRetry null
                }
            }

            // Step 2: POST exam.php to stream the raw PDF binary.
            val examUrl = resolveRelativeUrl(pdfForm.actionPath)
            val examFormBody = FormBody.Builder(GezerExamsParsers.WINDOWS_1255)
                .add(pdfForm.submitName, pdfForm.submitValue)
                .add("expars", pdfForm.expars)
                .build()
            val examRequest = Request.Builder()
                .url(examUrl)
                .header("Origin", origin)
                .header("Referer", "$normalizedBaseUrl/tiflink.php")
                .post(examFormBody)
                .build()

            httpClient.newCall(examRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    val errMsg = "Gezer exam PDF download failed (HTTP ${response.code})"
                    errorSink?.record(
                        endpoint = "gezer/exam.php",
                        httpStatus = response.code,
                        errorCode = "http_${response.code}",
                        errorMessage = errMsg,
                        requestSummary = "pdf download",
                    )
                    throw IOException(errMsg)
                }
                val contentType = response.header("Content-Type").orEmpty()
                val body = response.body ?: throw IOException("Empty PDF response from Gezer")
                if (contentType.contains("text/html", ignoreCase = true)) {
                    val html = GezerExamsParsers.decodeGezerHtml(
                        bytes = body.bytes(),
                        contentTypeCharset = body.contentType()?.charset(),
                    )
                    return@executeWithSessionRetry when (val authState = GezerExamsParsers.inspectAuthState(html)) {
                        GezerAuthPageState.SessionExpired -> null
                        is GezerAuthPageState.InvalidCredentials -> {
                            throw GezerAuthException(authState.message, isInvalidCredentials = true)
                        }
                        GezerAuthPageState.Authenticated -> {
                            throw IOException("Gezer returned an HTML page instead of an exam PDF")
                        }
                    }
                }
                if (contentType.isNotBlank() &&
                    !contentType.contains("pdf", ignoreCase = true) &&
                    !contentType.contains("octet-stream", ignoreCase = true)
                ) {
                    throw IOException("Unexpected Gezer exam file type: $contentType")
                }

                body.byteStream().use { input ->
                    // Read in a loop up to 1024 bytes so chunked HTTP responses never fail
                    // on a short first read, and so BGU's leading `20 0D 0A` before `%PDF-`
                    // is reliably detected and stripped.
                    val probe = ByteArray(1024)
                    var probeRead = 0
                    while (probeRead < probe.size) {
                        val n = input.read(probe, probeRead, probe.size - probeRead)
                        if (n <= 0) break
                        probeRead += n
                        if (probeRead >= 32 && GezerExamsParsers.findPdfHeaderOffset(probe, probeRead) >= 0) {
                            break
                        }
                    }

                    val pdfOffset = GezerExamsParsers.findPdfHeaderOffset(probe, probeRead)
                    if (pdfOffset < 0) {
                        if (probeRead == 0) {
                            return@executeWithSessionRetry null
                        }
                        throw IOException("Downloaded Gezer file is not a valid PDF document")
                    }

                    targetPartFile.parentFile?.mkdirs()
                    FileOutputStream(targetPartFile).use { output ->
                        output.write(probe, pdfOffset, probeRead - pdfOffset)
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
            }
            Unit
        }
    }

    fun clearSession() {
        cookieJar.clear()
    }

    private suspend fun loginAndFetchMainHtml(): String {
        val (username, password, idNumber) = resolveRequiredCredentials()
        return authMutex.withLock {
            postMainLoginLocked(
                client = httpClient,
                username = username,
                password = password,
                idNumber = idNumber,
            )
        }
    }

    private suspend fun executeAuthenticatedGet(
        url: String,
        referer: String,
    ): String {
        if (!cookieJar.hasCookie("PHPSESSID")) {
            loginAndFetchMainHtml()
        }
        return executeWithSessionRetry {
            val request = Request.Builder()
                .url(url)
                .header("Referer", referer)
                .get()
                .build()
            val html = executeHtmlRequest(httpClient, request)
            when (val authState = GezerExamsParsers.inspectAuthState(html)) {
                GezerAuthPageState.SessionExpired -> null
                is GezerAuthPageState.InvalidCredentials -> {
                    throw GezerAuthException(authState.message, isInvalidCredentials = true)
                }
                GezerAuthPageState.Authenticated -> html
            }
        }
    }

    private suspend fun <T> executeWithSessionRetry(
        block: suspend () -> T?,
    ): T {
        val first = block()
        if (first != null) return first

        // Single-flight silent re-login (max 1 retry)
        loginAndFetchMainHtml()

        return block() ?: throw GezerAuthException(
            message = "Gezer session expired. Please verify your ID and password.",
            isInvalidCredentials = false,
        )
    }

    private suspend fun resolveRequiredCredentials(): Triple<String, String, String> {
        val creds = credentialProvider.getCredentials()
            ?: throw GezerAuthException(
                message = "No saved credentials found. Please sign in again.",
                isInvalidCredentials = true,
            )
        val idNumber = credentialProvider.getGezerId()?.trim().orEmpty()
        if (idNumber.isEmpty()) {
            throw GezerAuthException(
                message = "Enter your ID or passport number to load exam grades.",
                isMissingId = true,
            )
        }
        return Triple(creds.username, creds.password, idNumber)
    }

    private suspend fun postMainLoginLocked(
        client: OkHttpClient,
        username: String,
        password: String,
        idNumber: String,
    ): String {
        val formBody = FormBody.Builder(GezerExamsParsers.WINDOWS_1255)
            .add("username", username)
            .add("pass", password)
            .add("id", idNumber)
            .add("ok", SUBMIT_OK_HEBREW)
            .add("isheb", "1")
            .build()

        val request = Request.Builder()
            .url("$normalizedBaseUrl/main.php")
            .header("Referer", "$normalizedBaseUrl/main.php")
            .post(formBody)
            .build()

        val html = executeHtmlRequest(client, request)
        when (val state = GezerExamsParsers.inspectAuthState(html)) {
            GezerAuthPageState.Authenticated -> return html
            is GezerAuthPageState.InvalidCredentials -> {
                throw GezerAuthException(
                    message = state.message.ifBlank { "Invalid ID, username, or password" },
                    isInvalidCredentials = true,
                )
            }
            GezerAuthPageState.SessionExpired -> {
                throw GezerAuthException(
                    message = "Could not sign in to BGU Gezer. Please check your ID and password.",
                    isInvalidCredentials = true,
                )
            }
        }
    }

    private suspend fun executeHtmlRequest(
        client: OkHttpClient,
        request: Request,
    ): String {
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errMsg = "BGU Gezer returned HTTP ${response.code}"
                errorSink?.record(
                    endpoint = "gezer/${request.url.encodedPath.substringAfterLast('/')}",
                    httpStatus = response.code,
                    errorCode = "http_${response.code}",
                    errorMessage = errMsg,
                    requestSummary = request.method,
                )
                throw IOException(errMsg)
            }
            val body = response.body ?: return@use ""
            val bytes = body.bytes()
            GezerExamsParsers.decodeGezerHtml(
                bytes = bytes,
                contentTypeCharset = body.contentType()?.charset(),
            )
        }
    }

    private fun resolveRelativeUrl(path: String): String {
        val base = "$normalizedBaseUrl/".toHttpUrlOrNull()
            ?: throw IOException("Invalid Gezer base URL configuration")
        val trimmed = path.trim()
        val resolved = base.resolve(trimmed)
            ?: throw IOException("Invalid Gezer form action URL")
        val isSameOrigin = resolved.username.isEmpty() &&
            resolved.password.isEmpty() &&
            resolved.scheme.equals(base.scheme, ignoreCase = true) &&
            resolved.host.equals(base.host, ignoreCase = true) &&
            resolved.port == base.port
        if (!isSameOrigin) {
            throw IOException("Refusing to submit Gezer form to untrusted origin")
        }
        return resolved.toString()
    }

    private fun originHeader(): String {
        val url = normalizedBaseUrl.toHttpUrlOrNull() ?: return "https://gezer1.bgu.ac.il"
        val isDefaultPort = (url.scheme == "https" && url.port == 443) || (url.scheme == "http" && url.port == 80)
        return if (isDefaultPort) {
            "${url.scheme}://${url.host}"
        } else {
            "${url.scheme}://${url.host}:${url.port}"
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://gezer1.bgu.ac.il/meser"
        private const val SUBMIT_OK_HEBREW = "המשך"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun createHttpClient(cookieJar: MoodleCookieJar): OkHttpClient {
            return OkHttpClient.Builder()
                .cookieJar(cookieJar)
                .followRedirects(true)
                .followSslRedirects(false)
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .header("Accept-Language", "he-IL,he;q=0.9,en-US;q=0.8,en;q=0.7")
                        .build()
                    chain.proceed(request)
                }
                .build()
        }
    }
}
