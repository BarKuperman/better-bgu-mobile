package com.betterbgu.app.core.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

data class DownloadOutcome(
    val finalFile: File,
    val bytesDownloaded: Long,
    val totalBytes: Long,
)

data class ParsedContentRange(
    val start: Long,
    val end: Long,
    val total: Long?,
) {
    val length: Long get() = end - start + 1L
}

/**
 * Thrown when the server returns a non-video payload (such as an HLS `.m3u8` playlist or an HTML
 * login/WAF/error page) instead of a downloadable MP4 file.
 */
class InvalidVideoPayloadException(message: String) : IOException(message)

/**
 * Thrown when a response ends before the complete file is verified (e.g., server returned a
 * limited valid byte range or closed early). Any valid bytes already written remain in `.part`
 * so the download can resume cleanly without ever being marked completed.
 */
class IncompleteDownloadException(
    message: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
) : IOException(message)

/**
 * Pure Kotlin + OkHttp HTTP Range resumable MP4 download engine.
 *
 * Guarantees:
 * - Rejects HLS playlists (`.m3u8` URLs, `mpegurl` Content-Type, or `#EXTM3U` body) and HTML/XML
 *   error pages before modifying or finalizing files.
 * - Strictly validates `206 Partial Content` `Content-Range` start, end, total, and received bytes.
 * - Keeps valid partial downloads resumable in `.part` when a server sends a limited range or
 *   closes early, and NEVER renames an incomplete file to `.mp4`.
 */
class ResumableDownloader(
    private val httpClient: OkHttpClient,
    private val progressIntervalMs: Long = 200L,
) {
    suspend fun download(
        url: String,
        partFile: File,
        finalFile: File,
        deletePartOnCancel: Boolean = false,
        onProgress: suspend (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        if (isHlsPlaylistUrl(url)) {
            throw InvalidVideoPayloadException(
                "This lecture is streaming-only (HLS). Offline download is not supported yet.",
            )
        }

        partFile.parentFile?.mkdirs()
        finalFile.parentFile?.mkdirs()

        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        var attemptFromZeroAfter416 = false
        var outcome: DownloadOutcome? = null

        while (outcome == null) {
            currentCoroutineContext().ensureActive()

            val requestBuilder = Request.Builder().url(url).get()
            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }
            val call = httpClient.newCall(requestBuilder.build())

            try {
                call.execute().use { response ->
                    val code = response.code

                    if (code == 416 && existingBytes > 0L && !attemptFromZeroAfter416) {
                        val contentRange = response.header("Content-Range")
                        val serverTotal = contentRange?.let { parseTotalOnlyContentRange(it) }
                        if (serverTotal != null && serverTotal > 0L && serverTotal == existingBytes) {
                            validateExistingFilePayload(partFile)
                            onProgress(existingBytes, serverTotal)
                            atomicMove(partFile, finalFile)
                            outcome = DownloadOutcome(
                                finalFile = finalFile,
                                bytesDownloaded = existingBytes,
                                totalBytes = serverTotal,
                            )
                            return@use
                        }
                        // Local .part is stale or larger than server file: restart cleanly from 0
                        partFile.delete()
                        existingBytes = 0L
                        attemptFromZeroAfter416 = true
                        return@use
                    }

                    if (code != 200 && code != 206) {
                        throw IOException("Download failed with HTTP $code for $url")
                    }

                    detectInvalidContentTypeReason(response.header("Content-Type"))?.let { reason ->
                        throw InvalidVideoPayloadException(reason)
                    }

                    val body = response.body ?: throw IOException("Empty response body for $url")
                    val contentLength = body.contentLength()

                    val appendMode: Boolean
                    val startOffset: Long
                    val expectedTotal: Long
                    val expectedResponseBytes: Long

                    if (code == 206) {
                        val rangeHeader = response.header("Content-Range")
                            ?: throw IOException("Server returned HTTP 206 without a Content-Range header")
                        val range = parseContentRange(rangeHeader)
                            ?: throw IOException("Malformed Content-Range header: $rangeHeader")
                        if (range.start != existingBytes) {
                            throw IOException(
                                "Unexpected Content-Range start ${range.start} (expected $existingBytes)",
                            )
                        }
                        if (range.total != null && range.end >= range.total) {
                            throw IOException("Invalid Content-Range bounds: $rangeHeader")
                        }
                        if (contentLength >= 0L && contentLength != range.length) {
                            throw IOException(
                                "Content-Length ($contentLength) does not match Content-Range length (${range.length})",
                            )
                        }
                        appendMode = existingBytes > 0L
                        startOffset = range.start
                        expectedTotal = range.total ?: -1L
                        expectedResponseBytes = range.length
                    } else {
                        if (contentLength == 0L) {
                            throw IOException("Server returned an empty video response")
                        }
                        appendMode = false
                        startOffset = 0L
                        expectedTotal = contentLength
                        expectedResponseBytes = contentLength
                    }

                    var written = startOffset
                    var receivedThisResponse = 0L
                    var lastReportTime = 0L

                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        // Read the first chunk before opening FileOutputStream so an HTTP 200 HTML/M3U8
                        // error never overwrites a valid pre-existing .part file or leaves junk behind.
                        currentCoroutineContext().ensureActive()
                        val firstRead = input.read(buffer)
                        if (firstRead == -1) {
                            if (startOffset == 0L) {
                                throw IOException("Server returned an empty video response")
                            }
                            throw IncompleteDownloadException(
                                message = "Server returned an empty partial response at offset $startOffset",
                                bytesDownloaded = written,
                                totalBytes = expectedTotal,
                            )
                        }

                        if (startOffset == 0L) {
                            detectInvalidPayloadReason(buffer, firstRead)?.let { reason ->
                                throw InvalidVideoPayloadException(reason)
                            }
                        }

                        onProgress(written, expectedTotal)

                        FileOutputStream(partFile, appendMode).use { output ->
                            output.write(buffer, 0, firstRead)
                            receivedThisResponse += firstRead
                            written += firstRead
                            if (expectedResponseBytes > 0L && receivedThisResponse > expectedResponseBytes) {
                                throw IOException(
                                    "Received more bytes ($receivedThisResponse) than advertised ($expectedResponseBytes)",
                                )
                            }

                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                receivedThisResponse += read
                                written += read
                                if (expectedResponseBytes > 0L && receivedThisResponse > expectedResponseBytes) {
                                    throw IOException(
                                        "Received more bytes ($receivedThisResponse) than advertised ($expectedResponseBytes)",
                                    )
                                }

                                val now = System.currentTimeMillis()
                                if (now - lastReportTime >= progressIntervalMs) {
                                    lastReportTime = now
                                    onProgress(written, expectedTotal)
                                }
                            }
                            output.flush()
                        }
                    }

                    // Validate completeness before ever renaming .part -> .mp4
                    if (expectedResponseBytes > 0L && receivedThisResponse != expectedResponseBytes) {
                        onProgress(written, expectedTotal)
                        throw IncompleteDownloadException(
                            message = "Incomplete download: received $receivedThisResponse of $expectedResponseBytes bytes",
                            bytesDownloaded = written,
                            totalBytes = expectedTotal,
                        )
                    }

                    if (code == 206) {
                        if (expectedTotal <= 0L) {
                            onProgress(written, -1L)
                            throw IncompleteDownloadException(
                                message = "Incomplete partial download: server did not advertise total file size",
                                bytesDownloaded = written,
                                totalBytes = -1L,
                            )
                        }
                        if (written < expectedTotal) {
                            onProgress(written, expectedTotal)
                            throw IncompleteDownloadException(
                                message = "Partial download incomplete: $written of $expectedTotal bytes received",
                                bytesDownloaded = written,
                                totalBytes = expectedTotal,
                            )
                        }
                        if (written > expectedTotal) {
                            throw IOException(
                                "Downloaded bytes ($written) exceed advertised total ($expectedTotal)",
                            )
                        }
                    } else if (expectedTotal > 0L && written != expectedTotal) {
                        onProgress(written, expectedTotal)
                        throw IncompleteDownloadException(
                            message = "Incomplete download: received $written of $expectedTotal bytes",
                            bytesDownloaded = written,
                            totalBytes = expectedTotal,
                        )
                    }

                    if (!partFile.exists() || partFile.length() != written || written <= 0L) {
                        throw IOException("Downloaded file verification failed on disk")
                    }

                    val finalTotal = if (expectedTotal > 0L) expectedTotal else written
                    onProgress(written, finalTotal)
                    atomicMove(partFile, finalFile)
                    outcome = DownloadOutcome(
                        finalFile = finalFile,
                        bytesDownloaded = written,
                        totalBytes = finalTotal,
                    )
                }
            } catch (ce: CancellationException) {
                call.cancel()
                if (deletePartOnCancel) {
                    cleanupFiles(partFile)
                }
                throw ce
            }
        }
        outcome ?: throw IOException("Download did not complete for $url")
    }

    fun cleanupFiles(vararg files: File) {
        files.forEach { file ->
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private fun validateExistingFilePayload(partFile: File) {
        if (!partFile.exists() || !partFile.isFile) return
        val probe = ByteArray(SNIFF_BYTES)
        val read = partFile.inputStream().use { it.read(probe) }
        if (read > 0) {
            detectInvalidPayloadReason(probe, read)?.let { reason ->
                partFile.delete()
                throw InvalidVideoPayloadException(reason)
            }
        }
    }

    private fun atomicMove(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            try {
                Files.move(
                    source.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                if (target.exists()) target.delete()
                if (!source.renameTo(target)) {
                    throw IOException("Failed to rename ${source.name} to ${target.name}")
                }
            }
        }
    }

    companion object {
        private const val BUFFER_SIZE = 32 * 1024
        private const val SNIFF_BYTES = 512

        private val fullContentRangeRegex =
            Regex("""^\s*bytes\s+(\d+)-(\d+)/(\d+|\*)\s*$""", RegexOption.IGNORE_CASE)
        private val totalOnlyContentRangeRegex =
            Regex("""^\s*bytes\s+(?:\d+-\d+|\*)/(\d+)\s*$""", RegexOption.IGNORE_CASE)

        fun isHlsPlaylistUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return false
            val withoutFragment = trimmed.substringBefore('#')
            val pathPart = withoutFragment.substringBefore('?')
            return pathPart.endsWith(".m3u8", ignoreCase = true) ||
                withoutFragment.contains(".m3u8", ignoreCase = true)
        }

        fun parseContentRange(header: String): ParsedContentRange? {
            val match = fullContentRangeRegex.matchEntire(header) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val totalStr = match.groupValues[3]
            val total = if (totalStr == "*") null else totalStr.toLongOrNull() ?: return null
            if (start < 0L || end < start) return null
            if (total != null && (total <= 0L || end >= total)) return null
            return ParsedContentRange(start = start, end = end, total = total)
        }

        fun parseTotalOnlyContentRange(header: String): Long? {
            return totalOnlyContentRangeRegex.matchEntire(header)
                ?.groupValues?.getOrNull(1)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        }

        fun detectInvalidContentTypeReason(contentTypeHeader: String?): String? {
            val mime = contentTypeHeader
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                .orEmpty()
            if (mime.isEmpty()) return null
            return when {
                mime.contains("mpegurl") ->
                    "This lecture is streaming-only (HLS). Offline download is not supported yet."
                mime == "text/html" || mime == "application/xhtml+xml" ->
                    "Server returned an HTML error page instead of a video file."
                else -> null
            }
        }

        fun detectInvalidPayloadReason(bytes: ByteArray, length: Int): String? {
            val limit = minOf(length, bytes.size, SNIFF_BYTES)
            if (limit <= 0) return null
            var offset = 0
            // Skip optional UTF-8 BOM
            if (limit >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte()
            ) {
                offset = 3
            }
            while (offset < limit) {
                val b = bytes[offset].toInt() and 0xFF
                if (b == ' '.code || b == '\t'.code || b == '\r'.code || b == '\n'.code) {
                    offset++
                } else {
                    break
                }
            }
            if (offset >= limit) return null
            val snippetLen = minOf(limit - offset, 64)
            val prefix = String(bytes, offset, snippetLen, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            return when {
                prefix.startsWith("#extm3u") ->
                    "This lecture is streaming-only (HLS). Offline download is not supported yet."
                prefix.startsWith("<!doctype html") ||
                    prefix.startsWith("<html") ||
                    prefix.startsWith("<head") ||
                    prefix.startsWith("<body") ||
                    prefix.startsWith("<?xml") ||
                    prefix.startsWith("<error") ->
                    "Server returned an HTML/XML page instead of a video file."
                else -> null
            }
        }
    }
}
