package com.betterbgu.app.core.download

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.betterbgu.app.BetterBguApplication
import com.betterbgu.app.R
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.database.StreamRole
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.LogRedactor
import com.betterbgu.app.core.network.SubtitleTrack
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException

@Serializable
data class LocalSubtitleTrack(
    val label: String,
    val srclang: String,
    val localPath: String,
    val isDefault: Boolean = false,
)

class LectureDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun doWork(): Result {
        val downloadKey = inputData.getString(KEY_DOWNLOAD_KEY) ?: return Result.failure()
        val appContainer = (applicationContext as BetterBguApplication).appContainer
        val downloadDao = appContainer.database.downloadDao()
        val existing = downloadDao.getByKey(downloadKey) ?: return Result.failure()

        val notificationId = NOTIFICATION_BASE_ID + (downloadKey.hashCode() and 0x7FFF)
        setForegroundSafe(
            createForegroundInfo(
                notificationId = notificationId,
                title = existing.title,
                contentText = "Preparing download...",
                progressPercent = -1,
            ),
        )

        val partFile = DownloadPaths.partFile(
            context = applicationContext,
            courseId = existing.courseId,
            lectureId = existing.lectureId,
            streamRole = existing.streamRole,
        )
        val finalFile = DownloadPaths.finalFile(
            context = applicationContext,
            courseId = existing.courseId,
            lectureId = existing.lectureId,
            streamRole = existing.streamRole,
        )

        return try {
            downloadDao.updateStatus(
                downloadKey = downloadKey,
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null,
                updatedAt = System.currentTimeMillis(),
            )

            // Resolve fresh stream URL + subtitle tracks from Moodle viewvideo.php
            val lecture = appContainer.database.lectureDao().getLectureById(existing.lectureId)
            val resolvedResult = runCatchingCancellable {
                appContainer.apiClient.resolveVideoSources(
                    videoId = existing.lectureId,
                    courseId = existing.courseId,
                    isDual = (lecture?.isDualStream == true) || existing.streamRole == StreamRole.DUAL,
                    customViewUrl = lecture?.viewUrl,
                )
            }
            val resolved = resolvedResult.getOrNull()

            val targetUrl = when (existing.streamRole) {
                StreamRole.DUAL -> resolved?.dualUrl ?: existing.sourceUrl
                else -> resolved?.primaryUrl ?: existing.sourceUrl
            }
            if (targetUrl.isBlank()) {
                resolvedResult.exceptionOrNull()?.let { throw it }
                throw IOException("Could not find a downloadable video for this lecture.")
            }
            if (resolved?.isStreamHls(existing.streamRole) == true ||
                ResumableDownloader.isHlsPlaylistUrl(targetUrl)
            ) {
                throw InvalidVideoPayloadException(
                    "This lecture is streaming-only (HLS). Offline download is not supported yet.",
                )
            }

            if (targetUrl != existing.sourceUrl) {
                downloadDao.upsert(
                    existing.copy(
                        sourceUrl = targetUrl,
                        status = DownloadStatus.DOWNLOADING,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }

            val downloader = ResumableDownloader(appContainer.httpClient)
            var lastNotificationMs = 0L
            val outcome = downloader.download(
                url = targetUrl,
                partFile = partFile,
                finalFile = finalFile,
                deletePartOnCancel = false,
            ) { bytesDownloaded, totalBytes ->
                val now = System.currentTimeMillis()
                downloadDao.updateProgress(
                    downloadKey = downloadKey,
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    status = DownloadStatus.DOWNLOADING,
                    updatedAt = now,
                )
                if (now - lastNotificationMs >= 400L) {
                    lastNotificationMs = now
                    val pct = if (totalBytes > 0L) ((bytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100) else -1
                    val detail = formatProgressLabel(bytesDownloaded, totalBytes)
                    setForegroundSafe(
                        createForegroundInfo(
                            notificationId = notificationId,
                            title = existing.title,
                            contentText = detail,
                            progressPercent = pct,
                        ),
                    )
                }
            }

            if (!outcome.finalFile.exists() || outcome.finalFile.length() <= 0L) {
                throw IOException("Downloaded video file is missing or empty")
            }

            // Download available authenticated WebVTT subtitle tracks as sidecar files
            val localSubtitles = downloadSubtitles(
                subtitles = resolved?.subtitles.orEmpty(),
                courseId = existing.courseId,
                lectureId = existing.lectureId,
            )
            val subtitlesJson = if (localSubtitles.isNotEmpty()) {
                json.encodeToString(localSubtitles)
            } else {
                existing.subtitlePathsJson
            }

            // Prefetch lecture thumbnail into persistent disk cache so offline cards display instantly
            val thumbUrl = lecture?.thumbnailUrl ?: resolved?.posterUrl
            if (!thumbUrl.isNullOrBlank()) {
                runCatching {
                    val imageLoader = coil3.SingletonImageLoader.get(applicationContext)
                    val thumbKey = "lecture_thumb_${existing.lectureId}"
                    val thumbRequest = coil3.request.ImageRequest.Builder(applicationContext)
                        .data(thumbUrl)
                        .diskCacheKey(thumbKey)
                        .memoryCacheKey(thumbKey)
                        .diskCachePolicy(coil3.request.CachePolicy.ENABLED)
                        .build()
                    imageLoader.execute(thumbRequest)
                }
            }

            downloadDao.markCompleted(
                downloadKey = downloadKey,
                localFilePath = outcome.finalFile.absolutePath,
                subtitlePathsJson = subtitlesJson,
                bytesDownloaded = outcome.bytesDownloaded,
                totalBytes = outcome.totalBytes,
                updatedAt = System.currentTimeMillis(),
            )
            Result.success()
        } catch (ce: CancellationException) {
            val current = downloadDao.getByKey(downloadKey)
            if (current == null || current.status == DownloadStatus.CANCELED) {
                if (partFile.exists()) partFile.delete()
                if (finalFile.exists()) finalFile.delete()
            } else if (current.status != DownloadStatus.PAUSED) {
                // Keep .part file for resume when OS stops worker transiently
                downloadDao.updateStatus(
                    downloadKey = downloadKey,
                    status = DownloadStatus.PAUSED,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            throw ce
        } catch (e: Exception) {
            val friendlyMessage = LogRedactor.redact(
                AppErrorMapper.message(
                    throwable = e,
                    fallback = "Download failed. Tap Retry to try again.",
                    source = ErrorSource.DOWNLOAD,
                ),
                maxLength = 200,
            )
            downloadDao.updateStatus(
                downloadKey = downloadKey,
                status = DownloadStatus.FAILED,
                errorMessage = friendlyMessage,
                updatedAt = System.currentTimeMillis(),
            )
            Result.failure()
        }
    }

    private suspend fun setForegroundSafe(foregroundInfo: ForegroundInfo) {
        runCatching { setForeground(foregroundInfo) }
    }

    private fun downloadSubtitles(
        subtitles: List<SubtitleTrack>,
        courseId: Long,
        lectureId: Long,
    ): List<LocalSubtitleTrack> {
        if (subtitles.isEmpty()) return emptyList()
        val httpClient = (applicationContext as BetterBguApplication).appContainer.httpClient
        val saved = mutableListOf<LocalSubtitleTrack>()

        for (track in subtitles) {
            val target = DownloadPaths.subtitleFile(
                context = applicationContext,
                courseId = courseId,
                lectureId = lectureId,
                langCode = track.srclang,
            )
            val ok = runCatching {
                val request = Request.Builder().url(track.src).get().build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use false
                    val body = response.body?.bytes() ?: return@use false
                    target.writeBytes(body)
                    true
                }
            }.getOrDefault(false)

            if (ok && target.exists() && target.length() > 0L) {
                saved.add(
                    LocalSubtitleTrack(
                        label = track.label,
                        srclang = track.srclang,
                        localPath = target.absolutePath,
                        isDefault = track.isDefault,
                    ),
                )
            }
        }
        return saved
    }

    private fun createForegroundInfo(
        notificationId: Int,
        title: String,
        contentText: String,
        progressPercent: Int,
    ): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(
            applicationContext,
            DOWNLOAD_NOTIFICATION_CHANNEL_ID,
        )
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (progressPercent in 0..100) {
                    setProgress(100, progressPercent, false)
                } else {
                    setProgress(0, 0, true)
                }
            }
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun formatProgressLabel(downloaded: Long, total: Long): String {
        val dlMb = downloaded / (1024.0 * 1024.0)
        return if (total > 0L) {
            val totalMb = total / (1024.0 * 1024.0)
            val pct = ((downloaded * 100L) / total).coerceIn(0, 100)
            String.format("%.1f / %.1f MB (%d%%)", dlMb, totalMb, pct)
        } else {
            String.format("%.1f MB downloaded", dlMb)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_KEY = "download_key"
        const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "better_bgu_downloads"
        const val WORK_TAG = "better_bgu_lecture_download"
        private const val NOTIFICATION_BASE_ID = 4100

        fun workName(downloadKey: String): String = "download_$downloadKey"

        private val subtitleJson = Json { ignoreUnknownKeys = true }

        fun parseLocalSubtitles(jsonString: String?): List<LocalSubtitleTrack> {
            if (jsonString.isNullOrBlank()) return emptyList()
            return runCatching {
                subtitleJson
                    .decodeFromString<List<LocalSubtitleTrack>>(jsonString)
                    .filter { File(it.localPath).exists() }
            }.getOrDefault(emptyList())
        }
    }
}
