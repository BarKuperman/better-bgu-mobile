package com.betterbgu.app.core.storage

import android.content.Context
import com.betterbgu.app.core.calendar.CalendarExportHelper
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.DownloadEntity
import com.betterbgu.app.core.database.DownloadStatus
import com.betterbgu.app.core.download.DownloadCoordinator
import com.betterbgu.app.core.download.DownloadPaths
import com.betterbgu.app.core.download.LectureDownloadWorker
import com.betterbgu.app.core.files.CourseFileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class CourseStorageUsage(
    val courseId: Long,
    val courseName: String,
    val accentColorHex: String?,
    val videoBytes: Long,
    val videoCount: Int,
    val fileBytes: Long,
    val fileCount: Int,
) {
    val totalBytes: Long get() = videoBytes + fileBytes
    val hasVideos: Boolean get() = videoBytes > 0L || videoCount > 0
    val hasFiles: Boolean get() = fileBytes > 0L || fileCount > 0
}

data class StorageOverview(
    val courses: List<CourseStorageUsage> = emptyList(),
    val totalVideoBytes: Long = 0L,
    val totalVideoCount: Int = 0,
    val totalFileBytes: Long = 0L,
    val totalFileCount: Int = 0,
    val watchedVideoCount: Int = 0,
    val watchedVideoBytes: Long = 0L,
    val attachmentsCacheBytes: Long = 0L,
    val imageCacheBytes: Long = 0L,
    val calendarCacheBytes: Long = 0L,
) {
    val totalOfflineBytes: Long get() = totalVideoBytes + totalFileBytes
    val totalCacheBytes: Long get() = attachmentsCacheBytes + imageCacheBytes + calendarCacheBytes
    val grandTotalBytes: Long get() = totalOfflineBytes + totalCacheBytes
}

/**
 * Pure Kotlin aggregation helper computing per-course storage breakdown and watched-video
 * reclaimable size from disk measurements + Room snapshots (100% unit-testable).
 */
object StorageBreakdownCalculator {
    fun compute(
        courses: List<CourseEntity>,
        downloads: List<DownloadEntity>,
        downloadedFiles: List<CourseFileEntity>,
        watchedLectureIds: Set<Long>,
        videoDirBytesByCourse: Map<Long, Long>,
        fileDirBytesByCourse: Map<Long, Long>,
        downloadActualBytesByKey: Map<String, Long>,
        attachmentsCacheBytes: Long = 0L,
        imageCacheBytes: Long = 0L,
        calendarCacheBytes: Long = 0L,
    ): StorageOverview {
        val courseById = courses.associateBy { it.id }
        val downloadsByCourse = downloads.groupBy { it.courseId }
        val filesByCourse = downloadedFiles.groupBy { it.courseId }

        val allCourseIds = LinkedHashSet<Long>().apply {
            addAll(downloadsByCourse.keys)
            addAll(filesByCourse.keys)
            addAll(videoDirBytesByCourse.keys)
            addAll(fileDirBytesByCourse.keys)
        }

        val perCourse = allCourseIds.mapNotNull { cid ->
            val courseDownloads = downloadsByCourse[cid].orEmpty()
            val courseFiles = filesByCourse[cid].orEmpty()
            val videoBytesFromDisk = videoDirBytesByCourse[cid] ?: 0L
            val videoBytesFallback = courseDownloads.sumOf { d ->
                downloadActualBytesByKey[d.downloadKey] ?: d.totalBytes.coerceAtLeast(d.bytesDownloaded)
            }
            val videoBytes = if (videoBytesFromDisk > 0L) videoBytesFromDisk else videoBytesFallback
            val videoCount = courseDownloads.count { it.status == DownloadStatus.COMPLETED }

            val fileBytesFromDisk = fileDirBytesByCourse[cid] ?: 0L
            val fileBytesFallback = courseFiles.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
            val fileBytes = if (fileBytesFromDisk > 0L) fileBytesFromDisk else fileBytesFallback
            val fileCount = courseFiles.size

            if (videoBytes <= 0L && fileBytes <= 0L && videoCount == 0 && fileCount == 0) {
                return@mapNotNull null
            }

            val courseEntity = courseById[cid]
            val resolvedName = courseEntity?.fullname?.takeIf { it.isNotBlank() }
                ?: courseDownloads.firstNotNullOfOrNull { it.courseName.takeIf { n -> n.isNotBlank() } }
                ?: courseFiles.firstNotNullOfOrNull { it.courseName.takeIf { n -> n.isNotBlank() } }
                ?: "Course #$cid"

            CourseStorageUsage(
                courseId = cid,
                courseName = resolvedName,
                accentColorHex = courseEntity?.accentColorHex,
                videoBytes = videoBytes,
                videoCount = videoCount,
                fileBytes = fileBytes,
                fileCount = fileCount,
            )
        }.sortedWith(
            compareByDescending<CourseStorageUsage> { it.totalBytes }
                .thenBy { it.courseName.lowercase(Locale.ROOT) },
        )

        val watchedCompleted = downloads.filter {
            it.status == DownloadStatus.COMPLETED && it.lectureId in watchedLectureIds
        }
        val watchedVideoBytes = watchedCompleted.sumOf { d ->
            downloadActualBytesByKey[d.downloadKey] ?: d.totalBytes.coerceAtLeast(d.bytesDownloaded)
        }

        return StorageOverview(
            courses = perCourse,
            totalVideoBytes = perCourse.sumOf { it.videoBytes },
            totalVideoCount = perCourse.sumOf { it.videoCount },
            totalFileBytes = perCourse.sumOf { it.fileBytes },
            totalFileCount = perCourse.sumOf { it.fileCount },
            watchedVideoCount = watchedCompleted.size,
            watchedVideoBytes = watchedVideoBytes,
            attachmentsCacheBytes = attachmentsCacheBytes.coerceAtLeast(0L),
            imageCacheBytes = imageCacheBytes.coerceAtLeast(0L),
            calendarCacheBytes = calendarCacheBytes.coerceAtLeast(0L),
        )
    }
}

/**
 * Inspects and cleans up Better BGU's on-device offline storage and temporary caches.
 */
class AppStorageManager(
    private val context: Context,
    private val downloadCoordinator: DownloadCoordinator,
    private val courseFileManager: CourseFileManager,
    private val examPdfManager: com.betterbgu.app.core.exams.GezerExamPdfManager? = null,
    private val bgu4uPdfManager: com.betterbgu.app.core.bgu4u.Bgu4uPdfManager? = null,
) {
    suspend fun measureOverview(
        courses: List<CourseEntity>,
        downloads: List<DownloadEntity>,
        downloadedFiles: List<CourseFileEntity>,
        watchedLectureIds: Set<Long>,
    ): StorageOverview = withContext(Dispatchers.IO) {
        val videoRoot = DownloadPaths.rootDir(context)
        val fileRoot = courseFileManager.rootDir()

        val videoDirBytesByCourse = measureSubdirsByLongId(videoRoot)
        val fileDirBytesByCourse = measureSubdirsByLongId(fileRoot)

        val downloadActualBytesByKey = HashMap<String, Long>(downloads.size)
        for (dl in downloads) {
            var bytes = 0L
            dl.localFilePath?.let { path ->
                val f = File(path)
                if (f.exists() && f.isFile) bytes += f.length()
            }
            if (bytes == 0L) {
                val part = DownloadPaths.partFile(context, dl.courseId, dl.lectureId, dl.streamRole)
                if (part.exists() && part.isFile) bytes += part.length()
            }
            LectureDownloadWorker.parseLocalSubtitles(dl.subtitlePathsJson).forEach { sub ->
                val sf = File(sub.localPath)
                if (sf.exists() && sf.isFile) bytes += sf.length()
            }
            if (bytes > 0L) {
                downloadActualBytesByKey[dl.downloadKey] = bytes
            }
        }

        val attachmentsCacheBytes = directorySizeBytes(File(context.cacheDir, "announcement_attachments")) +
            (examPdfManager?.measureExamScansBytes() ?: 0L) +
            (bgu4uPdfManager?.measureBgu4uPdfsBytes() ?: 0L)
        val imageCacheBytes = directorySizeBytes(thumbnailCacheDir()) +
            directorySizeBytes(File(context.cacheDir, LEGACY_IMAGE_CACHE_DIR_NAME))
        val calendarCacheBytes = directorySizeBytes(File(context.cacheDir, CalendarExportHelper.EXPORT_CACHE_SUBDIR))

        StorageBreakdownCalculator.compute(
            courses = courses,
            downloads = downloads,
            downloadedFiles = downloadedFiles,
            watchedLectureIds = watchedLectureIds,
            videoDirBytesByCourse = videoDirBytesByCourse,
            fileDirBytesByCourse = fileDirBytesByCourse,
            downloadActualBytesByKey = downloadActualBytesByKey,
            attachmentsCacheBytes = attachmentsCacheBytes,
            imageCacheBytes = imageCacheBytes,
            calendarCacheBytes = calendarCacheBytes,
        )
    }

    suspend fun deleteCourseVideos(courseId: Long) {
        downloadCoordinator.deleteDownloadsForCourse(courseId)
    }

    suspend fun deleteCourseFiles(courseId: Long) {
        courseFileManager.deleteOfflineFilesForCourse(courseId)
    }

    suspend fun deleteCourseAll(courseId: Long) {
        downloadCoordinator.deleteDownloadsForCourse(courseId)
        courseFileManager.deleteOfflineFilesForCourse(courseId)
    }

    suspend fun deleteWatchedVideos(watchedLectureIds: Set<Long>): Int {
        return downloadCoordinator.deleteWatchedCompletedDownloads(watchedLectureIds)
    }

    suspend fun deleteAllOfflineDownloads() {
        downloadCoordinator.deleteAllDownloads()
        courseFileManager.deleteAllOfflineFilesAndResetState()
        examPdfManager?.clearAllExamPdfsAndResetDb()
    }

    fun thumbnailCacheDir(): File = File(context.filesDir, THUMBNAIL_CACHE_DIR_NAME)

    suspend fun clearTemporaryCache(): Long = withContext(Dispatchers.IO) {
        val dirs = listOf(
            File(context.cacheDir, "announcement_attachments"),
            File(context.cacheDir, LEGACY_IMAGE_CACHE_DIR_NAME),
            File(context.cacheDir, CalendarExportHelper.EXPORT_CACHE_SUBDIR),
        )
        var freed = 0L
        for (dir in dirs) {
            if (dir.exists()) {
                freed += directorySizeBytes(dir)
                runCatching { dir.deleteRecursively() }
            }
        }
        val thumbDir = thumbnailCacheDir()
        val thumbBytesBefore = directorySizeBytes(thumbDir)
        runCatching {
            val imageLoader = coil3.SingletonImageLoader.get(context)
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
        if (thumbDir.exists()) {
            val remaining = directorySizeBytes(thumbDir)
            if (remaining > 0L) {
                runCatching {
                    thumbDir.listFiles()?.forEach { child ->
                        // Keep DiskLruCache journal if active, or remove stale entries if Coil wasn't running
                        if (child.name != "journal") {
                            child.deleteRecursively()
                        }
                    }
                }
            }
            val thumbBytesAfter = directorySizeBytes(thumbDir)
            freed += (thumbBytesBefore - thumbBytesAfter).coerceAtLeast(0L)
        } else {
            freed += thumbBytesBefore
        }
        val examScansBytes = examPdfManager?.measureExamScansBytes() ?: 0L
        if (examScansBytes > 0L) {
            runCatching { examPdfManager?.clearAllExamPdfsAndResetDb() }
            freed += examScansBytes
        }
        val bgu4uPdfsBytes = bgu4uPdfManager?.measureBgu4uPdfsBytes() ?: 0L
        if (bgu4uPdfsBytes > 0L) {
            runCatching { bgu4uPdfManager?.clearAllBgu4uPdfs() }
            freed += bgu4uPdfsBytes
        }
        freed
    }

    private fun measureSubdirsByLongId(root: File): Map<Long, Long> {
        if (!root.exists() || !root.isDirectory) return emptyMap()
        val result = LinkedHashMap<Long, Long>()
        root.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                val id = child.name.toLongOrNull() ?: return@forEach
                val size = directorySizeBytes(child)
                if (size > 0L) {
                    result[id] = size
                }
            }
        }
        return result
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile && f.name != ".nomedia") {
                total += f.length()
            }
        }
        return total
    }

    companion object {
        const val THUMBNAIL_CACHE_DIR_NAME = "thumbnail_cache"
        private const val LEGACY_IMAGE_CACHE_DIR_NAME = "image_cache"
    }
}

fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
