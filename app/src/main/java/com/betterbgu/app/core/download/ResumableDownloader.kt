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

data class DownloadOutcome(
    val finalFile: File,
    val bytesDownloaded: Long,
    val totalBytes: Long,
)

/**
 * Pure Kotlin + OkHttp HTTP Range resumable download engine.
 * Streams into `.part`, supports `Range: bytes=<offset>-` (`206 Partial Content` append,
 * `200 OK` full reset), cooperative coroutine cancellation, and atomic rename to `.mp4`.
 */
class ResumableDownloader(
    private val httpClient: OkHttpClient,
    private val progressIntervalMs: Long = 200L,
) {
    private val contentRangeTotalRegex = Regex("""bytes\s+(?:\d+-\d+|\*)/(\d+)""", RegexOption.IGNORE_CASE)

    suspend fun download(
        url: String,
        partFile: File,
        finalFile: File,
        deletePartOnCancel: Boolean = false,
        onProgress: suspend (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): DownloadOutcome = withContext(Dispatchers.IO) {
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
                        val serverTotal = contentRange?.let { parseTotalFromContentRange(it) }
                        if (serverTotal != null && serverTotal == existingBytes) {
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

                    val body = response.body ?: throw IOException("Empty response body for $url")
                    val appendMode = (code == 206 && existingBytes > 0L)
                    val startOffset = if (appendMode) existingBytes else 0L

                    val contentLength = body.contentLength()
                    val totalBytes = when {
                        code == 206 -> {
                            response.header("Content-Range")?.let { parseTotalFromContentRange(it) }
                                ?: if (contentLength > 0L) startOffset + contentLength else -1L
                        }
                        contentLength > 0L -> contentLength
                        else -> -1L
                    }

                    var written = startOffset
                    var lastReportTime = 0L
                    onProgress(written, totalBytes)

                    body.byteStream().use { input ->
                        FileOutputStream(partFile, appendMode).use { output ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                written += read

                                val now = System.currentTimeMillis()
                                if (now - lastReportTime >= progressIntervalMs) {
                                    lastReportTime = now
                                    onProgress(written, totalBytes)
                                }
                            }
                            output.flush()
                        }
                    }

                    val finalTotal = if (totalBytes > 0L) totalBytes else written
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

    private fun parseTotalFromContentRange(header: String): Long? {
        return contentRangeTotalRegex.find(header)?.groupValues?.getOrNull(1)?.toLongOrNull()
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
    }
}
