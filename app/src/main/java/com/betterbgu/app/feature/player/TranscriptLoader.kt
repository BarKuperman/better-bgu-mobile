package com.betterbgu.app.feature.player

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Loads raw WebVTT caption text lazily for the in-player searchable transcript.
 *
 * - Reads local `file://` sidecar `.vtt` files directly (works 100% offline).
 * - Uses the authenticated [moodleHttpClient] strictly for same-origin Moodle URLs
 *   (`isSameMoodleOrigin`), routing any non-Moodle URLs through the cookie-less
 *   [externalHttpClient] so Moodle session cookies never leak to third-party hosts.
 */
internal class TranscriptLoader(
    private val moodleHttpClient: OkHttpClient,
    private val externalHttpClient: OkHttpClient,
    private val isSameMoodleOrigin: (String) -> Boolean,
) {
    suspend fun loadRawWebVtt(uri: Uri): String = withContext(Dispatchers.IO) {
        when (uri.scheme?.lowercase()) {
            "file" -> {
                val path = uri.path ?: throw IOException("Missing local subtitle path")
                val file = File(path)
                if (!file.isFile) throw IOException("Offline subtitle file is missing")
                if (file.length() > MAX_TRANSCRIPT_BYTES) {
                    throw IOException("Subtitle file is too large to display")
                }
                file.readText(Charsets.UTF_8)
            }

            "http", "https" -> {
                val url = uri.toString()
                val client = if (isSameMoodleOrigin(url)) moodleHttpClient else externalHttpClient
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} loading captions")
                    }
                    val source = response.body?.source() ?: throw IOException("Empty caption response")
                    if (source.request(MAX_TRANSCRIPT_BYTES + 1L)) {
                        throw IOException("Subtitle file is too large to display")
                    }
                    source.readUtf8()
                }
            }

            else -> throw IOException("Unsupported subtitle URI scheme")
        }
    }

    companion object {
        private const val MAX_TRANSCRIPT_BYTES = 2L * 1024L * 1024L
    }
}
