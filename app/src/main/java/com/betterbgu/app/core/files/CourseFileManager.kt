package com.betterbgu.app.core.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.betterbgu.app.core.database.CourseFileDao
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.download.ExportResult
import com.betterbgu.app.core.download.OfflineFilePaths
import com.betterbgu.app.core.download.MediaStoreExporter
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.CourseFileItemType
import com.betterbgu.app.core.network.MoodleAuthManager
import com.betterbgu.app.core.network.MoodleMobileClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Manages persistent offline storage (`filesDir/course_files/{courseId}/`), authenticated streaming downloads,
 * FileProvider opening/sharing, and public Downloads export for Moodle course files.
 */
class CourseFileManager(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val authManager: MoodleAuthManager,
    private val mobileClient: MoodleMobileClient,
    private val courseFileDao: CourseFileDao,
    private val mediaStoreExporter: MediaStoreExporter,
) {
    private val _progressById = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progressById: StateFlow<Map<String, Float>> = _progressById.asStateFlow()

    private val fileLocks = Array(32) { Mutex() }
    private fun lockFor(id: String) = fileLocks[id.hashCode().mod(fileLocks.size)]

    private val batchSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val activeDownloadJobs = java.util.Collections.synchronizedSet(mutableSetOf<kotlinx.coroutines.Job>())

    suspend fun cancelAllActiveDownloads(timeoutMs: Long = 3_000L) {
        val jobs = synchronized(activeDownloadJobs) { activeDownloadJobs.toList() }
        jobs.forEach { it.cancel() }
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            jobs.forEach { it.join() }
        }
    }

    suspend fun downloadFile(entity: CourseFileEntity): Result<CourseFileEntity> = withContext(Dispatchers.IO) {
        if (entity.itemType == CourseFileItemType.URL) {
            return@withContext Result.failure(IllegalArgumentException("Links cannot be downloaded"))
        }

        lockFor(entity.id).withLock {
            val current = courseFileDao.getById(entity.id)
                ?: return@withLock Result.failure(IOException("Course file no longer available"))
            downloadLocked(current)
        }
    }

    private suspend fun downloadLocked(entity: CourseFileEntity): Result<CourseFileEntity> {
        val currentJob = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
        if (currentJob != null) {
            activeDownloadJobs.add(currentJob)
        }

        val id = entity.id
        var partFileRef: File? = null
        return try {
            _progressById.update { it + (id to 0.05f) }
            courseFileDao.updateDownloadState(
                id = id,
                localPath = entity.localPath,
                downloadedModifiedAtMs = entity.downloadedModifiedAtMs,
                downloadStatus = CourseFileDownloadStatus.DOWNLOADING,
                fileSizeBytes = entity.fileSizeBytes,
            )

            val result = runCatching {
                val targetFile = targetFileFor(entity)
                targetFile.parentFile?.mkdirs()
                val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
                partFileRef = partFile
                if (partFile.exists()) partFile.delete()

                val downloadedBytes = downloadWithAuthFallback(
                    remoteUrl = entity.remoteUrl,
                    expectedBytes = entity.fileSizeBytes,
                    partFile = partFile,
                    onProgress = { fraction ->
                        _progressById.update { it + (id to fraction.coerceIn(0.05f, 0.99f)) }
                    },
                )

                try {
                    Files.move(
                        partFile.toPath(), targetFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(
                        partFile.toPath(), targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }

                val syncedModified = entity.remoteModifiedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                val finalSize = downloadedBytes.takeIf { it > 0L } ?: targetFile.length()

                courseFileDao.updateDownloadState(
                    id = id,
                    localPath = targetFile.absolutePath,
                    downloadedModifiedAtMs = syncedModified,
                    downloadStatus = CourseFileDownloadStatus.DOWNLOADED,
                    fileSizeBytes = finalSize,
                )

                legacyFile(entity, targetFile)?.delete()
                entity.copy(
                    localPath = targetFile.absolutePath,
                    downloadedModifiedAtMs = syncedModified,
                    downloadStatus = CourseFileDownloadStatus.DOWNLOADED,
                    fileSizeBytes = if (finalSize > 0L) finalSize else entity.fileSizeBytes,
                )
            }

            val err = result.exceptionOrNull()
            if (err is kotlinx.coroutines.CancellationException) {
                partFileRef?.let { if (it.exists()) runCatching { it.delete() } }
                throw err
            }

            if (result.isFailure) {
                partFileRef?.let { if (it.exists()) runCatching { it.delete() } }
                val fallbackLocal = entity.localPath?.takeIf { File(it).exists() }
                courseFileDao.updateDownloadState(
                    id = id,
                    localPath = fallbackLocal,
                    downloadedModifiedAtMs = if (fallbackLocal != null) entity.downloadedModifiedAtMs else 0L,
                    downloadStatus = if (fallbackLocal != null) {
                        CourseFileDownloadStatus.DOWNLOADED
                    } else {
                        CourseFileDownloadStatus.FAILED
                    },
                    fileSizeBytes = entity.fileSizeBytes,
                )
            }

            result
        } finally {
            _progressById.update { it - id }
            if (currentJob != null) {
                activeDownloadJobs.remove(currentJob)
            }
        }
    }

    suspend fun downloadBatch(entities: List<CourseFileEntity>): Pair<Int, Int> = coroutineScope {
        val targets = entities.filter { it.itemType != CourseFileItemType.URL }
        val results = targets.map { entity ->
            async(Dispatchers.IO) {
                batchSemaphore.withPermit {
                    downloadFile(entity).isSuccess
                }
            }
        }.awaitAll()
        val succeeded = results.count { it }
        succeeded to (results.size - succeeded)
    }

    suspend fun openLocalFile(
        activityContext: Context,
        entity: CourseFileEntity,
    ): Result<Unit> = runCatchingCancellable {
        val file = fileForAccess(entity)
            ?: throw IOException("Offline file not found on device")

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val mime = entity.mimeType.ifBlank { "*/*" }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                activityContext.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                val fallback = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    activityContext.startActivity(Intent.createChooser(fallback, "Open ${entity.filename}"))
                } catch (_: ActivityNotFoundException) {
                    throw IllegalStateException("No app found on this device to open this file.")
                }
            }
        }
    }

    suspend fun shareLocalFile(
        activityContext: Context,
        entity: CourseFileEntity,
    ): Result<Unit> = runCatchingCancellable {
        val file = fileForAccess(entity)
            ?: throw IOException("Download the file first to share it")

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val mime = entity.mimeType.ifBlank { "*/*" }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, entity.moduleName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share ${entity.filename}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                activityContext.startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
                throw IllegalStateException("No app found on this device to share this file.")
            }
        }
    }

    suspend fun exportToDownloads(entity: CourseFileEntity): Result<ExportResult> {
        val file = fileForAccess(entity)
            ?: return Result.failure(IOException("Download the file first before saving a copy"))
        return mediaStoreExporter.exportToPublicDownloads(
            filename = entity.filename,
            mimeType = entity.mimeType,
            sourceFile = file,
        )
    }

    suspend fun deleteOfflineCopy(entity: CourseFileEntity) = withContext(Dispatchers.IO) {
        lockFor(entity.id).withLock {
            val current = courseFileDao.getById(entity.id) ?: return@withLock
            current.localPath?.let { File(it).delete() }
            val target = targetFileFor(current)
            target.delete()
            target.parentFile?.delete()
            courseFileDao.updateDownloadState(
                id = entity.id,
                localPath = null,
                downloadedModifiedAtMs = 0L,
                downloadStatus = CourseFileDownloadStatus.NOT_DOWNLOADED,
                fileSizeBytes = entity.fileSizeBytes,
            )
        }
    }

    fun rootDir(): File = File(context.filesDir, ROOT_DIR_NAME)

    suspend fun deleteOfflineFilesForCourse(courseId: Long) = withContext(Dispatchers.IO) {
        val courseDir = File(rootDir(), courseId.toString())
        if (courseDir.exists()) {
            courseDir.deleteRecursively()
        }
        courseFileDao.resetDownloadStateForCourse(courseId)
    }

    suspend fun deleteAllOfflineFilesAndResetState() = withContext(Dispatchers.IO) {
        clearAllOfflineFiles()
        courseFileDao.resetAllDownloadStates()
    }

    suspend fun clearAllOfflineFiles() = withContext(Dispatchers.IO) {
        com.betterbgu.app.core.security.DirectoryCleaner.clearDirectory(
            directory = rootDir(),
            deleteDirectoryItself = true,
        )
    }

    fun resolveExistingLocalFile(entity: CourseFileEntity): File? {
        val file = File(entity.localPath ?: return null)
        if (file.isFile && file.length() > 0L) return file
        // A list item may still hold the old path while Room delivers the migrated row.
        return targetFileFor(entity).takeIf { it.isFile && it.length() > 0L }
    }

    private suspend fun fileForAccess(entity: CourseFileEntity): File? = withContext(Dispatchers.IO) {
        val saved = resolveExistingLocalFile(entity) ?: return@withContext null
        // Only legacy files were stored directly under the course directory.
        if (saved.parentFile != File(rootDir(), entity.courseId.toString())) return@withContext saved
        lockFor(entity.id).withLock {
            val current = courseFileDao.getById(entity.id) ?: return@withLock null
            val file = resolveExistingLocalFile(current) ?: return@withLock null
            val target = targetFileFor(current)
            val old = legacyFile(current, target) ?: return@withLock file
            OfflineFilePaths.migrate(old, target) {
                courseFileDao.migrateLocalPath(current.id, old.absolutePath, target.absolutePath) == 1
            }
        }
    }

    private fun legacyFile(entity: CourseFileEntity, target: File): File? {
        val folder = requireNotNull(target.parentFile)
        val old = File(folder.parentFile, "${folder.name}_${target.name}")
        return old.takeIf { it.absolutePath == entity.localPath }
    }

    private suspend fun downloadWithAuthFallback(
        remoteUrl: String,
        expectedBytes: Long,
        partFile: File,
        onProgress: (Float) -> Unit,
    ): Long {
        val isMoodlePluginFile = mobileClient.toWebservicePluginFileUrl(remoteUrl) != null
        if (isMoodlePluginFile) {
            val authedUrl = mobileClient.authenticatePluginFileUrl(remoteUrl, forceRefreshToken = false)
            val attempt1 = runCatching {
                streamToFile(authedUrl, expectedBytes, partFile, onProgress)
            }
            if (attempt1.isSuccess) return attempt1.getOrThrow()

            // Retry once with refreshed mobile token if first attempt failed
            val retryUrl = mobileClient.authenticatePluginFileUrl(remoteUrl, forceRefreshToken = true)
            if (retryUrl != authedUrl) {
                val attempt2 = runCatching {
                    streamToFile(retryUrl, expectedBytes, partFile, onProgress)
                }
                if (attempt2.isSuccess) return attempt2.getOrThrow()
            }

            // Fallback to cookie-authenticated pluginfile.php
            val cookieUrl = mobileClient.toCookiePluginFileUrl(remoteUrl)
            authManager.ensureSession().getOrThrow()
            return streamToFile(cookieUrl, expectedBytes, partFile, onProgress)
        }

        // Standard Moodle URL (HTML fallback `/mod/resource/view.php?id=...&redirect=1`)
        authManager.ensureSession().getOrThrow()
        val firstAttempt = runCatchingCancellable {
            streamToFile(remoteUrl, expectedBytes, partFile, onProgress)
        }
        if (firstAttempt.isSuccess) return firstAttempt.getOrThrow()

        authManager.invalidateCachedSesskey()
        authManager.ensureSession().getOrThrow()
        return streamToFile(remoteUrl, expectedBytes, partFile, onProgress)
    }

    private fun streamToFile(
        url: String,
        expectedBytes: Long,
        partFile: File,
        onProgress: (Float) -> Unit,
    ): Long {
        val isHtmlFile = partFile.name.endsWith(".html.part", ignoreCase = true) ||
            partFile.name.endsWith(".htm.part", ignoreCase = true)
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download failed (HTTP ${response.code})")
            }
            val contentType = response.header("Content-Type").orEmpty()
            val finalUrl = response.request.url.toString()
            if (contentType.contains("text/html", ignoreCase = true)) {
                val snippet = response.peekBody(2048).string()
                val isLoginRedirect = finalUrl.contains("login", ignoreCase = true) ||
                    com.betterbgu.app.core.network.MoodleParsers.isGuestOrLoginPage(finalUrl, snippet)
                if (isLoginRedirect || (!isHtmlFile && url.contains("pluginfile.php", ignoreCase = true))) {
                    throw IOException("Moodle returned an HTML login/error page instead of the file")
                }
            }
            if (contentType.contains("application/json", ignoreCase = true) &&
                !partFile.name.endsWith(".json.part", ignoreCase = true) &&
                !partFile.name.endsWith(".ipynb.part", ignoreCase = true)
            ) {
                val snippet = response.peekBody(512).string()
                if (snippet.contains("\"errorcode\"", ignoreCase = true) ||
                    snippet.contains("\"exception\"", ignoreCase = true)
                ) {
                    throw IOException("Moodle REST error while downloading file")
                }
            }

            val body = response.body ?: throw IOException("Empty download response")
            val total = body.contentLength().takeIf { it > 0L } ?: expectedBytes
            var written = 0L
            var lastReported = 0L

            body.byteStream().use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0L && (written - lastReported >= 32 * 1024 || written == total)) {
                            lastReported = written
                            onProgress((written.toFloat() / total.toFloat()).coerceIn(0.05f, 0.99f))
                        }
                    }
                    output.flush()
                }
            }

            if (written == 0L) {
                throw IOException("Downloaded file was empty")
            }
            return written
        }
    }

    private fun targetFileFor(entity: CourseFileEntity): File =
        OfflineFilePaths.courseFile(File(rootDir(), entity.courseId.toString()), entity.id, entity.filename)

    companion object {
        private const val ROOT_DIR_NAME = "course_files"
        private const val MAX_CONCURRENT_DOWNLOADS = 3
    }
}
