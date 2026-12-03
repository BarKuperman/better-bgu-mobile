package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.WatchProgressEntity
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.AnnouncementReply
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.MoodleApiClient
import com.betterbgu.app.core.network.ParsedAnnouncement
import com.betterbgu.app.core.network.ResolvedVideoSources
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object WatchProgressRules {
    const val CONTINUE_WATCHING_MIN_POSITION_MS = 15_000L
    const val AUTO_WATCHED_RATIO = 0.90
    const val LONG_LECTURE_MIN_DURATION_MS = 10 * 60_000L
    const val REMAINING_THRESHOLD_MS = 5 * 60_000L

    fun shouldAutoMarkWatched(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || positionMs <= 0L) return false
        if (positionMs.toDouble() >= durationMs.toDouble() * AUTO_WATCHED_RATIO) return true
        if (durationMs > LONG_LECTURE_MIN_DURATION_MS && (durationMs - positionMs) <= REMAINING_THRESHOLD_MS) {
            return true
        }
        return false
    }
}

data class AnnouncementMergeOutput(
    val mergedEntities: List<AnnouncementEntity>,
    val newlyNotifiable: List<AnnouncementEntity>,
)

/**
 * Pure Kotlin announcement merge & anti-spam notification diff engine:
 * - First sync for a course seeds existing announcements with `hasNotified = true` (zero notification flood).
 * - Preserves local `isRead`, `hasNotified`, and already-fetched `bodyHtml`/`attachmentsJson`/`repliesJson`.
 * - Subsequent syncs mark brand-new `discussionId`s as unread (`isRead = false`) and return them for notification.
 */
object AnnouncementDiffRules {
    private val json = Json { ignoreUnknownKeys = true }

    fun merge(
        existing: List<AnnouncementEntity>,
        fetched: List<ParsedAnnouncement>,
        courseName: String,
        nowMs: Long,
        isBackgroundSync: Boolean,
    ): AnnouncementMergeOutput {
        val existingById = existing.associateBy { it.discussionId }
        val isInitialSeed = existing.isEmpty()
        val merged = mutableListOf<AnnouncementEntity>()
        val newlyNotifiable = mutableListOf<AnnouncementEntity>()

        for (item in fetched) {
            val prev = existingById[item.discussionId]
            val bodyHtml = item.bodyHtml?.takeIf { it.isNotBlank() } ?: prev?.bodyHtml
            val bodyPreview = item.bodyPreview.takeIf { it.isNotBlank() } ?: prev?.bodyPreview.orEmpty()
            val attachmentsJson = if (item.attachments.isNotEmpty()) {
                json.encodeToString(item.attachments)
            } else {
                prev?.attachmentsJson
            }
            val repliesJson = if (prev != null && prev.replyCount == item.replyCount) {
                prev.repliesJson
            } else {
                prev?.repliesJson
            }

            val isRead = when {
                prev != null -> prev.isRead
                isInitialSeed && isBackgroundSync -> true
                else -> false
            }

            val hasNotified = when {
                prev != null -> prev.hasNotified
                isInitialSeed -> true
                else -> false
            }

            val entity = AnnouncementEntity(
                discussionId = item.discussionId,
                courseId = item.courseId,
                courseName = courseName.ifBlank { prev?.courseName.orEmpty() },
                forumId = if (item.forumId > 0L) item.forumId else (prev?.forumId ?: 0L),
                forumCmId = if (item.forumCmId > 0L) item.forumCmId else (prev?.forumCmId ?: 0L),
                subject = item.subject,
                authorName = item.authorName.ifBlank { prev?.authorName.orEmpty() },
                authorAvatarUrl = item.authorAvatarUrl ?: prev?.authorAvatarUrl,
                createdText = item.createdText.ifBlank { prev?.createdText.orEmpty() },
                createdAtEpochMs = if (item.createdAtEpochMs > 0L) item.createdAtEpochMs else (prev?.createdAtEpochMs ?: 0L),
                modifiedAtEpochMs = if (item.modifiedAtEpochMs > 0L) item.modifiedAtEpochMs else (prev?.modifiedAtEpochMs ?: 0L),
                replyCount = item.replyCount,
                isPinned = item.isPinned,
                isLocked = item.isLocked,
                discussionUrl = item.discussionUrl.ifBlank { prev?.discussionUrl.orEmpty() },
                bodyHtml = bodyHtml,
                bodyPreview = bodyPreview,
                attachmentsJson = attachmentsJson,
                repliesJson = repliesJson,
                isRead = isRead,
                hasNotified = hasNotified,
                lastSyncedAt = nowMs,
            )
            merged.add(entity)
            if (!hasNotified) {
                newlyNotifiable.add(entity)
            }
        }

        return AnnouncementMergeOutput(
            mergedEntities = merged,
            newlyNotifiable = newlyNotifiable,
        )
    }

    fun parseAttachments(rawJson: String?): List<AnnouncementAttachment> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AnnouncementAttachment>>(rawJson) }
            .getOrDefault(emptyList())
    }

    fun parseReplies(rawJson: String?): List<AnnouncementReply> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AnnouncementReply>>(rawJson) }
            .getOrDefault(emptyList())
    }
}

class MoodleRepository(
    private val database: AppDatabase,
    private val apiClient: MoodleApiClient,
) {
    private val courseDao = database.courseDao()
    private val lectureDao = database.lectureDao()
    private val watchProgressDao = database.watchProgressDao()
    private val downloadDao = database.downloadDao()
    private val announcementDao = database.announcementDao()
    private val courseFileDao = database.courseFileDao()
    private val json = Json { ignoreUnknownKeys = true }

    fun observeCourses(classification: CourseClassification): Flow<List<CourseEntity>> {
        return when (classification) {
            CourseClassification.IN_PROGRESS -> courseDao.observeInProgressCourses()
            CourseClassification.FAVOURITES -> courseDao.observeStarredCourses()
            CourseClassification.ALL -> courseDao.observeAllCourses()
        }
    }

    fun observeCourse(courseId: Long): Flow<CourseEntity?> = courseDao.observeCourse(courseId)

    suspend fun getCourse(courseId: Long): CourseEntity? = courseDao.getCourseById(courseId)

    fun observeContinueWatching(): Flow<List<ContinueWatchingItem>> = lectureDao.observeContinueWatching()

    fun observeLecturesForCourse(courseId: Long): Flow<List<LectureEntity>> =
        lectureDao.observeLecturesForCourse(courseId)

    fun observeWatchProgressForCourse(courseId: Long): Flow<List<WatchProgressEntity>> =
        watchProgressDao.observeProgressForCourse(courseId)

    fun observeWatchProgress(lectureId: Long): Flow<WatchProgressEntity?> =
        watchProgressDao.observeProgress(lectureId)

    suspend fun getWatchProgress(lectureId: Long): WatchProgressEntity? =
        watchProgressDao.getProgress(lectureId)

    suspend fun getLecture(lectureId: Long): LectureEntity? = lectureDao.getLectureById(lectureId)

    fun observeAnnouncementsForCourse(courseId: Long): Flow<List<AnnouncementEntity>> =
        announcementDao.observeForCourse(courseId)

    fun observeUnreadAnnouncementsForCourse(courseId: Long): Flow<Int> =
        announcementDao.observeUnreadCountForCourse(courseId)

    fun observeAllAnnouncements(): Flow<List<AnnouncementEntity>> =
        announcementDao.observeAll()

    fun observeStarredCourseAnnouncements(): Flow<List<AnnouncementEntity>> =
        announcementDao.observeForStarredCourses()

    fun observeTotalUnreadAnnouncements(): Flow<Int> =
        announcementDao.observeTotalUnreadCount()

    fun observeAnnouncement(discussionId: Long): Flow<AnnouncementEntity?> =
        announcementDao.observeById(discussionId)

    suspend fun refreshCourses(classification: CourseClassification): Result<List<CourseEntity>> {
        return runCatching {
            val remote = apiClient.fetchCourses(classification)
            val existingById = courseDao.getAllCoursesOnce().associateBy { it.id }
            val now = System.currentTimeMillis()
            val remoteIds = remote.map { it.id }.toSet()

            val updatedList = mutableListOf<CourseEntity>()

            for (course in remote) {
                val existing = existingById[course.id]
                val teachersText = if (course.teachers.isNotEmpty()) {
                    course.teachers.joinToString(", ")
                } else {
                    existing?.teachers.orEmpty()
                }
                val isInProgress = when (classification) {
                    CourseClassification.IN_PROGRESS -> true
                    else -> existing?.isInProgress ?: false
                }
                val isFavourite = when (classification) {
                    CourseClassification.FAVOURITES -> true
                    else -> course.isFavourite
                }

                updatedList.add(
                    CourseEntity(
                        id = course.id,
                        fullname = course.fullname,
                        shortname = course.shortname,
                        courseCategory = course.courseCategory,
                        viewUrl = course.viewUrl,
                        courseImage = course.courseImage,
                        isFavourite = isFavourite,
                        isInProgress = isInProgress,
                        isPinned = existing?.isPinned ?: false,
                        teachers = teachersText,
                        startDate = course.startDate,
                        endDate = course.endDate,
                        visible = course.visible,
                        lastSyncedAt = now,
                        announcementsForumId = existing?.announcementsForumId,
                        announcementsForumCmId = existing?.announcementsForumCmId,
                        announcementsNumDiscussions = existing?.announcementsNumDiscussions ?: 0,
                        announcementsLastModified = existing?.announcementsLastModified ?: 0L,
                    ),
                )
            }

            // Preserve courses outside the current filter while clearing stale membership flags
            for (existing in existingById.values) {
                if (existing.id !in remoteIds) {
                    when (classification) {
                        CourseClassification.IN_PROGRESS -> {
                            if (existing.isInProgress) {
                                updatedList.add(existing.copy(isInProgress = false))
                            }
                        }
                        CourseClassification.FAVOURITES -> {
                            if (existing.isFavourite) {
                                updatedList.add(existing.copy(isFavourite = false))
                            }
                        }
                        CourseClassification.ALL -> Unit
                    }
                }
            }

            if (updatedList.isNotEmpty()) {
                courseDao.upsertAll(updatedList)
            }
            updatedList
        }
    }

    suspend fun togglePinCourse(courseId: Long) {
        val current = courseDao.getCourseById(courseId) ?: return
        courseDao.setPinned(courseId, !current.isPinned)
    }

    suspend fun refreshCourseLectures(courseId: Long): Result<List<LectureEntity>> {
        return runCatching {
            val remote = apiClient.fetchAllCourseVideos(courseId)
            val now = System.currentTimeMillis()
            val entities = remote.mapIndexed { index, lecture ->
                LectureEntity(
                    id = lecture.id,
                    courseId = courseId,
                    title = lecture.title,
                    groupName = lecture.groupName,
                    durationText = lecture.durationText,
                    durationSeconds = lecture.durationSeconds,
                    lecturer = lecture.lecturer,
                    createdDateText = lecture.createdDateText,
                    createdAtEpochMs = lecture.createdAtEpochMs,
                    thumbnailUrl = lecture.thumbnailUrl,
                    viewUrl = lecture.viewUrl,
                    isDualStream = lecture.isDualStream,
                    orderIndex = index,
                    lastSyncedAt = now,
                )
            }
            lectureDao.replaceForCourse(courseId, entities)
            entities
        }
    }

    suspend fun refreshCourseAnnouncements(
        courseId: Long,
        isBackgroundSync: Boolean = false,
    ): Result<List<AnnouncementEntity>> {
        return runCatching {
            val course = courseDao.getCourseById(courseId)
            val result = apiClient.fetchCourseAnnouncements(
                courseId = courseId,
                cachedForumId = course?.announcementsForumId?.takeIf { it > 0L },
                cachedForumCmId = course?.announcementsForumCmId?.takeIf { it > 0L },
            )

            result.forumInfo?.let { info ->
                courseDao.updateAnnouncementsForumMeta(
                    courseId = courseId,
                    forumId = if (info.forumId > 0L) info.forumId else course?.announcementsForumId,
                    forumCmId = if (info.cmId > 0L) info.cmId else course?.announcementsForumCmId,
                    numDiscussions = if (info.numDiscussions > 0) info.numDiscussions else result.announcements.size,
                    lastModified = if (info.timeModifiedSec > 0L) info.timeModifiedSec else (course?.announcementsLastModified ?: 0L),
                )
            }

            val existing = announcementDao.getForCourseOnce(courseId)
            val mergeOutput = AnnouncementDiffRules.merge(
                existing = existing,
                fetched = result.announcements,
                courseName = course?.fullname ?: "Course #$courseId",
                nowMs = System.currentTimeMillis(),
                isBackgroundSync = isBackgroundSync,
            )
            if (mergeOutput.mergedEntities.isNotEmpty()) {
                announcementDao.upsertAll(mergeOutput.mergedEntities)
            }
            mergeOutput.newlyNotifiable
        }
    }

    /**
     * Efficient batch announcement refresh across courses:
     * 1) Runs 1 single `mod_forum_get_forums_by_courses` call for all target courses.
     * 2) Fetches discussions ONLY for courses that haven't been synced yet or whose forum changed (or when `forceAll`).
     * Returns newly notifiable announcements (for WorkManager notifications).
     */
    suspend fun refreshMultipleCoursesAnnouncements(
        scope: AnnouncementNotificationScope? = null,
        isBackgroundSync: Boolean = false,
        forceAll: Boolean = false,
    ): Result<List<AnnouncementEntity>> = runCatching {
        val courses = when (scope) {
            AnnouncementNotificationScope.STARRED -> courseDao.getStarredCoursesOnce()
            AnnouncementNotificationScope.PINNED -> courseDao.getPinnedCoursesOnce()
            AnnouncementNotificationScope.IN_PROGRESS -> courseDao.getInProgressCoursesOnce()
            null -> {
                val starred = courseDao.getStarredCoursesOnce()
                val inProgress = courseDao.getInProgressCoursesOnce()
                (starred + inProgress).distinctBy { it.id }.ifEmpty { courseDao.getAllCoursesOnce() }
            }
        }
        if (courses.isEmpty()) return@runCatching emptyList()

        val courseIds = courses.map { it.id }
        val batchForums = apiClient.fetchNewsForumsBatch(courseIds)

        val coursesToFetch = if (batchForums != null) {
            courses.filter { course ->
                val forum = batchForums[course.id] ?: return@filter false
                val existingAnnouncements = announcementDao.getForCourseOnce(course.id)
                val changed = existingAnnouncements.isEmpty() ||
                    forum.numDiscussions != course.announcementsNumDiscussions ||
                    forum.timeModifiedSec != course.announcementsLastModified
                forceAll || changed
            }
        } else {
            // Mobile REST batch unavailable -> fall back per-course HTML with bounded concurrency
            courses
        }

        val semaphore = Semaphore(permits = 2)
        val newlyNotifiable = coroutineScope {
            coursesToFetch.map { course ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val forum = batchForums?.get(course.id)
                        if (forum != null) {
                            courseDao.updateAnnouncementsForumMeta(
                                courseId = course.id,
                                forumId = forum.forumId,
                                forumCmId = forum.cmId,
                                numDiscussions = forum.numDiscussions,
                                lastModified = forum.timeModifiedSec,
                            )
                        }
                        refreshCourseAnnouncements(
                            courseId = course.id,
                            isBackgroundSync = isBackgroundSync,
                        ).getOrDefault(emptyList())
                    }
                }
            }.awaitAll().flatten()
        }

        newlyNotifiable
    }

    suspend fun loadAnnouncementDetailIfNeeded(discussionId: Long): Result<AnnouncementEntity?> {
        return runCatching {
            val current = announcementDao.getById(discussionId) ?: return@runCatching null
            val needsBody = current.bodyHtml.isNullOrBlank()
            val needsReplies = current.replyCount > 0 && current.repliesJson.isNullOrBlank()
            if (!needsBody && !needsReplies) {
                return@runCatching current
            }

            val detail = apiClient.fetchAnnouncementDetail(
                discussionId = discussionId,
                needsBodyHtml = needsBody,
                hasReplies = current.replyCount > 0,
            )

            val updated = current.copy(
                bodyHtml = detail.bodyHtml?.takeIf { it.isNotBlank() } ?: current.bodyHtml,
                bodyPreview = detail.bodyPreview.takeIf { it.isNotBlank() } ?: current.bodyPreview,
                attachmentsJson = if (detail.attachments.isNotEmpty()) {
                    json.encodeToString(detail.attachments)
                } else {
                    current.attachmentsJson
                },
                repliesJson = if (detail.replies.isNotEmpty()) {
                    json.encodeToString(detail.replies)
                } else {
                    current.repliesJson
                },
                lastSyncedAt = System.currentTimeMillis(),
            )
            announcementDao.upsert(updated)
            updated
        }
    }

    suspend fun markAnnouncementRead(discussionId: Long) {
        announcementDao.markRead(discussionId)
    }

    suspend fun markAllAnnouncementsReadForCourse(courseId: Long) {
        announcementDao.markAllReadForCourse(courseId)
    }

    suspend fun markAllAnnouncementsRead() {
        announcementDao.markAllRead()
    }

    suspend fun markAnnouncementsNotified(discussionIds: List<Long>) {
        if (discussionIds.isNotEmpty()) {
            announcementDao.markNotified(discussionIds)
        }
    }

    suspend fun resolveVideoSources(
        lectureId: Long,
        courseId: Long,
        isDual: Boolean,
        customViewUrl: String? = null,
    ): Result<ResolvedVideoSources> {
        return runCatching {
            apiClient.resolveVideoSources(
                videoId = lectureId,
                courseId = courseId,
                isDual = isDual,
                customViewUrl = customViewUrl,
            )
        }
    }

    suspend fun saveWatchProgress(
        lectureId: Long,
        courseId: Long,
        positionMs: Long,
        durationMs: Long,
    ) {
        val existing = watchProgressDao.getProgress(lectureId)
        val safePosition = positionMs.coerceAtLeast(0L)
        val safeDuration = durationMs.coerceAtLeast(existing?.durationMs ?: 0L)
        val autoWatched = WatchProgressRules.shouldAutoMarkWatched(safePosition, safeDuration)
        val isWatched = (existing?.isWatched == true) || autoWatched

        watchProgressDao.upsert(
            WatchProgressEntity(
                lectureId = lectureId,
                courseId = courseId,
                positionMs = safePosition,
                durationMs = safeDuration,
                isWatched = isWatched,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun setLectureWatched(
        lectureId: Long,
        courseId: Long,
        watched: Boolean,
    ) {
        val existing = watchProgressDao.getProgress(lectureId)
        val durationMs = existing?.durationMs ?: 0L
        val positionMs = if (watched) {
            existing?.positionMs ?: durationMs
        } else {
            0L
        }
        watchProgressDao.upsert(
            WatchProgressEntity(
                lectureId = lectureId,
                courseId = courseId,
                positionMs = positionMs,
                durationMs = durationMs,
                isWatched = watched,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    fun observeCourseFiles(courseId: Long): Flow<List<CourseFileEntity>> =
        courseFileDao.observeByCourse(courseId)

    fun observeDownloadedCourseFiles(): Flow<List<CourseFileEntity>> =
        courseFileDao.observeAllDownloaded()

    suspend fun refreshCourseFiles(courseId: Long): Result<CourseFilesRefreshSummary> {
        return runCatching {
            val courseName = courseDao.getCourseById(courseId)?.fullname.orEmpty()
            val fetchResult = apiClient.fetchCourseFiles(courseId)
            val existing = courseFileDao.getByCourseOnce(courseId)
            val merge = CourseFileSyncRules.mergeRemoteWithLocal(
                courseName = courseName,
                remoteFiles = fetchResult.files,
                existingLocal = existing,
                nowMs = System.currentTimeMillis(),
                localFileExists = { path -> java.io.File(path).exists() },
            )
            if (merge.mergedEntities.isNotEmpty()) {
                courseFileDao.upsertAll(merge.mergedEntities)
            }
            if (merge.staleRemoteIdsToDelete.isNotEmpty()) {
                courseFileDao.deleteByIds(courseId, merge.staleRemoteIdsToDelete)
            }
            CourseFilesRefreshSummary(
                totalCount = merge.mergedEntities.size,
                updatedOfflineCount = merge.updatedOfflineCount,
                usedHtmlFallback = fetchResult.usedHtmlFallback,
            )
        }
    }

    suspend fun clearAllUserData() {
        courseDao.clearAll()
        lectureDao.clearAll()
        watchProgressDao.clearAll()
        downloadDao.clearAll()
        announcementDao.clearAll()
        courseFileDao.clearAll()
    }
}

data class CourseFilesRefreshSummary(
    val totalCount: Int,
    val updatedOfflineCount: Int,
    val usedHtmlFallback: Boolean,
)
