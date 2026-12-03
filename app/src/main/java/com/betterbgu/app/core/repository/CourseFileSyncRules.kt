package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.network.CourseFileDownloadStatus
import com.betterbgu.app.core.network.ParsedCourseFile

data class CourseFileMergeResult(
    val mergedEntities: List<CourseFileEntity>,
    val staleRemoteIdsToDelete: List<String>,
    val updatedOfflineCount: Int,
)

/**
 * Pure JVM merge rules for syncing Moodle course files with local offline copies.
 */
object CourseFileSyncRules {

    fun mergeRemoteWithLocal(
        courseName: String,
        remoteFiles: List<ParsedCourseFile>,
        existingLocal: List<CourseFileEntity>,
        nowMs: Long,
        localFileExists: (String) -> Boolean = { true },
    ): CourseFileMergeResult {
        val existingById = existingLocal.associateBy { it.id }
        val remoteIds = HashSet<String>(remoteFiles.size)
        var updatedOfflineCount = 0

        val merged = remoteFiles.map { remote ->
            remoteIds += remote.id
            val prev = existingById[remote.id]
            val prevPath = prev?.localPath?.takeIf { it.isNotBlank() && localFileExists(it) }
            val preservedDownloaded = prev != null &&
                prev.downloadStatus == CourseFileDownloadStatus.DOWNLOADED &&
                prevPath != null

            val status = if (preservedDownloaded) {
                CourseFileDownloadStatus.DOWNLOADED
            } else {
                CourseFileDownloadStatus.NOT_DOWNLOADED
            }
            val downloadedModifiedAtMs = if (preservedDownloaded) {
                prev.downloadedModifiedAtMs
            } else {
                0L
            }
            val effectiveSize = when {
                remote.fileSizeBytes > 0L -> remote.fileSizeBytes
                preservedDownloaded && prev.fileSizeBytes > 0L -> prev.fileSizeBytes
                else -> 0L
            }

            val entity = CourseFileEntity(
                id = remote.id,
                courseId = remote.courseId,
                courseName = courseName,
                sectionIndex = remote.sectionIndex,
                sectionName = remote.sectionName,
                moduleId = remote.moduleId,
                moduleName = remote.moduleName,
                itemType = remote.itemType,
                folderName = remote.folderName,
                folderSubpath = remote.folderSubpath,
                filename = remote.filename,
                mimeType = remote.mimeType,
                fileSizeBytes = effectiveSize,
                remoteUrl = remote.remoteUrl,
                moduleViewUrl = remote.moduleViewUrl,
                remoteModifiedAtMs = remote.remoteModifiedAtMs,
                localPath = prevPath,
                downloadedModifiedAtMs = downloadedModifiedAtMs,
                downloadStatus = status,
                lastSyncedAt = nowMs,
            )

            if (entity.hasRemoteUpdate) {
                updatedOfflineCount++
            }
            entity
        }

        // Remove remote entries that no longer exist on Moodle, unless kept offline locally
        val staleToDelete = existingLocal
            .filter { existing ->
                if (existing.id in remoteIds) return@filter false
                val hasDiskCopy = existing.downloadStatus == CourseFileDownloadStatus.DOWNLOADED &&
                    !existing.localPath.isNullOrBlank() &&
                    localFileExists(existing.localPath)
                !hasDiskCopy
            }
            .map { it.id }

        return CourseFileMergeResult(
            mergedEntities = merged,
            staleRemoteIdsToDelete = staleToDelete,
            updatedOfflineCount = updatedOfflineCount,
        )
    }
}
