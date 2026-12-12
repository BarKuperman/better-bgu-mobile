package com.betterbgu.app.core.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.betterbgu.app.core.database.DownloadDao
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import java.io.File

enum class DualStreamDownloadChoice {
    PRIMARY_ONLY,
    DUAL_ONLY,
    BOTH,
}

class DownloadCoordinator(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val settingsRepository: SettingsRepository,
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun observeAllDownloads(): Flow<List<DownloadEntity>> = downloadDao.observeAllDownloads()

    fun observeActiveQueue(): Flow<List<DownloadEntity>> = downloadDao.observeActiveQueue()

    fun observeCompletedDownloads(): Flow<List<DownloadEntity>> = downloadDao.observeCompletedDownloads()

    fun observeDownloadsForCourse(courseId: Long): Flow<List<DownloadEntity>> =
        downloadDao.observeDownloadsForCourse(courseId)

    suspend fun getCompletedForLecture(lectureId: Long): Map<String, DownloadEntity> {
        return downloadDao.getDownloadsForLecture(lectureId)
            .filter { it.status == DownloadStatus.COMPLETED && !it.localFilePath.isNullOrBlank() && File(it.localFilePath).exists() }
            .associateBy { it.streamRole }
    }

    /**
     * Returns true when Settings has Wi-Fi-only enabled AND the current active network is metered/cellular.
     */
    suspend fun shouldPromptForMeteredData(): Boolean {
        val settings = settingsRepository.currentSettings()
        if (!settings.wifiOnlyDownloads) return false
        return isOnMeteredNetwork()
    }

    fun isOnMeteredNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        val hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return cm.isActiveNetworkMetered || (hasCellular && !hasWifi)
    }

    suspend fun enqueueLecture(
        lecture: LectureEntity,
        courseName: String,
        streamChoice: DualStreamDownloadChoice = DualStreamDownloadChoice.PRIMARY_ONLY,
        allowMetered: Boolean,
    ) {
        val roles = if (lecture.isDualStream) {
            when (streamChoice) {
                DualStreamDownloadChoice.PRIMARY_ONLY -> listOf(StreamRole.PRIMARY)
                DualStreamDownloadChoice.DUAL_ONLY -> listOf(StreamRole.DUAL)
                DualStreamDownloadChoice.BOTH -> listOf(StreamRole.PRIMARY, StreamRole.DUAL)
            }
        } else {
            listOf(StreamRole.PRIMARY)
        }

        val now = System.currentTimeMillis()
        for (role in roles) {
            val key = StreamRole.key(lecture.id, role)
            val existing = downloadDao.getByKey(key)
            if (existing?.status == DownloadStatus.COMPLETED &&
                !existing.localFilePath.isNullOrBlank() &&
                File(existing.localFilePath).exists()
            ) {
                continue
            }

            val partFile = DownloadPaths.partFile(context, lecture.courseId, lecture.id, role)
            val existingBytes = if (partFile.exists()) partFile.length() else 0L

            val request = buildWorkRequest(downloadKey = key, allowMetered = allowMetered)
            val entity = DownloadEntity(
                downloadKey = key,
                lectureId = lecture.id,
                courseId = lecture.courseId,
                streamRole = role,
                title = lecture.title,
                courseName = courseName,
                sourceUrl = existing?.sourceUrl.orEmpty(),
                localFilePath = null,
                subtitlePathsJson = existing?.subtitlePathsJson,
                bytesDownloaded = existingBytes,
                totalBytes = existing?.totalBytes ?: 0L,
                status = DownloadStatus.QUEUED,
                errorMessage = null,
                workId = request.id.toString(),
                allowMetered = allowMetered,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
            downloadDao.upsert(entity)
            workManager.enqueueUniqueWork(
                LectureDownloadWorker.workName(key),
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }

    suspend fun enqueueBulk(
        lectures: List<LectureEntity>,
        courseName: String,
        streamChoice: DualStreamDownloadChoice,
        allowMetered: Boolean,
    ) {
        for (lecture in lectures) {
            enqueueLecture(
                lecture = lecture,
                courseName = courseName,
                streamChoice = streamChoice,
                allowMetered = allowMetered,
            )
        }
    }

    suspend fun pauseDownload(downloadKey: String) {
        val now = System.currentTimeMillis()
        downloadDao.updateStatus(
            downloadKey = downloadKey,
            status = DownloadStatus.PAUSED,
            errorMessage = null,
            updatedAt = now,
        )
        workManager.cancelUniqueWork(LectureDownloadWorker.workName(downloadKey))
    }

    suspend fun resumeDownload(downloadKey: String, allowMetered: Boolean? = null) {
        val existing = downloadDao.getByKey(downloadKey) ?: return
        val effectiveAllowMetered = allowMetered ?: existing.allowMetered
        val request = buildWorkRequest(downloadKey = downloadKey, allowMetered = effectiveAllowMetered)
        downloadDao.upsert(
            existing.copy(
                status = DownloadStatus.QUEUED,
                errorMessage = null,
                workId = request.id.toString(),
                allowMetered = effectiveAllowMetered,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        workManager.enqueueUniqueWork(
            LectureDownloadWorker.workName(downloadKey),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    suspend fun retryDownload(downloadKey: String, allowMetered: Boolean? = null) {
        resumeDownload(downloadKey, allowMetered)
    }

    suspend fun cancelDownload(downloadKey: String) {
        val existing = downloadDao.getByKey(downloadKey)
        downloadDao.updateStatus(
            downloadKey = downloadKey,
            status = DownloadStatus.CANCELED,
            errorMessage = null,
            updatedAt = System.currentTimeMillis(),
        )
        workManager.cancelUniqueWork(LectureDownloadWorker.workName(downloadKey))
        if (existing != null) {
            val partFile = DownloadPaths.partFile(context, existing.courseId, existing.lectureId, existing.streamRole)
            val finalFile = DownloadPaths.finalFile(context, existing.courseId, existing.lectureId, existing.streamRole)
            if (partFile.exists()) partFile.delete()
            if (finalFile.exists()) finalFile.delete()
        }
        downloadDao.deleteByKey(downloadKey)
    }

    suspend fun deleteDownload(downloadKey: String) {
        val existing = downloadDao.getByKey(downloadKey) ?: return
        workManager.cancelUniqueWork(LectureDownloadWorker.workName(downloadKey))

        existing.localFilePath?.let { path ->
            val file = File(path)
            if (file.exists()) file.delete()
        }
        val partFile = DownloadPaths.partFile(context, existing.courseId, existing.lectureId, existing.streamRole)
        if (partFile.exists()) partFile.delete()

        downloadDao.deleteByKey(downloadKey)

        // Delete sidecar VTT subtitles only if no other stream of this lecture remains downloaded
        val remainingForLecture = downloadDao.getDownloadsForLecture(existing.lectureId)
        if (remainingForLecture.isEmpty()) {
            LectureDownloadWorker.parseLocalSubtitles(existing.subtitlePathsJson).forEach { sub ->
                File(sub.localPath).delete()
            }
        }
    }

    suspend fun deleteDownloadsForCourse(courseId: Long) {
        val entries = downloadDao.getDownloadsForCourseOnce(courseId)
        for (entry in entries) {
            workManager.cancelUniqueWork(LectureDownloadWorker.workName(entry.downloadKey))
            entry.localFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
            LectureDownloadWorker.parseLocalSubtitles(entry.subtitlePathsJson).forEach { sub ->
                runCatching { File(sub.localPath).delete() }
            }
            downloadDao.deleteByKey(entry.downloadKey)
        }
        val courseDir = File(DownloadPaths.rootDir(context), courseId.toString())
        if (courseDir.exists()) {
            runCatching { courseDir.deleteRecursively() }
        }
    }

    suspend fun deleteWatchedCompletedDownloads(watchedLectureIds: Set<Long>): Int {
        if (watchedLectureIds.isEmpty()) return 0
        val targets = downloadDao.getAllDownloadsOnce()
            .filter { it.status == DownloadStatus.COMPLETED && it.lectureId in watchedLectureIds }
        for (entry in targets) {
            deleteDownload(entry.downloadKey)
        }
        return targets.size
    }

    suspend fun cancelAllDownloads(
        onBeforeAwait: () -> Unit = {},
        timeoutMs: Long = 5_000L,
    ) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val all = downloadDao.getAllDownloadsOnce()
        val now = System.currentTimeMillis()
        for (entry in all) {
            if (entry.status != DownloadStatus.COMPLETED && entry.status != DownloadStatus.CANCELED) {
                downloadDao.updateStatus(
                    downloadKey = entry.downloadKey,
                    status = DownloadStatus.CANCELED,
                    errorMessage = null,
                    updatedAt = now,
                )
            }
        }
        val uniqueWorkNames = all.map { LectureDownloadWorker.workName(it.downloadKey) }.distinct()
        val ops = buildList {
            add(workManager.cancelAllWorkByTag(LectureDownloadWorker.WORK_TAG))
            uniqueWorkNames.forEach { name -> add(workManager.cancelUniqueWork(name)) }
        }
        ops.forEach { op ->
            runCatching { op.result.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
        }
        onBeforeAwait()

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!hasRunningDownloadWork(uniqueWorkNames)) {
                return@withContext
            }
            kotlinx.coroutines.delay(50L)
        }
        if (hasRunningDownloadWork(uniqueWorkNames)) {
            throw java.io.IOException("Active video downloads are still stopping. Please try again.")
        }
    }

    suspend fun deleteAllDownloads(
        onBeforeAwait: () -> Unit = {},
    ) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        cancelAllDownloads(onBeforeAwait = onBeforeAwait)
        val rootDir = DownloadPaths.rootDir(context)
        if (rootDir.exists()) {
            com.betterbgu.app.core.security.DirectoryCleaner.clearDirectory(
                directory = rootDir,
                keepTopLevelNames = setOf(".nomedia"),
                deleteDirectoryItself = false,
            )
        }
        DownloadPaths.ensureNomedia(context)
        downloadDao.clearAll()
    }

    private fun hasRunningDownloadWork(uniqueWorkNames: List<String>): Boolean {
        val tagRunning = runCatching {
            workManager.getWorkInfosByTag(LectureDownloadWorker.WORK_TAG)
                .get(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
                .any { it.state == androidx.work.WorkInfo.State.RUNNING }
        }.getOrDefault(false)
        if (tagRunning) return true

        return uniqueWorkNames.any { name ->
            runCatching {
                workManager.getWorkInfosForUniqueWork(name)
                    .get(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .any { it.state == androidx.work.WorkInfo.State.RUNNING }
            }.getOrDefault(false)
        }
    }

    private fun buildWorkRequest(downloadKey: String, allowMetered: Boolean) =
        OneTimeWorkRequestBuilder<LectureDownloadWorker>()
            .addTag(LectureDownloadWorker.WORK_TAG)
            .setInputData(workDataOf(LectureDownloadWorker.KEY_DOWNLOAD_KEY to downloadKey))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(
                        if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED,
                    )
                    .build(),
            )
            .build()
}
