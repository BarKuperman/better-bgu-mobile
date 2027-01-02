package com.betterbgu.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY fullname COLLATE NOCASE ASC")
    fun observeAllCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE isInProgress = 1 ORDER BY fullname COLLATE NOCASE ASC")
    fun observeInProgressCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE isFavourite = 1 ORDER BY fullname COLLATE NOCASE ASC")
    fun observeStarredCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE id = :courseId LIMIT 1")
    fun observeCourse(courseId: Long): Flow<CourseEntity?>

    @Query("SELECT * FROM courses WHERE id = :courseId LIMIT 1")
    suspend fun getCourseById(courseId: Long): CourseEntity?

    @Query("SELECT * FROM courses")
    suspend fun getAllCoursesOnce(): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE isFavourite = 1")
    suspend fun getStarredCoursesOnce(): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE isInProgress = 1")
    suspend fun getInProgressCoursesOnce(): List<CourseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(courses: List<CourseEntity>)

    @Query("UPDATE courses SET accentColorHex = :accentColorHex WHERE id = :courseId")
    suspend fun setAccentColor(courseId: Long, accentColorHex: String?)

    @Query("UPDATE courses SET iconKey = :iconKey WHERE id = :courseId")
    suspend fun setIconKey(courseId: Long, iconKey: String?)

    @Query(
        """
        UPDATE courses
        SET announcementsForumId = :forumId,
            announcementsForumCmId = :forumCmId,
            announcementsNumDiscussions = :numDiscussions,
            announcementsLastModified = :lastModified
        WHERE id = :courseId
        """,
    )
    suspend fun updateAnnouncementsForumMeta(
        courseId: Long,
        forumId: Long?,
        forumCmId: Long?,
        numDiscussions: Int,
        lastModified: Long,
    )

    @Query("DELETE FROM courses")
    suspend fun clearAll()
}

@Dao
interface LectureDao {
    @Query("SELECT * FROM lectures WHERE courseId = :courseId ORDER BY orderIndex ASC")
    fun observeLecturesForCourse(courseId: Long): Flow<List<LectureEntity>>

    @Query("SELECT * FROM lectures WHERE courseId = :courseId ORDER BY orderIndex ASC")
    suspend fun getLecturesForCourseOnce(courseId: Long): List<LectureEntity>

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

    @Query("SELECT lectureId FROM watch_progress WHERE isWatched = 1")
    fun observeWatchedLectureIds(): Flow<List<Long>>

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

    @Query("SELECT * FROM downloads WHERE courseId = :courseId")
    suspend fun getDownloadsForCourseOnce(courseId: Long): List<DownloadEntity>

    @Query("SELECT * FROM downloads")
    suspend fun getAllDownloadsOnce(): List<DownloadEntity>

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

@Dao
interface AnnouncementDao {
    @Query(
        """
        SELECT * FROM announcements
        WHERE courseId = :courseId
        ORDER BY MAX(latestReplyMs, createdAtEpochMs) DESC, discussionId DESC
        """,
    )
    fun observeForCourse(courseId: Long): Flow<List<AnnouncementEntity>>

    @Query("SELECT COUNT(*) FROM announcements WHERE courseId = :courseId AND isRead = 0")
    fun observeUnreadCountForCourse(courseId: Long): Flow<Int>

    @Query("SELECT * FROM announcements ORDER BY MAX(latestReplyMs, createdAtEpochMs) DESC, discussionId DESC")
    fun observeAll(): Flow<List<AnnouncementEntity>>

    @Query(
        """
        SELECT a.* FROM announcements a
        INNER JOIN courses c ON c.id = a.courseId
        WHERE c.isFavourite = 1
        ORDER BY MAX(a.latestReplyMs, a.createdAtEpochMs) DESC, a.discussionId DESC
        """,
    )
    fun observeForStarredCourses(): Flow<List<AnnouncementEntity>>

    @Query("SELECT COUNT(*) FROM announcements WHERE isRead = 0")
    fun observeTotalUnreadCount(): Flow<Int>

    @Query("SELECT * FROM announcements WHERE discussionId = :discussionId LIMIT 1")
    fun observeById(discussionId: Long): Flow<AnnouncementEntity?>

    @Query("SELECT * FROM announcements WHERE discussionId = :discussionId LIMIT 1")
    suspend fun getById(discussionId: Long): AnnouncementEntity?

    @Query("SELECT * FROM announcements WHERE courseId = :courseId")
    suspend fun getForCourseOnce(courseId: Long): List<AnnouncementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(announcements: List<AnnouncementEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(announcement: AnnouncementEntity)

    @Query("UPDATE announcements SET isRead = 1, hasNotified = 1, readReplyCount = replyCount, readReplyMs = latestReplyMs, replyAlert = 0 WHERE discussionId = :discussionId")
    suspend fun markRead(discussionId: Long)

    @Query("UPDATE announcements SET isRead = 1, hasNotified = 1, readReplyCount = replyCount, readReplyMs = latestReplyMs, replyAlert = 0 WHERE courseId = :courseId")
    suspend fun markAllReadForCourse(courseId: Long)

    @Query("UPDATE announcements SET isRead = 1, hasNotified = 1, readReplyCount = replyCount, readReplyMs = latestReplyMs, replyAlert = 0")
    suspend fun markAllRead()

    @Query("SELECT * FROM announcements WHERE isRead = 0 AND hasNotified = 0")
    suspend fun pending(): List<AnnouncementEntity>

    @Query("UPDATE announcements SET hasNotified = 1 WHERE discussionId = :id AND activityVersion = :version")
    suspend fun markNotified(id: Long, version: Long)

    @Query("DELETE FROM announcements")
    suspend fun clearAll()
}

@Dao
interface ApiErrorLogDao {
    @Query("SELECT * FROM api_error_logs ORDER BY timestampMs DESC, id DESC")
    fun observeLogs(): Flow<List<ApiErrorLogEntity>>

    @Query("SELECT COUNT(*) FROM api_error_logs")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ApiErrorLogEntity)

    @Query(
        """
        DELETE FROM api_error_logs
        WHERE id NOT IN (
            SELECT id FROM api_error_logs ORDER BY timestampMs DESC, id DESC LIMIT :maxRows
        )
        """,
    )
    suspend fun pruneToLimit(maxRows: Int = 100)

    @Transaction
    suspend fun insertAndPrune(log: ApiErrorLogEntity, maxRows: Int = 100) {
        insert(log)
        pruneToLimit(maxRows)
    }

    @Query("DELETE FROM api_error_logs")
    suspend fun clearAll()
}

@Dao
interface CourseFileDao {
    @Query(
        """
        SELECT * FROM course_files
        WHERE courseId = :courseId
        ORDER BY sectionIndex ASC, moduleId ASC, folderSubpath ASC, filename ASC
        """,
    )
    fun observeByCourse(courseId: Long): Flow<List<CourseFileEntity>>

    @Query(
        """
        SELECT * FROM course_files
        WHERE downloadStatus = 'DOWNLOADED' AND localPath IS NOT NULL
        ORDER BY courseName ASC, sectionIndex ASC, filename ASC
        """,
    )
    fun observeAllDownloaded(): Flow<List<CourseFileEntity>>

    @Query("SELECT * FROM course_files WHERE courseId = :courseId")
    suspend fun getByCourseOnce(courseId: Long): List<CourseFileEntity>

    @Query("SELECT * FROM course_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CourseFileEntity?

    // A renamed resource can leave an older offline copy under the same module ID.
    @Query("SELECT * FROM course_files WHERE moduleId = :cmId AND itemType = 'FILE' ORDER BY lastSyncedAt DESC LIMIT 1")
    suspend fun getResourceByCmId(cmId: Long): CourseFileEntity?

    @Query("UPDATE course_files SET localPath = :newPath WHERE id = :id AND localPath = :oldPath")
    suspend fun migrateLocalPath(id: String, oldPath: String, newPath: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(files: List<CourseFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: CourseFileEntity)

    @Query(
        """
        UPDATE course_files
        SET localPath = :localPath,
            downloadedModifiedAtMs = :downloadedModifiedAtMs,
            downloadStatus = :downloadStatus,
            fileSizeBytes = CASE WHEN :fileSizeBytes > 0 THEN :fileSizeBytes ELSE fileSizeBytes END
        WHERE id = :id
        """,
    )
    suspend fun updateDownloadState(
        id: String,
        localPath: String?,
        downloadedModifiedAtMs: Long,
        downloadStatus: String,
        fileSizeBytes: Long,
    )

    @Query(
        """
        UPDATE course_files
        SET localPath = NULL,
            downloadedModifiedAtMs = 0,
            downloadStatus = 'NOT_DOWNLOADED'
        WHERE courseId = :courseId
        """,
    )
    suspend fun resetDownloadStateForCourse(courseId: Long)

    @Query(
        """
        UPDATE course_files
        SET localPath = NULL,
            downloadedModifiedAtMs = 0,
            downloadStatus = 'NOT_DOWNLOADED'
        """,
    )
    suspend fun resetAllDownloadStates()

    @Query("DELETE FROM course_files WHERE courseId = :courseId AND id IN (:ids)")
    suspend fun deleteByIds(courseId: Long, ids: List<String>)

    @Query("DELETE FROM course_files")
    suspend fun clearAll()
}

@Dao
interface CourseForumDao {
    @Query(
        """
        SELECT * FROM course_forums
        WHERE courseId = :courseId
        ORDER BY cmId ASC, forumId ASC
        """,
    )
    fun observeByCourse(courseId: Long): Flow<List<CourseForumEntity>>

    @Query("SELECT * FROM course_forums WHERE forumId = :forumId LIMIT 1")
    fun observeById(forumId: Long): Flow<CourseForumEntity?>

    @Query("SELECT * FROM course_forums WHERE forumId = :forumId LIMIT 1")
    suspend fun getById(forumId: Long): CourseForumEntity?

    @Query("SELECT * FROM course_forums WHERE courseId = :courseId")
    suspend fun getByCourseOnce(courseId: Long): List<CourseForumEntity>

    @Query("SELECT * FROM course_forums WHERE notifyMode != 'OFF'")
    suspend fun getWatchedForumsOnce(): List<CourseForumEntity>

    @Query("SELECT COUNT(*) FROM course_forums WHERE notifyMode != 'OFF'")
    suspend fun getWatchedForumCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(forums: List<CourseForumEntity>)

    @Query("UPDATE course_forums SET notifyMode = :notifyMode WHERE forumId = :forumId")
    suspend fun updateNotifyMode(forumId: Long, notifyMode: String)

    @Query(
        """
        UPDATE course_forums
        SET numDiscussions = :numDiscussions,
            timeModifiedSec = :timeModifiedSec,
            lastSyncedAt = :lastSyncedAt
        WHERE forumId = :forumId
        """,
    )
    suspend fun updateMeta(
        forumId: Long,
        numDiscussions: Int,
        timeModifiedSec: Long,
        lastSyncedAt: Long,
    )

    @Query("DELETE FROM course_forums WHERE courseId = :courseId AND forumId NOT IN (:keepIds)")
    suspend fun deleteMissingForCourse(courseId: Long, keepIds: List<Long>)

    @Query("DELETE FROM course_forums WHERE courseId = :courseId")
    suspend fun deleteAllForCourse(courseId: Long)

    @Query("DELETE FROM course_forums")
    suspend fun clearAll()
}

@Dao
interface ForumDiscussionDao {
    @Query(
        """
        SELECT * FROM forum_discussions
        WHERE forumId = :forumId
        ORDER BY isPinned DESC, modifiedAtEpochMs DESC, discussionId DESC
        """,
    )
    fun observeByForum(forumId: Long): Flow<List<ForumDiscussionEntity>>

    @Query("SELECT * FROM forum_discussions WHERE discussionId = :discussionId LIMIT 1")
    fun observeById(discussionId: Long): Flow<ForumDiscussionEntity?>

    @Query("SELECT * FROM forum_discussions WHERE discussionId = :discussionId LIMIT 1")
    suspend fun getById(discussionId: Long): ForumDiscussionEntity?

    @Query("SELECT * FROM forum_discussions WHERE forumId = :forumId")
    suspend fun getByForumOnce(forumId: Long): List<ForumDiscussionEntity>

    @Query(
        """
        SELECT d.* FROM forum_discussions d
        LEFT JOIN course_forums f ON f.forumId = d.forumId
        WHERE d.watchReplies = 1 OR d.hasUnreadActivity = 1 OR (f.notifyMode IS NOT NULL AND f.notifyMode != 'OFF')
        ORDER BY d.hasUnreadActivity DESC, d.modifiedAtEpochMs DESC, d.discussionId DESC
        LIMIT 120
        """,
    )
    fun observeWatchedActivity(): Flow<List<ForumDiscussionEntity>>

    @Query("SELECT COUNT(*) FROM forum_discussions WHERE hasUnreadActivity = 1")
    fun observeUnreadWatchedActivityCount(): Flow<Int>

    @Query("SELECT * FROM forum_discussions WHERE watchReplies = 1")
    suspend fun getWatchedThreadsOnce(): List<ForumDiscussionEntity>

    @Query("SELECT COUNT(*) FROM forum_discussions WHERE watchReplies = 1")
    suspend fun getWatchedThreadCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(discussions: List<ForumDiscussionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(discussion: ForumDiscussionEntity)

    @Query(
        """
        UPDATE forum_discussions
        SET watchReplies = :watchReplies,
            lastNotifiedReplyCount = :baselineReplyCount,
            lastNotifiedModifiedAtMs = :baselineModifiedAtMs
        WHERE discussionId = :discussionId
        """,
    )
    suspend fun updateWatchReplies(
        discussionId: Long,
        watchReplies: Boolean,
        baselineReplyCount: Int,
        baselineModifiedAtMs: Long,
    )

    @Query(
        """
        UPDATE forum_discussions
        SET hasUnreadActivity = 0,
            lastNotifiedReplyCount = replyCount,
            lastNotifiedModifiedAtMs = modifiedAtEpochMs
        WHERE discussionId = :discussionId
        """,
    )
    suspend fun markActivityRead(discussionId: Long)

    @Query(
        """
        UPDATE forum_discussions
        SET hasUnreadActivity = 0,
            lastNotifiedReplyCount = replyCount,
            lastNotifiedModifiedAtMs = modifiedAtEpochMs
        WHERE hasUnreadActivity = 1
        """,
    )
    suspend fun markAllWatchedActivityRead()

    @Query("DELETE FROM forum_discussions")
    suspend fun clearAll()
}

@Dao
interface AssignmentDao {
    @Query(
        """
        SELECT * FROM assignments
        WHERE courseId = :courseId
        ORDER BY CASE WHEN dueDateMs > 0 OR extensionDueDateMs > 0 THEN 0 ELSE 1 END ASC,
                 CASE WHEN extensionDueDateMs > 0 THEN extensionDueDateMs ELSE dueDateMs END ASC,
                 name ASC
        """,
    )
    fun observeByCourse(courseId: Long): Flow<List<AssignmentEntity>>

    @Query(
        """
        SELECT * FROM assignments
        ORDER BY CASE WHEN dueDateMs > 0 OR extensionDueDateMs > 0 THEN 0 ELSE 1 END ASC,
                 CASE WHEN extensionDueDateMs > 0 THEN extensionDueDateMs ELSE dueDateMs END ASC,
                 name ASC
        """,
    )
    fun observeAll(): Flow<List<AssignmentEntity>>

    @Query("SELECT * FROM assignments WHERE assignId = :assignId LIMIT 1")
    fun observeById(assignId: Long): Flow<AssignmentEntity?>

    @Query("SELECT * FROM assignments WHERE assignId = :assignId LIMIT 1")
    suspend fun getById(assignId: Long): AssignmentEntity?

    @Query("SELECT assignId FROM assignments WHERE cmId = :cmId LIMIT 1")
    suspend fun getIdByCmId(cmId: Long): Long?

    @Query("SELECT * FROM assignments WHERE courseId = :courseId")
    suspend fun getByCourseOnce(courseId: Long): List<AssignmentEntity>

    @Query("SELECT * FROM assignments")
    suspend fun getAllOnce(): List<AssignmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AssignmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: AssignmentEntity)

    @Query("UPDATE assignments SET lastRemindedDueMs = :dueMs WHERE assignId = :assignId")
    suspend fun markReminded(assignId: Long, dueMs: Long)

    @Query("UPDATE assignments SET isMuted = :muted WHERE assignId = :assignId")
    suspend fun setMuted(assignId: Long, muted: Boolean)

    @Query("DELETE FROM assignments WHERE courseId = :courseId AND assignId NOT IN (:keepIds)")
    suspend fun deleteMissingForCourse(courseId: Long, keepIds: List<Long>)

    @Query("DELETE FROM assignments WHERE courseId = :courseId")
    suspend fun deleteAllForCourse(courseId: Long)

    @Query("DELETE FROM assignments")
    suspend fun clearAll()
}

@Dao
interface CourseGradeDao {
    @Query(
        """
        SELECT * FROM course_grade_items
        WHERE courseId = :courseId
        ORDER BY sortOrder ASC
        """,
    )
    fun observeItemsByCourse(courseId: Long): Flow<List<CourseGradeItemEntity>>

    @Query("SELECT * FROM course_grade_items WHERE courseId = :courseId ORDER BY sortOrder ASC")
    suspend fun getItemsByCourseOnce(courseId: Long): List<CourseGradeItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<CourseGradeItemEntity>)

    @Query("DELETE FROM course_grade_items WHERE courseId = :courseId")
    suspend fun deleteItemsForCourse(courseId: Long)

    @Query("SELECT * FROM course_grade_summaries ORDER BY courseName ASC")
    fun observeAllSummaries(): Flow<List<CourseGradeSummaryEntity>>

    @Query("SELECT * FROM course_grade_summaries WHERE courseId = :courseId LIMIT 1")
    fun observeSummaryByCourse(courseId: Long): Flow<CourseGradeSummaryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummaries(summaries: List<CourseGradeSummaryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummary(summary: CourseGradeSummaryEntity)

    @Query("DELETE FROM course_grade_summaries WHERE courseId = :courseId")
    suspend fun deleteSummaryForCourse(courseId: Long)

    @Query("DELETE FROM course_grade_items")
    suspend fun clearAllItems()

    @Query("DELETE FROM course_grade_summaries")
    suspend fun clearAllSummaries()
}

@Dao
interface WatchlistDao {
    @Query(
        """
        SELECT
            l.id AS lectureId,
            l.courseId AS courseId,
            l.title AS lectureTitle,
            COALESCE(c.fullname, '') AS courseName,
            c.accentColorHex AS courseAccentColorHex,
            l.lecturer AS lecturer,
            l.groupName AS groupName,
            l.durationText AS durationText,
            l.createdDateText AS createdDateText,
            l.thumbnailUrl AS thumbnailUrl,
            l.viewUrl AS viewUrl,
            l.isDualStream AS isDualStream,
            COALESCE(wp.positionMs, 0) AS positionMs,
            COALESCE(wp.durationMs, 0) AS durationMs,
            COALESCE(wp.isWatched, 0) AS isWatched,
            w.addedAtMs AS addedAtMs
        FROM video_watchlist w
        INNER JOIN lectures l ON l.id = w.lectureId
        LEFT JOIN courses c ON c.id = l.courseId
        LEFT JOIN watch_progress wp ON wp.lectureId = l.id
        ORDER BY w.addedAtMs DESC
        """,
    )
    fun observeAllItems(): Flow<List<WatchlistVideoItem>>

    @Query(
        """
        SELECT COUNT(*)
        FROM video_watchlist w
        INNER JOIN lectures l ON l.id = w.lectureId
        """,
    )
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT lectureId FROM video_watchlist WHERE courseId = :courseId")
    fun observeLectureIdsForCourse(courseId: Long): Flow<List<Long>>

    @Query("SELECT EXISTS(SELECT 1 FROM video_watchlist WHERE lectureId = :lectureId)")
    suspend fun isInWatchlist(lectureId: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WatchlistEntity)

    @Query("DELETE FROM video_watchlist WHERE lectureId = :lectureId")
    suspend fun remove(lectureId: Long)

    @Query("DELETE FROM video_watchlist")
    suspend fun clearAll()
}

@Dao
interface CourseSectionSyncDao {
    @Query("SELECT lastSyncedAtMs FROM course_section_sync WHERE `key` = :key LIMIT 1")
    suspend fun getLastSyncedAt(key: String): Long?

    @Query("SELECT lastSyncedAtMs FROM course_section_sync WHERE `key` = :key LIMIT 1")
    fun observeLastSyncedAt(key: String): Flow<Long?>

    @Query("SELECT * FROM course_section_sync WHERE courseId = :courseId")
    fun observeByCourse(courseId: Long): Flow<List<CourseSectionSyncEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: CourseSectionSyncEntity)

    @Query("DELETE FROM course_section_sync")
    suspend fun clearAll()
}

@Dao
interface CoursePageDao {
    @Query(
        """
        SELECT * FROM course_page_sections
        WHERE courseId = :courseId
        ORDER BY sortOrder ASC, sectionNumber ASC
        """,
    )
    fun observeSectionsByCourse(courseId: Long): Flow<List<CoursePageSectionEntity>>

    @Query(
        """
        SELECT * FROM course_page_modules
        WHERE courseId = :courseId
        ORDER BY sortOrder ASC, cmId ASC
        """,
    )
    fun observeModulesByCourse(courseId: Long): Flow<List<CoursePageModuleEntity>>

    @Query("SELECT * FROM course_page_modules WHERE courseId = :courseId AND cmId = :cmId LIMIT 1")
    fun observeModuleByCmId(courseId: Long, cmId: Long): Flow<CoursePageModuleEntity?>

    @Query("SELECT * FROM course_page_modules WHERE courseId = :courseId")
    suspend fun getModulesByCourseOnce(courseId: Long): List<CoursePageModuleEntity>

    @Query("SELECT * FROM course_page_modules WHERE courseId = :courseId AND cmId = :cmId LIMIT 1")
    suspend fun getModuleByCmIdOnce(courseId: Long, cmId: Long): CoursePageModuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSections(sections: List<CoursePageSectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModules(modules: List<CoursePageModuleEntity>)

    @Query("UPDATE course_page_modules SET pageContentHtml = :html, lastSyncedAt = :syncedAt WHERE id = :id")
    suspend fun updatePageContentHtml(id: String, html: String, syncedAt: Long)

    @Query("DELETE FROM course_page_sections WHERE courseId = :courseId")
    suspend fun deleteSectionsForCourse(courseId: Long)

    @Query("DELETE FROM course_page_modules WHERE courseId = :courseId")
    suspend fun deleteModulesForCourse(courseId: Long)

    @Query("DELETE FROM course_page_sections")
    suspend fun clearAllSections()

    @Query("DELETE FROM course_page_modules")
    suspend fun clearAllModules()
}

@Dao
interface QuizDao {
    @Query(
        """
        SELECT * FROM quizzes
        WHERE courseId = :courseId
        ORDER BY
            CASE WHEN hasInProgressAttempt = 1 THEN 0 ELSE 1 END ASC,
            CASE WHEN timeCloseMs > 0 THEN 0 ELSE 1 END ASC,
            timeCloseMs ASC,
            quizId ASC
        """,
    )
    fun observeByCourse(courseId: Long): Flow<List<QuizEntity>>

    @Query(
        """
        SELECT * FROM quizzes
        ORDER BY
            CASE WHEN timeCloseMs > 0 THEN 0 ELSE 1 END ASC,
            timeCloseMs ASC,
            quizId ASC
        """,
    )
    fun observeAll(): Flow<List<QuizEntity>>

    @Query("SELECT * FROM quizzes WHERE quizId = :quizId LIMIT 1")
    fun observeById(quizId: Long): Flow<QuizEntity?>

    @Query("SELECT * FROM quizzes WHERE cmId = :cmId LIMIT 1")
    fun observeByCmId(cmId: Long): Flow<QuizEntity?>

    @Query("SELECT * FROM quizzes WHERE courseId = :courseId")
    suspend fun getByCourseOnce(courseId: Long): List<QuizEntity>

    @Query("SELECT * FROM quizzes")
    suspend fun getAllOnce(): List<QuizEntity>

    @Query("SELECT * FROM quizzes WHERE quizId = :quizId LIMIT 1")
    suspend fun getById(quizId: Long): QuizEntity?

    @Query("SELECT * FROM quizzes WHERE cmId = :cmId LIMIT 1")
    suspend fun getByCmId(cmId: Long): QuizEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(quizzes: List<QuizEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(quiz: QuizEntity)

    @Query("UPDATE quizzes SET isMuted = :isMuted WHERE quizId = :quizId")
    suspend fun setMuted(quizId: Long, isMuted: Boolean)

    @Query("UPDATE quizzes SET lastRemindedCloseMs = :closeMs WHERE quizId = :quizId")
    suspend fun markReminded(quizId: Long, closeMs: Long)

    @Query("DELETE FROM quizzes WHERE courseId = :courseId AND quizId NOT IN (:keepIds)")
    suspend fun deleteMissingForCourse(courseId: Long, keepIds: List<Long>)

    @Query("DELETE FROM quizzes WHERE courseId = :courseId")
    suspend fun deleteAllForCourse(courseId: Long)

    @Query("DELETE FROM quizzes")
    suspend fun clearAll()

    @Query("SELECT * FROM quiz_attempt_details WHERE attemptId = :attemptId LIMIT 1")
    fun observeAttemptDetail(attemptId: Long): Flow<QuizAttemptDetailEntity?>

    @Query("SELECT * FROM quiz_attempt_details WHERE quizId = :quizId")
    fun observeAttemptDetailsForQuiz(quizId: Long): Flow<List<QuizAttemptDetailEntity>>

    @Query("SELECT * FROM quiz_attempt_details WHERE attemptId = :attemptId LIMIT 1")
    suspend fun getAttemptDetail(attemptId: Long): QuizAttemptDetailEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttemptDetail(detail: QuizAttemptDetailEntity)

    @Query("DELETE FROM quiz_attempt_details WHERE quizId = :quizId")
    suspend fun deleteAttemptDetailsForQuiz(quizId: Long)

    @Query("DELETE FROM quiz_attempt_details")
    suspend fun clearAllAttemptDetails()
}

@Dao
interface ZoomMeetingDao {
    @Query(
        """
        SELECT * FROM zoom_meetings
        WHERE courseId = :courseId
        ORDER BY
            CASE WHEN startTimeEpochMs > 0 THEN 0 ELSE 1 END ASC,
            startTimeEpochMs ASC,
            cmId ASC,
            sortOrder ASC
        """,
    )
    fun observeByCourse(courseId: Long): Flow<List<ZoomMeetingEntity>>

    @Query("SELECT * FROM zoom_meetings WHERE courseId = :courseId")
    suspend fun getByCourseOnce(courseId: Long): List<ZoomMeetingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(meetings: List<ZoomMeetingEntity>)

    @Query("DELETE FROM zoom_meetings WHERE courseId = :courseId")
    suspend fun deleteAllForCourse(courseId: Long)

    @Query("DELETE FROM zoom_meetings")
    suspend fun clearAll()
}

@Dao
interface ExamDao {
    @Query("SELECT * FROM exam_records ORDER BY semesterOrder ASC, rowOrder ASC, courseNumber ASC")
    fun observeAll(): Flow<List<ExamRecordEntity>>

    @Query("SELECT * FROM exam_records ORDER BY semesterOrder ASC, rowOrder ASC, courseNumber ASC")
    suspend fun getAllOnce(): List<ExamRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<ExamRecordEntity>)

    @Query("UPDATE exam_records SET localPdfPath = :localPdfPath WHERE id = :examId")
    suspend fun updateLocalPdfPath(examId: String, localPdfPath: String?)

    @Query("UPDATE exam_records SET localPdfPath = NULL")
    suspend fun clearAllLocalPdfPaths()

    @Query("DELETE FROM exam_records")
    suspend fun clearAll()
}

@Dao
interface Bgu4uDao {
    @Query("SELECT * FROM bgu4u_transcript_summary ORDER BY degreeCode ASC LIMIT 1")
    fun observePrimarySummary(): Flow<Bgu4uTranscriptSummaryEntity?>

    @Query("SELECT * FROM bgu4u_transcript_summary ORDER BY degreeCode ASC LIMIT 1")
    suspend fun getPrimarySummaryOnce(): Bgu4uTranscriptSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummary(summary: Bgu4uTranscriptSummaryEntity)

    @Query("DELETE FROM bgu4u_transcript_summary")
    suspend fun clearSummaries()

    @Query("SELECT * FROM bgu4u_course_records ORDER BY year DESC, semester DESC, rowOrder ASC, courseCode ASC")
    fun observeAllCourses(): Flow<List<Bgu4uCourseRecordEntity>>

    @Query("SELECT * FROM bgu4u_course_records ORDER BY year DESC, semester DESC, rowOrder ASC, courseCode ASC")
    suspend fun getAllCoursesOnce(): List<Bgu4uCourseRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllCourses(courses: List<Bgu4uCourseRecordEntity>)

    @Query("DELETE FROM bgu4u_course_records")
    suspend fun clearCourses()

    @Query(
        """
        SELECT * FROM bgu4u_grade_distributions
        WHERE courseCode = :courseCode AND year = :year AND semester = :semester
        ORDER BY kind ASC
        """,
    )
    fun observeDistributionsForCourse(
        courseCode: String,
        year: Int,
        semester: Int,
    ): Flow<List<Bgu4uGradeDistributionEntity>>

    @Query("SELECT * FROM bgu4u_grade_distributions WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getDistribution(cacheKey: String): Bgu4uGradeDistributionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDistribution(distribution: Bgu4uGradeDistributionEntity)

    @Query(
        """
        DELETE FROM bgu4u_grade_distributions
        WHERE courseCode = :courseCode AND year = :year AND semester = :semester
        """,
    )
    suspend fun deleteDistributionsForCourseTerm(
        courseCode: String,
        year: Int,
        semester: Int,
    )

    @Query("UPDATE bgu4u_grade_distributions SET localPdfPath = NULL")
    suspend fun clearAllDistributionPdfPaths()

    @Query("DELETE FROM bgu4u_grade_distributions")
    suspend fun clearDistributions()
}

@Dao
interface MobittiDao {
    @Query(
        """
        SELECT * FROM mobitti_exams
        ORDER BY CASE WHEN examDateEpochDay IS NULL THEN 1 ELSE 0 END ASC,
                 examDateEpochDay ASC,
                 CASE WHEN startTime IS NULL THEN 1 ELSE 0 END ASC,
                 startTime ASC,
                 courseName ASC
        """,
    )
    fun observeAllExams(): Flow<List<MobittiExamEntity>>

    @Query("SELECT * FROM mobitti_exams")
    suspend fun getAllExamsOnce(): List<MobittiExamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllExams(exams: List<MobittiExamEntity>)

    @Query("DELETE FROM mobitti_exams")
    suspend fun clearExams()

    @Query(
        """
        SELECT * FROM mobitti_messages
        ORDER BY isPinned DESC, sentAtEpochMs DESC, messageId DESC
        """,
    )
    fun observeAllMessages(): Flow<List<MobittiMessageEntity>>

    @Query("SELECT * FROM mobitti_messages WHERE messageId = :messageId LIMIT 1")
    fun observeMessageById(messageId: String): Flow<MobittiMessageEntity?>

    @Query("SELECT COUNT(*) FROM mobitti_messages WHERE isRead = 0")
    fun observeUnreadMessagesCount(): Flow<Int>

    @Query("SELECT * FROM mobitti_messages")
    suspend fun getAllMessagesOnce(): List<MobittiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllMessages(messages: List<MobittiMessageEntity>)

    @Query("UPDATE mobitti_messages SET isRead = 1 WHERE messageId = :messageId")
    suspend fun markMessageRead(messageId: String)

    @Query("UPDATE mobitti_messages SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllMessagesRead()

    @Query("DELETE FROM mobitti_messages WHERE messageId NOT IN (:keepIds)")
    suspend fun deleteMissingMessages(keepIds: List<String>)

    @Query("DELETE FROM mobitti_messages")
    suspend fun clearMessages()
}

@Dao
interface WhatIfDao {
    @Query("SELECT * FROM what_if_course_overrides")
    fun observeAllOverrides(): Flow<List<WhatIfCourseOverrideEntity>>

    @Query("SELECT * FROM what_if_course_overrides")
    suspend fun getAllOverridesOnce(): List<WhatIfCourseOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(override: WhatIfCourseOverrideEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllOverrides(overrides: List<WhatIfCourseOverrideEntity>)

    @Query("DELETE FROM what_if_course_overrides WHERE bgu4uRecordId = :bgu4uRecordId")
    suspend fun deleteOverride(bgu4uRecordId: String)

    @Query("DELETE FROM what_if_course_overrides")
    suspend fun clearOverrides()

    @Query("SELECT * FROM what_if_custom_courses ORDER BY year DESC, semester DESC, createdAt DESC, id ASC")
    fun observeAllCustomCourses(): Flow<List<WhatIfCustomCourseEntity>>

    @Query("SELECT * FROM what_if_custom_courses ORDER BY year DESC, semester DESC, createdAt DESC, id ASC")
    suspend fun getAllCustomCoursesOnce(): List<WhatIfCustomCourseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomCourse(course: WhatIfCustomCourseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllCustomCourses(courses: List<WhatIfCustomCourseEntity>)

    @Query("DELETE FROM what_if_custom_courses WHERE id = :id")
    suspend fun deleteCustomCourse(id: String)

    @Query("DELETE FROM what_if_custom_courses")
    suspend fun clearCustomCourses()
}

@Dao
interface CourseSyllabusDao {
    @Query("SELECT * FROM course_syllabi WHERE courseId = :courseId LIMIT 1")
    fun observeByCourse(courseId: Long): Flow<CourseSyllabusEntity?>

    @Query("SELECT * FROM course_syllabi WHERE courseId = :courseId LIMIT 1")
    suspend fun getByCourseOnce(courseId: Long): CourseSyllabusEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CourseSyllabusEntity)

    @Query("UPDATE course_syllabi SET activeLanguageState = :languageState WHERE courseId = :courseId")
    suspend fun updateActiveLanguageState(courseId: Long, languageState: Int)

    @Query("DELETE FROM course_syllabi WHERE courseId = :courseId")
    suspend fun deleteForCourse(courseId: Long)

    @Query("DELETE FROM course_syllabi")
    suspend fun clearAll()
}





