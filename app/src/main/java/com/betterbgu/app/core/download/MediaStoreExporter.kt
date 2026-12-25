package com.betterbgu.app.core.download

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.settings.ExportFolderMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class ExportResult(
    val displayPath: String,
    val fileName: String,
)

/**
 * 1-tap export of downloaded lecture MP4s into public `Movies/` (or `Movies/BetterBGU/`)
 * and course files into public `Downloads/` (or `Downloads/BetterBGU/`) via MediaStore,
 * according to the user's configured [ExportFolderMode].
 */
class MediaStoreExporter(
    private val context: Context,
    private val exportFolderModeProvider: suspend () -> ExportFolderMode = { ExportFolderMode.APP_FOLDER },
) {
    suspend fun exportToPublicMovies(download: DownloadEntity): Result<ExportResult> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val sourcePath = download.localFilePath
                ?: throw IOException("Downloaded file path is missing")
            val sourceFile = File(sourcePath)
            if (!sourceFile.exists() || !sourceFile.isFile) {
                throw IOException("Downloaded video file not found on device")
            }

            val roleSuffix = if (download.streamRole == StreamRole.DUAL) " (Cam 2)" else ""
            val safeTitle = FilenameSanitizer.sanitize("${download.title}$roleSuffix", maxLength = 100, fallback = "Lecture_${download.lectureId}")
            val displayName = "$safeTitle.mp4"
            val exportMode = exportFolderModeProvider()
            val relativeSubPath = ExportPaths.relativePath(Environment.DIRECTORY_MOVIES, exportMode)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                val column = MediaStore.Video.Media.DISPLAY_NAME
                val existing = resolver.query(
                    collection,
                    arrayOf(column),
                    "${MediaStore.Video.Media.RELATIVE_PATH} = ?",
                    arrayOf(ExportPaths.queryRelativePath(relativeSubPath)),
                    null,
                )?.use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }.orEmpty()
                val name = ExportNames.available(displayName, existing::contains)
                val values = ContentValues().apply {
                    put(column, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, relativeSubPath)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }

                val uri = resolver.insert(collection, values)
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

                val savedName = resolver.query(uri, arrayOf(column), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: name
                ExportResult(
                    displayPath = "$relativeSubPath/$savedName",
                    fileName = savedName,
                )
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                val targetDir = ExportPaths.legacyDirectory(moviesDir, exportMode)
                val target = ExportNames.copyToDownloads(sourceFile, targetDir, displayName)

                ExportResult(
                    displayPath = "$relativeSubPath/${target.name}",
                    fileName = target.name,
                )
            }
        }
    }

    /**
     * Copies a downloaded course file into public `Downloads/BetterBGU/<SanitizedFilename>`
     * or directly into `Downloads/<SanitizedFilename>` based on [ExportFolderMode].
     */
    suspend fun exportToPublicDownloads(
        filename: String,
        mimeType: String,
        sourceFile: File,
    ): Result<ExportResult> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                throw IOException("Downloaded file not found on device")
            }

            val safeFilename = sanitizePreservingExtension(filename)
            val exportMode = exportFolderModeProvider()
            val relativeSubPath = ExportPaths.relativePath(Environment.DIRECTORY_DOWNLOADS, exportMode)
            val effectiveMime = mimeType.ifBlank { "application/octet-stream" }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val column = MediaStore.Downloads.DISPLAY_NAME
                val existing = resolver.query(
                    collection, arrayOf(column), "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                    arrayOf(ExportPaths.queryRelativePath(relativeSubPath)), null,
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
                val targetDir = ExportPaths.legacyDirectory(downloadsDir, exportMode)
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
