package com.betterbgu.app.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey val id: Long,
    val fullname: String,
    val shortname: String,
    val courseCategory: String,
    val viewUrl: String,
    val courseImage: String?,
    val isFavourite: Boolean,
    val isInProgress: Boolean,
    val isPinned: Boolean = false,
    val teachers: String = "",
    val startDate: Long = 0L,
    val endDate: Long = 0L,
    val visible: Boolean = true,
    val lastSyncedAt: Long = 0L,
)

@Entity(
    tableName = "lectures",
    indices = [Index(value = ["courseId"])],
)
data class LectureEntity(
    @PrimaryKey val id: Long,
    val courseId: Long,
    val title: String,
    val groupName: String,
    val durationText: String,
    val durationSeconds: Long,
    val lecturer: String,
    val createdDateText: String,
    val createdAtEpochMs: Long,
    val thumbnailUrl: String?,
    val viewUrl: String,
    val isDualStream: Boolean,
    val orderIndex: Int,
    val lastSyncedAt: Long = 0L,
)

@Entity(
    tableName = "watch_progress",
    indices = [Index(value = ["courseId"]), Index(value = ["updatedAt"])],
)
data class WatchProgressEntity(
    @PrimaryKey val lectureId: Long,
    val courseId: Long,
    val positionMs: Long,
    val durationMs: Long,
    val isWatched: Boolean,
    val updatedAt: Long,
)

object DownloadStatus {
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELED = "CANCELED"
}

object StreamRole {
    const val PRIMARY = "primary"
    const val DUAL = "dual"

    fun key(lectureId: Long, role: String): String = "$lectureId:$role"
}

@Entity(
    tableName = "downloads",
    indices = [Index(value = ["lectureId"]), Index(value = ["courseId"]), Index(value = ["status"])],
)
data class DownloadEntity(
    @PrimaryKey val downloadKey: String,
    val lectureId: Long,
    val courseId: Long,
    val streamRole: String,
    val title: String,
    val courseName: String,
    val sourceUrl: String,
    val localFilePath: String?,
    val subtitlePathsJson: String?,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val status: String,
    val errorMessage: String? = null,
    val workId: String? = null,
    val allowMetered: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ContinueWatchingItem(
    val lectureId: Long,
    val courseId: Long,
    val lectureTitle: String,
    val courseName: String,
    val thumbnailUrl: String?,
    val durationText: String,
    val isDualStream: Boolean,
    val viewUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
)
