package com.betterbgu.app.core.network.gezer

import com.betterbgu.app.core.network.MoodleCookieJar
import com.betterbgu.app.core.security.CredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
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
                    message = "Please enter your BGU ID or passport number.",
                    isMissingId = true,
                )
            }
            val creds = credentialProvider.getCredentials()
                ?: throw GezerAuthException(
                    message = "No saved BGU credentials found. Please sign in again.",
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

            val historicalHtml = executeAuthenticatedGet(
                url = "$normalizedBaseUrl/crslist.php?moresemesters=1&isheb=1",
                referer = "$normalizedBaseUrl/main.php",
            )
            val historicalSemesters = GezerExamsParsers.parseExamListPage(
                html = historicalHtml,
                baseSemesterOrder = recentSemesters.size,
            )
            recentSemesters + historicalSemesters
        }

    /**
     * Executes the verified 2-step PDF download (`tiflink.php` → `exam.php`) and streams the
     * validated PDF binary into [targetPartFile].
     */
    suspend fun downloadExamPdfToFile(
        scanInputName: String,
        scanInputValue: String,
        targetPartFile: File,
    ) = withContext(Dispatchers.IO) {
        if (scanInputName.isBlank()) {
            throw IOException("Missing Gezer scan token for this exam")
        }

        // Step 1: POST tiflink.php to resolve the exam.php form (retry once on expired PHPSESSID).
        val pdfForm = executeWithSessionRetry {
            val tiflinkFormBody = FormBody.Builder(GezerExamsParsers.WINDOWS_1255)
                .add(scanInputName, scanInputValue.ifBlank { "קובץ המחברת" })
                .add("isheb", "1")
                .build()
            val tiflinkRequest = Request.Builder()
                .url("$normalizedBaseUrl/tiflink.php")
                .header("Referer", "$normalizedBaseUrl/main.php")
                .post(tiflinkFormBody)
                .build()

            val html = executeHtmlRequest(httpClient, tiflinkRequest)
            when (val authState = GezerExamsParsers.inspectAuthState(html)) {
                GezerAuthPageState.SessionExpired -> null // signal retry
                is GezerAuthPageState.InvalidCredentials -> {
                    throw GezerAuthException(authState.message, isInvalidCredentials = true)
                }
                GezerAuthPageState.Authenticated -> {
                    GezerExamsParsers.parseTiflinkPdfForm(html)
                        ?: throw IOException("Could not find PDF download form on Gezer exam scan page")
                }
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
            .header("Referer", "$normalizedBaseUrl/tiflink.php")
            .post(examFormBody)
            .build()

        httpClient.newCall(examRequest).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Gezer exam PDF download failed (HTTP ${response.code})")
            }
            val contentType = response.header("Content-Type").orEmpty()
            val body = response.body ?: throw IOException("Empty PDF response from Gezer")
            if (contentType.contains("text/html", ignoreCase = true)) {
                val html = GezerExamsParsers.decodeGezerHtml(
                    bytes = body.bytes(),
                    contentTypeCharset = body.contentType()?.charset(),
                )
                val authState = GezerExamsParsers.inspectAuthState(html)
                if (authState is GezerAuthPageState.InvalidCredentials) {
                    throw GezerAuthException(authState.message, isInvalidCredentials = true)
                }
                throw IOException("Gezer returned an HTML page instead of an exam PDF")
            }
            if (contentType.isNotBlank() &&
                !contentType.contains("pdf", ignoreCase = true) &&
                !contentType.contains("octet-stream", ignoreCase = true)
            ) {
                throw IOException("Unexpected Gezer exam file type: $contentType")
            }

            body.byteStream().use { input ->
                val header = ByteArray(8192)
                val firstRead = input.read(header)
                if (firstRead < 5 || !GezerExamsParsers.isValidPdfHeader(header, firstRead)) {
                    throw IOException("Downloaded Gezer file is not a valid PDF document")
                }
                targetPartFile.parentFile?.mkdirs()
                FileOutputStream(targetPartFile).use { output ->
                    output.write(header, 0, firstRead)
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
            message = "Gezer session expired. Please verify your BGU ID and password.",
            isInvalidCredentials = false,
        )
    }

    private suspend fun resolveRequiredCredentials(): Triple<String, String, String> {
        val creds = credentialProvider.getCredentials()
            ?: throw GezerAuthException(
                message = "No saved BGU credentials found. Please sign in again.",
                isInvalidCredentials = true,
            )
        val idNumber = credentialProvider.getGezerId()?.trim().orEmpty()
        if (idNumber.isEmpty()) {
            throw GezerAuthException(
                message = "Enter your BGU ID / passport number to load Exam Grades.",
                isMissingId = true,
            )
        }
        return Triple(creds.username, creds.password, idNumber)
    }

    private fun postMainLoginLocked(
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
                    message = state.message.ifBlank { "Invalid BGU ID, username, or password" },
                    isInvalidCredentials = true,
                )
            }
            GezerAuthPageState.SessionExpired -> {
                throw GezerAuthException(
                    message = "Could not sign in to BGU Gezer. Please check your BGU ID and password.",
                    isInvalidCredentials = true,
                )
            }
        }
    }

    private fun executeHtmlRequest(
        client: OkHttpClient,
        request: Request,
    ): String {
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("BGU Gezer returned HTTP ${response.code}")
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
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            return path
        }
        return "$normalizedBaseUrl/${path.trimStart('/')}"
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
                .followSslRedirects(true)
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
