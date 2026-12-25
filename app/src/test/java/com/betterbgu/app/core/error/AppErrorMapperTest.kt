package com.betterbgu.app.core.error

import com.betterbgu.app.core.download.IncompleteDownloadException
import com.betterbgu.app.core.download.InvalidVideoPayloadException
import com.betterbgu.app.core.network.AuthenticationException
import com.betterbgu.app.core.network.IncompleteDeadlineResponse
import com.betterbgu.app.core.network.MoodleRestException
import com.betterbgu.app.core.network.gezer.GezerAuthException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class AppErrorMapperTest {

    @Test
    fun `maps offline and timeout transport errors with cache-aware tone`() {
        val wrappedOffline = MoodleRestException(
            endpoint = "core_course_get_contents",
            httpStatus = null,
            errorCode = "network_error",
            message = "Unable to resolve host \"moodle.bgu.ac.il\": No address associated with hostname",
            cause = UnknownHostException("Unable to resolve host \"moodle.bgu.ac.il\""),
        )
        val cachedErr = AppErrorMapper.from(wrappedOffline, fallback = "Failed", hasCachedData = true)
        assertEquals(AppErrorKind.OFFLINE, cachedErr.kind)
        assertEquals(AppErrorTone.WARNING, cachedErr.tone)
        assertTrue(cachedErr.message.contains("cached data"))
        assertFalse(cachedErr.message.contains("moodle.bgu.ac.il"))

        val emptyErr = AppErrorMapper.from(wrappedOffline, fallback = "Failed", hasCachedData = false)
        assertEquals(AppErrorKind.OFFLINE, emptyErr.kind)
        assertEquals(AppErrorTone.ERROR, emptyErr.tone)

        val timeoutErr = AppErrorMapper.from(
            SocketTimeoutException("Read timed out"),
            fallback = "Failed",
            source = ErrorSource.GEZER,
            hasCachedData = true,
        )
        assertEquals(AppErrorKind.TIMEOUT, timeoutErr.kind)
        assertEquals(AppErrorTone.WARNING, timeoutErr.tone)
        assertTrue(timeoutErr.message.contains("BGU Gezer"))
    }

    @Test
    fun `maps Akamai WAF and HTTP 5xx without leaking internal function names`() {
        val wafErr = MoodleRestException(
            endpoint = "mod_assign_get_assignments",
            httpStatus = 403,
            errorCode = "http_403",
            message = "mod_assign_get_assignments temporarily blocked by Moodle/Akamai rate limit (HTTP 403).",
            isWafOrRateLimit = true,
        )
        val mappedWaf = AppErrorMapper.from(wafErr, fallback = "Failed", hasCachedData = true)
        assertEquals(AppErrorKind.RATE_LIMITED, mappedWaf.kind)
        assertEquals(AppErrorTone.WARNING, mappedWaf.tone)
        assertFalse(mappedWaf.message.contains("mod_assign"))
        assertFalse(mappedWaf.message.contains("Akamai"))

        val serverErr = MoodleRestException(
            endpoint = "gradereport_user_get_grade_items",
            httpStatus = 503,
            errorCode = "http_503",
            message = "gradereport_user_get_grade_items returned HTTP 503",
        )
        val mappedServer = AppErrorMapper.from(serverErr, fallback = "Failed")
        assertEquals(AppErrorKind.SERVER_ERROR, mappedServer.kind)
        assertTrue(mappedServer.message.contains("HTTP 503"))
        assertFalse(mappedServer.message.contains("gradereport"))
    }

    @Test
    fun `maps TLS, serialization, incomplete deadlines, downloads, and storage errors`() {
        val ssl = AppErrorMapper.from(SSLHandshakeException("Chain validation failed"), fallback = "Failed")
        assertEquals(AppErrorKind.TLS_ERROR, ssl.kind)
        assertFalse(ssl.message.contains("Chain validation"))

        val jsonErr = AppErrorMapper.from(SerializationException("Unexpected JSON token at offset 0"), fallback = "Failed")
        assertEquals(AppErrorKind.SERVER_ERROR, jsonErr.kind)
        assertFalse(jsonErr.message.contains("JSON token"))

        val incomplete = AppErrorMapper.from(IncompleteDeadlineResponse("missing_course"), fallback = "Failed")
        assertEquals(AppErrorKind.INCOMPLETE_DATA, incomplete.kind)
        assertEquals(AppErrorTone.WARNING, incomplete.tone)

        val hls = AppErrorMapper.from(
            InvalidVideoPayloadException("This lecture is streaming-only (HLS)."),
            fallback = "Download failed",
            source = ErrorSource.DOWNLOAD,
        )
        assertEquals(AppErrorKind.MEDIA_UNSUPPORTED, hls.kind)
        assertFalse(hls.isRetryable)

        val interrupted = AppErrorMapper.from(
            IncompleteDownloadException("Incomplete download: received 10 of 100 bytes", 10, 100),
            fallback = "Download failed",
            source = ErrorSource.DOWNLOAD,
        )
        assertEquals(AppErrorKind.DOWNLOAD_INTERRUPTED, interrupted.kind)
        assertTrue(interrupted.isRetryable)

        val storage = AppErrorMapper.from(SecurityException("Permission denied"), fallback = "Save failed")
        assertEquals(AppErrorKind.STORAGE_ERROR, storage.kind)
        assertFalse(storage.isRetryable)
    }

    @Test
    fun `replaces BGU ID terminology, strips raw URLs, and guards null or blank messages`() {
        val gezerAuth = GezerAuthException(
            message = "Gezer session expired. Please verify your BGU ID and password.",
            isInvalidCredentials = false,
        )
        val mappedGezer = AppErrorMapper.from(gezerAuth, fallback = "Failed", source = ErrorSource.GEZER)
        assertEquals(AppErrorKind.AUTH_EXPIRED, mappedGezer.kind)
        assertTrue(mappedGezer.needsCredentialUpdate)
        assertFalse(mappedGezer.message.contains("BGU ID"))
        assertTrue(mappedGezer.message.contains("ID"))

        val hebrewGezer = GezerAuthException(
            message = "פרטי הזיהוי שגויים",
            isInvalidCredentials = true,
        )
        val mappedHebrew = AppErrorMapper.from(hebrewGezer, fallback = "Failed", source = ErrorSource.GEZER)
        assertEquals("פרטי הזיהוי שגויים", mappedHebrew.message)
        assertEquals(AppErrorKind.INVALID_CREDENTIALS, mappedHebrew.kind)

        val rawUrlErr = IOException("Download failed for https://moodle.bgu.ac.il/pluginfile.php?token=secret123")
        val mappedUrl = AppErrorMapper.from(rawUrlErr, fallback = "Download failed", source = ErrorSource.DOWNLOAD)
        assertEquals("Download failed", mappedUrl.message)
        assertFalse(mappedUrl.message.contains("https://"))

        val nullMsg = AppErrorMapper.message(IOException(), fallback = "Export failed")
        assertEquals("Export failed", nullMsg)
        assertFalse(nullMsg.contains("null"))

        val blankMsg = AppErrorMapper.message(AuthenticationException("   ", isInvalidCredentials = true), fallback = "Sign in failed")
        assertEquals("Invalid BGU username or password.", blankMsg)

        val internalCases = listOf(
            "Moodle REST error while downloading file",
            "Missing course module ID for assignment HTML fallback",
            "Mobile REST client unavailable",
            "Failed to fetch quizzes from Moodle Mobile API",
            "Failed to create Downloads entry",
            "Received more bytes (500) than advertised (400)",
            "Failed to rename video.mp4.part to video.mp4",
            "Unexpected Gezer exam file type: text/plain",
            "Failed to fetch course videos page 2 (HTTP 400)",
        )
        for (raw in internalCases) {
            assertEquals(
                "Expected fallback for internal message: $raw",
                "Could not complete request.",
                AppErrorMapper.message(IOException(raw), fallback = "Could not complete request."),
            )
        }
    }

    @Test
    fun `runCatchingCancellable rethrows CancellationException and captures normal exceptions`() {
        var rethrown = false
        try {
            runCatchingCancellable { throw CancellationException("cancelled") }
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue("CancellationException must be rethrown", rethrown)

        val failure = runCatchingCancellable<Int> { throw IOException("boom") }
        assertTrue(failure.isFailure)
        assertEquals("boom", failure.exceptionOrNull()?.message)
    }
}
