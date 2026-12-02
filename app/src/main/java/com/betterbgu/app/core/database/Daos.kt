package com.betterbgu.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY isPinned DESC, fullname COLLATE NOCASE ASC")
    fun observeAllCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE isInProgress = 1 ORDER BY isPinned DESC, fullname COLLATE NOCASE ASC")
    fun observeInProgressCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE isFavourite = 1 ORDER BY isPinned DESC, fullname COLLATE NOCASE ASC")
    fun observeStarredCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE id = :courseId LIMIT 1")
    fun observeCourse(courseId: Long): Flow<CourseEntity?>

    @Query("SELECT * FROM courses WHERE id = :courseId LIMIT 1")
    suspend fun getCourseById(courseId: Long): CourseEntity?

    @Query("SELECT * FROM courses")
    suspend fun getAllCoursesOnce(): List<CourseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(courses: List<CourseEntity>)

    @Query("UPDATE courses SET isPinned = :pinned WHERE id = :courseId")
    suspend fun setPinned(courseId: Long, pinned: Boolean)

    @Query("DELETE FROM courses")
    suspend fun clearAll()
}

@Dao
interface LectureDao {
    @Query("SELECT * FROM lectures WHERE courseId = :courseId ORDER BY orderIndex ASC")
    fun observeLecturesForCourse(courseId: Long): Flow<List<LectureEntity>>

    @Query("SELECT * FROM lectures WHERE id = :lectureId LIMIT 1")
    suspend fun getLectureById(lectureId: Long): LectureEntity?

    @Query("SELECT * FROM lectures WHERE id = :lectureId LIMIT 1")
    fun observeLectureById(lectureId: Long): Flow<LectureEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(lectures: List<LectureEntity>)

    @Query("DELETE FROM lectures WHERE courseId = :courseId")
    suspend fun deleteForCourse(courseId: Long)

    @Transaction
    suspend fun replaceForCourse(courseId: Long, lectures: List<LectureEntity>) {
        deleteForCourse(courseId)
        if (lectures.isNotEmpty()) {
            upsertAll(lectures)
        }
    }

    @Query(
        """
        SELECT 
            l.id AS lectureId,
            l.courseId AS courseId,
            l.title AS lectureTitle,
            COALESCE(c.fullname, '') AS courseName,
            l.thumbnailUrl AS thumbnailUrl,
            l.durationText AS durationText,
            l.isDualStream AS isDualStream,
            l.viewUrl AS viewUrl,
            wp.positionMs AS positionMs,
            wp.durationMs AS durationMs,
            wp.updatedAt AS updatedAt
        FROM watch_progress wp
        INNER JOIN lectures l ON l.id = wp.lectureId
        LEFT JOIN courses c ON c.id = l.courseId
        WHERE wp.positionMs > 15000 AND wp.isWatched = 0
        ORDER BY wp.updatedAt DESC
        LIMIT 8
        """,
    )
    fun observeContinueWatching(): Flow<List<ContinueWatchingItem>>

    @Query("DELETE FROM lectures")
    suspend fun clearAll()
}

@Dao
interface WatchProgressDao {
    @Query("SELECT * FROM watch_progress WHERE courseId = :courseId")
    fun observeProgressForCourse(courseId: Long): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE lectureId = :lectureId LIMIT 1")
    fun observeProgress(lectureId: Long): Flow<WatchProgressEntity?>

    @Query("SELECT * FROM watch_progress WHERE lectureId = :lectureId LIMIT 1")
    suspend fun getProgress(lectureId: Long): WatchProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: WatchProgressEntity)

    @Query("DELETE FROM watch_progress")
    suspend fun clearAll()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY updatedAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query(
        "SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING', 'PAUSED', 'FAILED') ORDER BY createdAt DESC",
    )
    fun observeActiveQueue(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY courseName COLLATE NOCASE ASC, updatedAt DESC")
    fun observeCompletedDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE courseId = :courseId")
    fun observeDownloadsForCourse(courseId: Long): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE lectureId = :lectureId")
    suspend fun getDownloadsForLecture(lectureId: Long): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE downloadKey = :downloadKey LIMIT 1")
    suspend fun getByKey(downloadKey: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query(
        """
        UPDATE downloads 
        SET bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, status = :status, updatedAt = :updatedAt, errorMessage = NULL
        WHERE downloadKey = :downloadKey
        """,
    )
    suspend fun updateProgress(
        downloadKey: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        status: String,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status, errorMessage = :errorMessage, updatedAt = :updatedAt
        WHERE downloadKey = :downloadKey
        """,
    )
    suspend fun updateStatus(
        downloadKey: String,
        status: String,
        errorMessage: String?,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED', localFilePath = :localFilePath, subtitlePathsJson = :subtitlePathsJson,
            bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, errorMessage = NULL, updatedAt = :updatedAt
        WHERE downloadKey = :downloadKey
        """,
    )
    suspend fun markCompleted(
        downloadKey: String,
        localFilePath: String,
        subtitlePathsJson: String?,
        bytesDownloaded: Long,
        totalBytes: Long,
        updatedAt: Long,
    )

    @Query("DELETE FROM downloads WHERE downloadKey = :downloadKey")
    suspend fun deleteByKey(downloadKey: String)

    @Query("DELETE FROM downloads")
    suspend fun clearAll()
}
