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
}
