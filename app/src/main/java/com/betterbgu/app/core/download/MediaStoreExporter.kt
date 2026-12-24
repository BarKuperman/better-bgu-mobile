package com.betterbgu.app.core.download

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.StreamRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class ExportResult(
    val displayPath: String,
    val fileName: String,
)

/**
 * 1-tap export of a downloaded lecture MP4 from app-private storage into
 * public `Movies/BetterBGU/<SanitizedCourseName>/<SanitizedTitle>.mp4` via MediaStore.
 */
class MediaStoreExporter(
    private val context: Context,
) {
    suspend fun exportToPublicMovies(download: DownloadEntity): Result<ExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val sourcePath = download.localFilePath
                ?: throw IOException("Downloaded file path is missing")
            val sourceFile = File(sourcePath)
            if (!sourceFile.exists() || !sourceFile.isFile) {
                throw IOException("Downloaded video file not found on device")
            }

            val safeCourse = FilenameSanitizer.sanitize(download.courseName, maxLength = 60, fallback = "Course")
            val roleSuffix = if (download.streamRole == StreamRole.DUAL) " (Cam 2)" else ""
            val safeTitle = FilenameSanitizer.sanitize("${download.title}$roleSuffix", maxLength = 100, fallback = "Lecture_${download.lectureId}")
            val displayName = "$safeTitle.mp4"
            val relativeSubPath = "${Environment.DIRECTORY_MOVIES}/BetterBGU/$safeCourse"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, relativeSubPath)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }

                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Failed to create MediaStore entry")

                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                    } ?: throw IOException("Failed to open output stream for export")

                    val completeValues = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, completeValues, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }

                ExportResult(
                    displayPath = "$relativeSubPath/$displayName",
                    fileName = displayName,
                )
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                val targetDir = File(moviesDir, "BetterBGU/$safeCourse").apply { mkdirs() }
                val targetFile = File(targetDir, displayName)
                sourceFile.copyTo(targetFile, overwrite = true)

                ExportResult(
                    displayPath = "$relativeSubPath/$displayName",
                    fileName = displayName,
                )
            }
        }
    }

    /**
     * Copies a downloaded course file into public `Downloads/BetterBGU/<SanitizedCourseName>/<SanitizedFilename>`.
     */
    suspend fun exportToPublicDownloads(
        courseName: String,
        filename: String,
        mimeType: String,
        sourceFile: File,
    ): Result<ExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                throw IOException("Downloaded file not found on device")
            }

            val safeCourse = FilenameSanitizer.sanitize(courseName, maxLength = 60, fallback = "Course")
            val safeFilename = sanitizePreservingExtension(filename)
            val relativeSubPath = "${Environment.DIRECTORY_DOWNLOADS}/BetterBGU/$safeCourse"
            val effectiveMime = mimeType.ifBlank { "application/octet-stream" }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val column = MediaStore.Downloads.DISPLAY_NAME
                val existing = resolver.query(
                    collection, arrayOf(column), "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                    arrayOf("$relativeSubPath/"), null,
                )?.use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }.orEmpty()
                val name = ExportNames.available(safeFilename, existing::contains)
                val values = ContentValues().apply {
                    put(column, name)
                    put(MediaStore.Downloads.MIME_TYPE, effectiveMime)
                    put(MediaStore.Downloads.RELATIVE_PATH, relativeSubPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }

                val uri = resolver.insert(collection, values)
                    ?: throw IOException("Failed to create Downloads entry")

                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                    } ?: throw IOException("Failed to open output stream for export")

                    val completeValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(uri, completeValues, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }

                // MediaStore may also resolve collisions with files outside our query.
                val savedName = resolver.query(uri, arrayOf(column), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: name
                ExportResult(displayPath = "$relativeSubPath/$savedName", fileName = savedName)
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(downloadsDir, "BetterBGU/$safeCourse")
                val target = ExportNames.copyToDownloads(sourceFile, targetDir, safeFilename)
                ExportResult(displayPath = "$relativeSubPath/${target.name}", fileName = target.name)
            }
        }
    }

    private fun sanitizePreservingExtension(filename: String): String {
        val trimmed = filename.trim()
        val dotIdx = trimmed.lastIndexOf('.')
        if (dotIdx in 1 until trimmed.length - 1) {
            val base = FilenameSanitizer.sanitize(trimmed.substring(0, dotIdx), maxLength = 90, fallback = "file")
            val ext = trimmed.substring(dotIdx + 1).filter { it.isLetterOrDigit() }.take(10)
            return if (ext.isNotBlank()) "$base.$ext" else base
        }
        return FilenameSanitizer.sanitize(trimmed, maxLength = 100, fallback = "file")
    }
}
