package com.betterbgu.app.core.update

import com.betterbgu.app.core.download.ResumableDownloader
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal class InvalidUpdate : IOException()

/** Only release asset IDs are accepted. Never use the university network clients or a URL from the notes. */
internal class GitHubReleaseClient(
    private val base: String = "https://api.github.com/repos/$REPOSITORY/releases",
) {
    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            val url = chain.request().url
            if (url.isHttps && url.host != "api.github.com" && !url.host.endsWith(".githubusercontent.com")) {
                throw IOException("Unexpected download host")
            }
            chain.proceed(chain.request())
        }.build()

    // A synchronous call leaves OkHttp's dispatcher once headers arrive. Keep the call
    // cancellable until the response body has been consumed and its stream closed.
    @Volatile private var active: Call? = null

    fun cancel() = active?.cancel() ?: Unit

    private suspend fun <T> request(path: String, offset: Long = 0, consume: (Response) -> T): T {
        val request = Request.Builder().url(base + path)
            .header("Accept", if (path.startsWith("/assets/")) "application/octet-stream" else "application/vnd.github+json")
            .header("Accept-Encoding", "identity")
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()
        val call = client.newCall(request)
        active = call
        return try {
            currentCoroutineContext().ensureActive()
            call.execute().use(consume)
        } finally {
            active = null
        }
    }

    private suspend fun text(path: String, limit: Long): String = request(path) {
        if (it.code != 200) throw IOException("GitHub request failed")
        val source = it.body?.source() ?: throw IOException("Empty response")
        if (source.request(limit + 1)) throw IOException("Response too long")
        source.readUtf8()
    }

    suspend fun latest(installed: String) = AppUpdateRules.latest(text("?per_page=30", 4_000_000), installed)

    suspend fun checksum(release: Release): String {
        val line = text("/assets/${release.checksumAsset}", 1024).trim()
        val digest = line.take(64)
        if (!digest.matches(Regex("[a-fA-F0-9]{64}")) ||
            line.drop(64).trim() != "better-bgu-${release.tag}.apk"
        ) throw InvalidUpdate()
        return digest.lowercase()
    }

    suspend fun download(release: Release, part: File, progress: (Long) -> Unit) {
        val context = currentCoroutineContext()
        context.ensureActive()
        if (part.length() == release.size) return
        val offset = part.length().takeIf { it < release.size } ?: 0
        request("/assets/${release.asset}", offset) { response ->
            val start = when (response.code) {
                200 -> 0L // Server ignored Range. Truncate instead of appending.
                206 -> {
                    val range = ResumableDownloader.parseContentRange(response.header("Content-Range").orEmpty())
                    if (range == null || range.start != offset || range.total != release.size ||
                        range.end != release.size - 1
                    ) throw InvalidUpdate()
                    offset
                }
                404, 416 -> throw InvalidUpdate()
                else -> throw IOException("APK request failed")
            }
            val body = response.body ?: throw IOException("Missing APK")
            if (body.contentLength() >= 0 && body.contentLength() != release.size - start) throw InvalidUpdate()
            var written = start
            var reported = start
            body.byteStream().use { input ->
                part.outputStreamForRange(start).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        context.ensureActive()
                        if (count < 0) break
                        written += count
                        if (written > release.size) throw InvalidUpdate()
                        output.write(buffer, 0, count)
                        if (written - reported >= 256 * 1024 || written == release.size) {
                            progress(written)
                            reported = written
                        }
                    }
                }
            }
            if (written != release.size) throw IOException("Incomplete APK")
        }
    }

    private fun File.outputStreamForRange(start: Long) = java.io.FileOutputStream(this, start > 0)
}

internal fun matchesChecksum(file: File, expected: String): Boolean {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) } == expected
}
