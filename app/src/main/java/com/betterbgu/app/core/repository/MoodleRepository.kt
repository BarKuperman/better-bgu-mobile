package com.betterbgu.app.core.repository

import androidx.room.withTransaction
import com.betterbgu.app.core.notifications.ForumSample
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.AssignmentEntity
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.CourseFileEntity
import com.betterbgu.app.core.database.CourseForumEntity
import com.betterbgu.app.core.database.CourseGradeItemEntity
import com.betterbgu.app.core.database.CourseGradeSummaryEntity
import com.betterbgu.app.core.database.CoursePageModuleEntity
import com.betterbgu.app.core.database.CoursePageSectionEntity
import com.betterbgu.app.core.database.CourseSectionSyncEntity
import com.betterbgu.app.core.database.CourseSyllabusEntity
import com.betterbgu.app.core.database.ForumDiscussionEntity
import com.betterbgu.app.core.database.ForumNotifyMode
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.QuizAttemptDetailEntity
import com.betterbgu.app.core.database.QuizEntity
import com.betterbgu.app.core.database.WatchProgressEntity
import com.betterbgu.app.core.database.WatchlistEntity
import com.betterbgu.app.core.database.WatchlistVideoItem
import com.betterbgu.app.core.database.ZoomMeetingEntity
import com.betterbgu.app.core.error.runCatchingCancellable
import com.betterbgu.app.core.network.AnnouncementAttachment
import com.betterbgu.app.core.network.AnnouncementReply
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.CoursePageSyncRules
import com.betterbgu.app.core.network.IncompleteDeadlineResponse
import com.betterbgu.app.core.network.MoodleApiClient
import com.betterbgu.app.core.network.MoodleQuizParsers
import com.betterbgu.app.core.network.MoodleRestException
import com.betterbgu.app.core.network.MoodleSyllabusParsers
import com.betterbgu.app.core.network.MoodleZoomParsers
import com.betterbgu.app.core.network.ParsedAnnouncement
import com.betterbgu.app.core.network.ParsedAssignment
import com.betterbgu.app.core.network.ParsedAssignmentStatus
import com.betterbgu.app.core.network.ParsedForumInfo
import com.betterbgu.app.core.network.ParsedLecture
import com.betterbgu.app.core.network.ParsedQuiz
import com.betterbgu.app.core.network.ParsedQuizStatus
import com.betterbgu.app.core.network.ParsedCourseSyllabus
import com.betterbgu.app.core.network.ResolvedVideoSources
import com.betterbgu.app.core.network.SyllabusLanguageOption
import com.betterbgu.app.core.network.SyllabusLanguageState
import com.betterbgu.app.core.network.SyllabusParseException
import com.betterbgu.app.core.network.SyllabusStatus
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
 * - New replies reopen a discussion. Preserve the prior read position until the user opens it.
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
        isInitialSeed: Boolean = existing.isEmpty(),
    ): AnnouncementMergeOutput {
        val existingById = existing.associateBy { it.discussionId }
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
            val grew = prev != null && item.replyCount > prev.replyCount
            val changed = prev != null && (prev.replyCount != item.replyCount ||
                (item.replyCount > 0 && item.modifiedAtEpochMs > prev.modifiedAtEpochMs))
            val latest = when {
                item.replyCount == 0 -> 0L
                prev == null || item.replyCount != prev.replyCount -> item.modifiedAtEpochMs
                else -> prev.latestReplyMs
            }
            val isRead = !grew && (prev?.isRead ?: (isInitialSeed && isBackgroundSync))
            val hasNotified = !grew && (prev?.hasNotified ?: isInitialSeed)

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
                repliesJson = if (item.replyCount == 0) null else prev?.repliesJson,
                repliesStale = item.replyCount > 0 && (changed || prev?.repliesStale == true),
                latestReplyMs = latest,
                readReplyCount = minOf(item.replyCount, prev?.readReplyCount ?: item.replyCount),
                readReplyMs = prev?.readReplyMs ?: latest,
                activityVersion = (prev?.activityVersion ?: 0L) + if (grew) 1L else 0L,
                replyAlert = grew || (prev?.replyAlert == true && !isRead && item.replyCount > prev.readReplyCount),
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

    fun firstUnreadIndex(before: AnnouncementEntity, replies: List<AnnouncementReply>): Int? {
        val known = parseReplies(before.repliesJson).take(before.readReplyCount).map { it.postId }.toSet()
        return replies.indices.firstOrNull { index ->
            val reply = replies[index]
            !reply.isDeleted && reply.postId !in known && when {
                known.size == before.readReplyCount -> true
                before.readReplyMs > 0 && reply.createdAtEpochMs > 0 ->
                    reply.createdAtEpochMs > before.readReplyMs ||
                        (reply.createdAtEpochMs == before.readReplyMs && index >= before.readReplyCount)
                else -> index >= before.readReplyCount
            }
        }
    }

    fun parseAttachments(rawJson: String?): List<AnnouncementAttachment> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatchingCancellable { json.decodeFromString<List<AnnouncementAttachment>>(rawJson) }
            .getOrDefault(emptyList())
    }

    fun parseReplies(rawJson: String?): List<AnnouncementReply> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatchingCancellable { json.decodeFromString<List<AnnouncementReply>>(rawJson) }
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
    private val courseForumDao = database.courseForumDao()
    private val forumDiscussionDao = database.forumDiscussionDao()
    private val assignmentDao = database.assignmentDao()
    private val courseGradeDao = database.courseGradeDao()
    private val watchlistDao = database.watchlistDao()
    private val courseSectionSyncDao = database.courseSectionSyncDao()
    private val coursePageDao = database.coursePageDao()
    private val quizDao = database.quizDao()
    private val zoomMeetingDao = database.zoomMeetingDao()
    private val courseSyllabusDao = database.courseSyllabusDao()
    private val json = Json { ignoreUnknownKeys = true }
    private val courseSnapshotCache = ConcurrentHashMap<Long, CourseEntity>()

    fun observeCourseSyllabus(courseId: Long): Flow<CourseSyllabusEntity?> =
        courseSyllabusDao.observeByCourse(courseId)

    fun parseCachedSyllabusPayload(rawJson: String?): ParsedCourseSyllabus? {
        if (rawJson.isNullOrBlank()) return null
        return runCatchingCancellable {
            MoodleSyllabusParsers.sanitizeCachedPayload(
                json.decodeFromString<ParsedCourseSyllabus>(rawJson),
            )
        }.getOrNull()
    }

    fun parseCachedSyllabusLanguages(rawJson: String?): List<SyllabusLanguageOption> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatchingCancellable { json.decodeFromString<List<SyllabusLanguageOption>>(rawJson) }
            .getOrDefault(emptyList())
    }

    suspend fun selectCachedSyllabusLanguage(courseId: Long, languageState: Int): Boolean {
        val existing = courseSyllabusDao.getByCourseOnce(courseId) ?: return false
        if (existing.status != SyllabusStatus.AVAILABLE) return false
        val cachedRaw = when (languageState) {
            SyllabusLanguageState.HEBREW -> existing.hebrewPayloadJson
            SyllabusLanguageState.ENGLISH -> existing.englishPayloadJson
            else -> null
        }
        val decoded = parseCachedSyllabusPayload(cachedRaw) ?: return false
        if (decoded.languageState != languageState) return false
        if (existing.activeLanguageState != languageState) {
            courseSyllabusDao.updateActiveLanguageState(courseId, languageState)
        }
        return true
    }

    /**
     * Fetches and persists the course syllabus from BGU's `local_syllabus_creator` plugin.
     * - Manual refresh (`forceRediscoverLink = true`) re-checks `/course/view.php` and refreshes the active language.
     * - Automatic single-language fallback: if the default language returns Moodle's "not available in this language"
     *   placeholder while an alternate language is listed, automatically fetches the alternate once.
     * - Never overwrites existing cached data on network, WAF, or [SyllabusParseException] failures.
     */
    suspend fun refreshCourseSyllabus(
        courseId: Long,
        preferredLanguageState: Int? = null,
        forceRediscoverLink: Boolean = false,
    ): Result<SyllabusRefreshOutcome> = runCatchingCancellable {
        val now = System.currentTimeMillis()
        val existing = courseSyllabusDao.getByCourseOnce(courseId)

        val discoveredUrl: String? = if (forceRediscoverLink || existing?.syllabusUrl.isNullOrBlank()) {
            val link = apiClient.fetchCourseSyllabusLink(courseId)
            if (link == null) {
                val unavailable = CourseSyllabusEntity(
                    courseId = courseId,
                    syllabusId = null,
                    syllabusUrl = null,
                    status = SyllabusStatus.NOT_AVAILABLE,
                    activeLanguageState = SyllabusLanguageState.UNKNOWN,
                    availableLanguagesJson = "[]",
                    hebrewPayloadJson = null,
                    englishPayloadJson = null,
                    creditsText = "",
                    sectionsCount = 0,
                    lastSyncedAt = now,
                )
                courseSyllabusDao.upsert(unavailable)
                recordSectionSynced(courseId, "syllabus", now)
                return@runCatchingCancellable SyllabusRefreshOutcome(entity = unavailable)
            }
            link.url
        } else {
            existing?.syllabusUrl
        }

        val cachedLanguages = parseCachedSyllabusLanguages(existing?.availableLanguagesJson)
        val targetUrl = resolveSyllabusFetchUrl(
            baseSyllabusUrl = discoveredUrl.orEmpty(),
            preferredLanguageState = preferredLanguageState,
            availableLanguages = if (forceRediscoverLink) emptyList() else cachedLanguages,
        )

        var parsed = apiClient.fetchCourseSyllabusPage(courseId = courseId, syllabusUrl = targetUrl)

        // Handle single-language syllabi (e.g. English-only course returning Hebrew unavailable placeholder)
        if (parsed.blocks.isEmpty() && !parsed.languageUnavailableMessage.isNullOrBlank()) {
            if (preferredLanguageState != null &&
                existing != null &&
                existing.status == SyllabusStatus.AVAILABLE &&
                !forceRediscoverLink
            ) {
                // User explicitly tapped the other language, which isn't populated on Moodle — keep current view
                return@runCatchingCancellable SyllabusRefreshOutcome(
                    entity = existing,
                    fallbackNotice = parsed.languageUnavailableMessage,
                )
            }

            val alternate = parsed.availableLanguages.firstOrNull { it.state != parsed.languageState }
                ?: throw SyllabusParseException(
                    "Syllabus language unavailable and no alternate language found",
                    "no_alternate_language",
                )
            val altParsed = apiClient.fetchCourseSyllabusPage(courseId = courseId, syllabusUrl = alternate.url)
            if (altParsed.blocks.isEmpty()) {
                throw SyllabusParseException(
                    "Neither syllabus language contains readable sections",
                    "both_languages_empty",
                )
            }
            parsed = altParsed
        }

        val serializedPayload = json.encodeToString(parsed)
        val keepOtherLanguageCache = !forceRediscoverLink &&
            existing != null &&
            existing.status == SyllabusStatus.AVAILABLE &&
            existing.syllabusId == parsed.syllabusId

        val hebrewJson = when (parsed.languageState) {
            SyllabusLanguageState.HEBREW -> serializedPayload
            else -> if (keepOtherLanguageCache) existing?.hebrewPayloadJson else null
        }
        val englishJson = when (parsed.languageState) {
            SyllabusLanguageState.ENGLISH -> serializedPayload
            else -> if (keepOtherLanguageCache) existing?.englishPayloadJson else null
        }

        val entity = CourseSyllabusEntity(
            courseId = courseId,
            syllabusId = parsed.syllabusId,
            syllabusUrl = parsed.pageUrl.ifBlank { discoveredUrl },
            status = SyllabusStatus.AVAILABLE,
            activeLanguageState = parsed.languageState,
            availableLanguagesJson = json.encodeToString(parsed.availableLanguages),
            hebrewPayloadJson = hebrewJson,
            englishPayloadJson = englishJson,
            creditsText = parsed.credits,
            sectionsCount = parsed.blocks.size,
            lastSyncedAt = now,
        )
        courseSyllabusDao.upsert(entity)
        recordSectionSynced(courseId, "syllabus", now)
        SyllabusRefreshOutcome(entity = entity)
    }

    private fun resolveSyllabusFetchUrl(
        baseSyllabusUrl: String,
        preferredLanguageState: Int?,
        availableLanguages: List<SyllabusLanguageOption>,
    ): String {
        if (preferredLanguageState == null || preferredLanguageState == SyllabusLanguageState.UNKNOWN) {
            return baseSyllabusUrl
        }
        availableLanguages.firstOrNull { it.state == preferredLanguageState }?.url?.let { return it }
        val httpUrl = baseSyllabusUrl.toHttpUrlOrNull() ?: return baseSyllabusUrl
        return httpUrl.newBuilder()
            .setQueryParameter("state", preferredLanguageState.toString())
            .build()
            .toString()
    }

    fun observeZoomMeetings(courseId: Long): Flow<List<ZoomMeetingEntity>> =
        zoomMeetingDao.observeByCourse(courseId)

    fun observeAssignmentsForCourse(courseId: Long): Flow<List<AssignmentEntity>> =
        assignmentDao.observeByCourse(courseId)

    fun observeAllAssignments(): Flow<List<AssignmentEntity>> =
        assignmentDao.observeAll()

    suspend fun getAssignmentIdByCmId(cmId: Long): Long? = assignmentDao.getIdByCmId(cmId)

    suspend fun getQuizByCmId(cmId: Long): QuizEntity? = quizDao.getByCmId(cmId)

    fun observeAssignment(assignId: Long): Flow<AssignmentEntity?> =
        assignmentDao.observeById(assignId)

    suspend fun setAssignmentMuted(assignId: Long, muted: Boolean) {
        assignmentDao.setMuted(assignId, muted)
    }

    fun observeQuizzesForCourse(courseId: Long): Flow<List<QuizEntity>> =
        quizDao.observeByCourse(courseId)

    fun observeAllQuizzes(): Flow<List<QuizEntity>> =
        quizDao.observeAll()

    fun observeQuiz(quizId: Long): Flow<QuizEntity?> =
        quizDao.observeById(quizId)

    fun observeQuizAttemptDetail(attemptId: Long): Flow<QuizAttemptDetailEntity?> =
        quizDao.observeAttemptDetail(attemptId)

    fun observeQuizAttemptDetailsForQuiz(quizId: Long): Flow<List<QuizAttemptDetailEntity>> =
        quizDao.observeAttemptDetailsForQuiz(quizId)

    suspend fun setQuizMuted(quizId: Long, muted: Boolean) {
        quizDao.setMuted(quizId, muted)
    }

    fun observeGradeItemsForCourse(courseId: Long): Flow<List<CourseGradeItemEntity>> =
        courseGradeDao.observeItemsByCourse(courseId)

    fun observeGradeSummaryForCourse(courseId: Long): Flow<CourseGradeSummaryEntity?> =
        courseGradeDao.observeSummaryByCourse(courseId)

    fun observeAllGradeSummaries(): Flow<List<CourseGradeSummaryEntity>> =
        courseGradeDao.observeAllSummaries()

    fun observeWatchlistItems(): Flow<List<WatchlistVideoItem>> =
        watchlistDao.observeAllItems()

    fun observeWatchedLectureIds(): Flow<List<Long>> =
        watchProgressDao.observeWatchedLectureIds()

    fun observeWatchlistCount(): Flow<Int> =
        watchlistDao.observeTotalCount()

    fun observeCourseWatchlistIds(courseId: Long): Flow<List<Long>> =
        watchlistDao.observeLectureIdsForCourse(courseId)

    suspend fun toggleWatchlist(lectureId: Long, courseId: Long): Boolean {
        val currentlyIn = watchlistDao.isInWatchlist(lectureId)
        if (currentlyIn) {
            watchlistDao.remove(lectureId)
            return false
        }
        watchlistDao.upsert(
            WatchlistEntity(
                lectureId = lectureId,
                courseId = courseId,
                addedAtMs = System.currentTimeMillis(),
            ),
        )
        return true
    }

    suspend fun addToWatchlist(lectureId: Long, courseId: Long) {
        watchlistDao.upsert(
            WatchlistEntity(
                lectureId = lectureId,
                courseId = courseId,
                addedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun removeFromWatchlist(lectureId: Long) {
        watchlistDao.remove(lectureId)
    }

    suspend fun setCourseAccentColor(courseId: Long, accentColorHex: String?) {
        courseDao.setAccentColor(courseId, accentColorHex)
        courseSnapshotCache.computeIfPresent(courseId) { _, existing ->
            existing.copy(accentColorHex = accentColorHex)
        }
    }

    suspend fun setCourseIconKey(courseId: Long, iconKey: String?) {
        courseDao.setIconKey(courseId, iconKey)
        courseSnapshotCache.computeIfPresent(courseId) { _, existing ->
            existing.copy(iconKey = iconKey)
        }
    }

    fun getCachedCourseSnapshot(courseId: Long): CourseEntity? = courseSnapshotCache[courseId]

    suspend fun getSectionLastSyncedAt(courseId: Long, sectionKey: String): Long {
        return courseSectionSyncDao.getLastSyncedAt(
            CourseSectionSyncRules.syncKey(courseId, sectionKey),
        ) ?: 0L
    }

    fun observeSectionLastSyncedAt(courseId: Long, sectionKey: String): Flow<Long> =
        courseSectionSyncDao.observeLastSyncedAt(
            CourseSectionSyncRules.syncKey(courseId, sectionKey),
        ).map { it ?: 0L }

    suspend fun recordSectionSynced(
        courseId: Long,
        sectionKey: String,
        syncedAtMs: Long = System.currentTimeMillis(),
    ) {
        courseSectionSyncDao.upsert(
            CourseSectionSyncEntity(
                key = CourseSectionSyncRules.syncKey(courseId, sectionKey),
                courseId = courseId,
                sectionKey = sectionKey,
                lastSyncedAtMs = syncedAtMs,
            ),
        )
    }

    fun observeCourses(classification: CourseClassification): Flow<List<CourseEntity>> {
        val source = when (classification) {
            CourseClassification.IN_PROGRESS -> courseDao.observeInProgressCourses()
            CourseClassification.FAVOURITES -> courseDao.observeStarredCourses()
            CourseClassification.ALL -> courseDao.observeAllCourses()
        }
        return source.onEach { list ->
            list.forEach { course -> courseSnapshotCache[course.id] = course }
        }
    }

    fun observeCourse(courseId: Long): Flow<CourseEntity?> =
        courseDao.observeCourse(courseId).onEach { course ->
            if (course != null) {
                courseSnapshotCache[course.id] = course
            } else {
                courseSnapshotCache.remove(courseId)
            }
        }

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
        return runCatchingCancellable {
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
                        accentColorHex = existing?.accentColorHex,
                        iconKey = existing?.iconKey,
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

    suspend fun hasCachedLectures(courseId: Long): Boolean =
        lectureDao.getLecturesForCourseOnce(courseId).isNotEmpty()

    suspend fun refreshCourseLectures(
        courseId: Long,
        incrementalIfCached: Boolean = false,
        onPageProgress: (loadedPages: Int, totalPages: Int) -> Unit = { _, _ -> },
    ): Result<List<LectureEntity>> {
        return runCatchingCancellable {
            val now = System.currentTimeMillis()
            val existing = lectureDao.getLecturesForCourseOnce(courseId)
            val cachedIds = existing.map { it.id }.toSet()
            var pageStride = 100
            val streamedIds = mutableSetOf<Long>()

            if (incrementalIfCached && cachedIds.isNotEmpty()) {
                val result = apiClient.fetchCourseVideosIncremental(
                    courseId = courseId,
                    shouldStopAfterPage = { chunk ->
                        VideoPageStreamRules.shouldStopIncrementalAfterPage(chunk.pageLectures, cachedIds)
                    },
                    onPageLoaded = { chunk ->
                        if (chunk.pageIndex == 0) {
                            pageStride = maxOf(chunk.pageLectures.size, 100)
                        }
                        val novelLectures = chunk.pageLectures.filter { streamedIds.add(it.id) }
                        if (novelLectures.isNotEmpty()) {
                            val pageEntities = novelLectures.mapIndexed { idx, lecture ->
                                lecture.toLectureEntity(
                                    courseId = courseId,
                                    orderIndex = VideoPageStreamRules.provisionalOrderIndex(
                                        pageIndex = chunk.pageIndex,
                                        indexInPage = idx,
                                        pageStride = pageStride,
                                    ),
                                    syncedAtMs = now,
                                )
                            }
                            lectureDao.upsertAll(pageEntities)
                        }
                        onPageProgress(chunk.loadedPagesCount, chunk.totalPages)
                    },
                )

                val finalSyncedAt = System.currentTimeMillis()
                return@runCatchingCancellable if (result.isCompleteCatalog) {
                    val entities = result.lectures.mapIndexed { index, lecture ->
                        lecture.toLectureEntity(
                            courseId = courseId,
                            orderIndex = index,
                            syncedAtMs = finalSyncedAt,
                        )
                    }
                    lectureDao.replaceForCourse(courseId, entities)
                    recordSectionSynced(courseId, "videos", finalSyncedAt)
                    entities
                } else {
                    val merged = VideoPageStreamRules.mergeIncrementalLectures(
                        fetchedNewestFirst = result.lectures,
                        existingOrdered = existing,
                        courseId = courseId,
                        syncedAtMs = finalSyncedAt,
                    )
                    lectureDao.upsertAll(merged)
                    recordSectionSynced(courseId, "videos", finalSyncedAt)
                    merged
                }
            }

            val remote = apiClient.fetchAllCourseVideos(courseId) { chunk ->
                if (chunk.pageIndex == 0) {
                    pageStride = maxOf(chunk.pageLectures.size, 100)
                }
                val novelLectures = chunk.pageLectures.filter { streamedIds.add(it.id) }
                if (novelLectures.isNotEmpty()) {
                    val pageEntities = novelLectures.mapIndexed { idx, lecture ->
                        lecture.toLectureEntity(
                            courseId = courseId,
                            orderIndex = VideoPageStreamRules.provisionalOrderIndex(
                                pageIndex = chunk.pageIndex,
                                indexInPage = idx,
                                pageStride = pageStride,
                            ),
                            syncedAtMs = now,
                        )
                    }
                    lectureDao.upsertAll(pageEntities)
                }
                onPageProgress(chunk.loadedPagesCount, chunk.totalPages)
            }

            val finalSyncedAt = System.currentTimeMillis()
            val entities = remote.mapIndexed { index, lecture ->
                lecture.toLectureEntity(
                    courseId = courseId,
                    orderIndex = index,
                    syncedAtMs = finalSyncedAt,
                )
            }
            lectureDao.replaceForCourse(courseId, entities)
            recordSectionSynced(courseId, "videos", finalSyncedAt)
            entities
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    private fun ParsedLecture.toLectureEntity(
        courseId: Long,
        orderIndex: Int,
        syncedAtMs: Long,
    ): LectureEntity = LectureEntity(
        id = id,
        courseId = courseId,
        title = title,
        groupName = groupName,
        durationText = durationText,
        durationSeconds = durationSeconds,
        lecturer = lecturer,
        createdDateText = createdDateText,
        createdAtEpochMs = createdAtEpochMs,
        thumbnailUrl = thumbnailUrl,
        viewUrl = viewUrl,
        isDualStream = isDualStream,
        orderIndex = orderIndex,
        lastSyncedAt = syncedAtMs,
    )

    private val newsLocks = ConcurrentHashMap<Long, Mutex>()

    suspend fun refreshCourseAnnouncements(
        courseId: Long,
        isBackgroundSync: Boolean = false,
        forum: ParsedForumInfo? = null,
        onSample: ((Long, ForumSample) -> Unit)? = null,
    ): Result<List<AnnouncementEntity>> = runCatchingCancellable {
        newsLocks.getOrPut(courseId) { Mutex() }.withLock {
            val course = courseDao.getCourseById(courseId)
            val since = getSectionLastSyncedAt(courseId, "announcements")
            val nowMs = System.currentTimeMillis()
            val result = apiClient.fetchCourseAnnouncements(
                courseId = courseId,
                cachedForumId = forum?.forumId ?: course?.announcementsForumId?.takeIf { it > 0L },
                cachedForumCmId = forum?.cmId ?: course?.announcementsForumCmId?.takeIf { it > 0L },
            )
            val info = forum ?: result.forumInfo
            val fetched = result.announcements.toMutableList()
            // Most checks end on page one. Continue past pinned posts and bursts of activity.
            var nextPage = getSectionLastSyncedAt(courseId, "announcementPage").toInt().coerceAtLeast(1)
            val continuing = nextPage > 1
            var more = info != null && !result.usedHtmlFallback && result.hasMore &&
                fetched.none { !it.isPinned && it.modifiedAtEpochMs < since }
            var comparable = !result.usedHtmlFallback && !continuing
            var pages = 1
            while (more && pages < 3 && info != null) {
                val page = apiClient.fetchForumDiscussionsPage(courseId, info.forumId, info.cmId, nextPage++)
                comparable = comparable && !page.usedHtmlFallback
                fetched.addAll(page.discussions)
                more = page.hasMore && page.discussions.none { !it.isPinned && it.modifiedAtEpochMs < since }
                pages++
            }
            database.withTransaction {
                val existing = announcementDao.getForCourseOnce(courseId)
                val merge = AnnouncementDiffRules.merge(
                    existing, fetched.distinctBy { it.discussionId }, course?.fullname.orEmpty(),
                    nowMs, isBackgroundSync, (existing.isEmpty() || continuing) && since == 0L,
                )
                announcementDao.upsertAll(merge.mergedEntities)
                if (info != null) {
                    courseDao.updateAnnouncementsForumMeta(
                        courseId, info.forumId, info.cmId,
                        forum?.numDiscussions ?: info.numDiscussions.takeIf { it > 0 }
                            ?: course?.announcementsNumDiscussions ?: 0,
                        forum?.timeModifiedSec ?: info.timeModifiedSec.takeIf { it > 0 }
                            ?: course?.announcementsLastModified ?: 0L,
                    )
                }
                recordSectionSynced(courseId, "announcementPage", if (more) nextPage.toLong() else 1L)
                if (!more) recordSectionSynced(courseId, "announcements", nowMs)
                if (forum != null && onSample != null && comparable && !more) {
                    val counts = existing.associate { it.discussionId to it.replyCount } +
                        merge.mergedEntities.associate { it.discussionId to it.replyCount }
                    onSample(courseId, ForumSample(
                        forum.forumId, forum.numDiscussions, forum.tracked, forum.unreadPosts, counts, pages,
                    ))
                }
                merge.newlyNotifiable
            }
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun refreshMultipleCoursesAnnouncements(
        scope: AnnouncementNotificationScope? = null,
        isBackgroundSync: Boolean = false,
        forceAll: Boolean = false,
        selectedIds: Set<Long> = emptySet(),
        preFetchedAllForums: Map<Long, List<ParsedForumInfo>>? = null,
        onSample: ((Long, ForumSample) -> Unit)? = null,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<List<AnnouncementEntity>> = runCatchingCancellable {
        val courses = resolveCoursesForAnnouncementScope(scope, selectedIds)
        if (courses.isEmpty()) return@runCatchingCancellable emptyList()

        val courseIds = courses.map { it.id }
        val batchForums: Map<Long, ParsedForumInfo>? = if (preFetchedAllForums != null) {
            preFetchedAllForums.mapNotNull { (cid, list) ->
                list.firstOrNull { it.isNewsForum }?.let { cid to it }
            }.toMap()
        } else {
            if (isBackgroundSync) null else apiClient.fetchNewsForumsBatch(courseIds)
        }

        val targets = courses.filter { course ->
            val forum = batchForums?.get(course.id)
            when {
                batchForums == null -> true
                forum == null -> false
                isBackgroundSync || forceAll -> true
                else -> forum.numDiscussions != course.announcementsNumDiscussions ||
                    forum.timeModifiedSec != course.announcementsLastModified ||
                    getSectionLastSyncedAt(course.id, "announcements") == 0L
            }
        }
        val semaphore = Semaphore(2)
        val rateLimited = AtomicBoolean(false)
        val outcomes = coroutineScope {
            targets.map { course ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (rateLimited.get()) return@withPermit null
                        val result = refreshCourseAnnouncements(course.id, isBackgroundSync, batchForums?.get(course.id), onSample)
                        if ((result.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                            rateLimited.set(true)
                        }
                        result
                    }
                }
            }.awaitAll().filterNotNull()
        }
        onProgress(outcomes.count { it.isSuccess }, targets.size)
        val errors = outcomes.mapNotNull { it.exceptionOrNull() }
        if (errors.isNotEmpty()) {
            throw errors.firstOrNull { (it as? MoodleRestException)?.isWafOrRateLimit == true } ?: errors.first()
        }
        outcomes.flatMap { it.getOrThrow() }
    }.onFailure { if (it is CancellationException) throw it }

    private suspend fun resolveCoursesForAnnouncementScope(
        scope: AnnouncementNotificationScope?,
        selectedIds: Set<Long> = emptySet(),
    ): List<CourseEntity> {
        return when (scope) {
            AnnouncementNotificationScope.SELECTED -> courseDao.getAllCoursesOnce().filter { it.id in selectedIds && it.visible }
            AnnouncementNotificationScope.STARRED -> courseDao.getStarredCoursesOnce()
            AnnouncementNotificationScope.IN_PROGRESS -> courseDao.getInProgressCoursesOnce()
            null -> {
                val starred = courseDao.getStarredCoursesOnce()
                val inProgress = courseDao.getInProgressCoursesOnce()
                (starred + inProgress).distinctBy { it.id }.ifEmpty { courseDao.getAllCoursesOnce() }
            }
        }
    }

    suspend fun loadAnnouncementDetailIfNeeded(discussionId: Long): Result<AnnouncementEntity?> {
        return runCatchingCancellable {
            val current = announcementDao.getById(discussionId) ?: return@runCatchingCancellable null
            val needsBody = current.bodyHtml.isNullOrBlank()
            val needsReplies = current.replyCount > 0 && (current.repliesStale || current.repliesJson.isNullOrBlank())
            if (!needsBody && !needsReplies) {
                return@runCatchingCancellable current
            }

            val detail = apiClient.fetchAnnouncementDetail(
                discussionId = discussionId,
                needsBodyHtml = needsBody,
                hasReplies = current.replyCount > 0,
            )

            database.withTransaction {
                val latest = announcementDao.getById(discussionId) ?: return@withTransaction null
                if (latest.activityVersion != current.activityVersion ||
                    latest.modifiedAtEpochMs != current.modifiedAtEpochMs ||
                    latest.replyCount != current.replyCount
                ) return@withTransaction latest
                val updated = latest.copy(
                    bodyHtml = detail.bodyHtml?.takeIf { it.isNotBlank() } ?: latest.bodyHtml,
                    bodyPreview = detail.bodyPreview.takeIf { it.isNotBlank() } ?: latest.bodyPreview,
                    attachmentsJson = if (detail.attachments.isNotEmpty()) {
                        json.encodeToString(detail.attachments)
                    } else latest.attachmentsJson,
                    repliesJson = json.encodeToString(detail.replies),
                    repliesStale = false,
                    lastSyncedAt = System.currentTimeMillis(),
                )
                announcementDao.upsert(updated)
                updated
            }
        }
    }

    suspend fun openAnnouncement(discussionId: Long): AnnouncementEntity? = database.withTransaction {
        val before = announcementDao.getById(discussionId)
        announcementDao.markRead(discussionId)
        before
    }

    suspend fun markAllAnnouncementsReadForCourse(courseId: Long) {
        announcementDao.markAllReadForCourse(courseId)
    }

    suspend fun markAllAnnouncementsRead() {
        announcementDao.markAllRead()
    }

    suspend fun pendingAnnouncements(scope: AnnouncementNotificationScope, selectedIds: Set<Long>): List<AnnouncementEntity> {
        val eligible = resolveCoursesForAnnouncementScope(scope, selectedIds).map { it.id }.toSet()
        return announcementDao.pending().filter { it.courseId in eligible }
    }

    suspend fun markAnnouncementNotified(item: AnnouncementEntity) {
        announcementDao.markNotified(item.discussionId, item.activityVersion)
    }

    suspend fun resolveVideoSources(
        lectureId: Long,
        courseId: Long,
        isDual: Boolean,
        customViewUrl: String? = null,
    ): Result<ResolvedVideoSources> {
        return runCatchingCancellable {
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
        if (isWatched) {
            watchlistDao.remove(lectureId)
        }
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
        if (watched) {
            watchlistDao.remove(lectureId)
        }
    }

    suspend fun getResourceByCmId(cmId: Long): CourseFileEntity? = courseFileDao.getResourceByCmId(cmId)

    fun observeCourseFiles(courseId: Long): Flow<List<CourseFileEntity>> =
        courseFileDao.observeByCourse(courseId)

    fun observeDownloadedCourseFiles(): Flow<List<CourseFileEntity>> =
        courseFileDao.observeAllDownloaded()

    fun observeCoursePageSections(courseId: Long): Flow<List<CoursePageSectionEntity>> =
        coursePageDao.observeSectionsByCourse(courseId)

    fun observeCoursePageModules(courseId: Long): Flow<List<CoursePageModuleEntity>> =
        coursePageDao.observeModulesByCourse(courseId)

    fun observeCoursePageModule(courseId: Long, cmId: Long): Flow<CoursePageModuleEntity?> =
        coursePageDao.observeModuleByCmId(courseId, cmId)

    /**
     * Fetches the course contents once (`core_course_get_contents`, or `/course/view.php` fallback)
     * and atomically updates BOTH the native Course Page outline (`course_page_sections` / `course_page_modules`)
     * AND the Course Files index (`course_files`) with zero duplicate network requests.
     */
    suspend fun refreshCoursePageAndFiles(courseId: Long): Result<CoursePageAndFilesRefreshSummary> {
        return runCatchingCancellable {
            val courseName = courseDao.getCourseById(courseId)?.fullname.orEmpty()
            val fetchResult = apiClient.fetchCoursePageAndFiles(courseId)
            val nowMs = System.currentTimeMillis()

            CoursePageRefreshWriter.replaceAtomically(
                store = coursePageRefreshStore,
                courseId = courseId,
                courseName = courseName,
                coursePage = fetchResult.coursePage,
                files = fetchResult.files,
                usedHtmlFallback = fetchResult.usedHtmlFallback,
                nowMs = nowMs,
                localFileExists = { path -> java.io.File(path).exists() },
            )
        }
    }

    private val coursePageRefreshStore = object : CoursePageRefreshStore {
        override suspend fun <T> runInTransaction(block: suspend () -> T): T =
            database.withTransaction { block() }

        override suspend fun getPageModulesByCourseOnce(courseId: Long): List<CoursePageModuleEntity> =
            coursePageDao.getModulesByCourseOnce(courseId)

        override suspend fun deleteSectionsForCourse(courseId: Long) =
            coursePageDao.deleteSectionsForCourse(courseId)

        override suspend fun deleteModulesForCourse(courseId: Long) =
            coursePageDao.deleteModulesForCourse(courseId)

        override suspend fun upsertSections(sections: List<CoursePageSectionEntity>) =
            coursePageDao.upsertSections(sections)

        override suspend fun upsertModules(modules: List<CoursePageModuleEntity>) =
            coursePageDao.upsertModules(modules)

        override suspend fun getFilesByCourseOnce(courseId: Long): List<CourseFileEntity> =
            courseFileDao.getByCourseOnce(courseId)

        override suspend fun upsertFiles(files: List<CourseFileEntity>) =
            courseFileDao.upsertAll(files)

        override suspend fun deleteFilesByIds(courseId: Long, ids: List<String>) =
            courseFileDao.deleteByIds(courseId, ids)

        override suspend fun recordSectionSynced(courseId: Long, sectionKey: String, syncedAtMs: Long) =
            this@MoodleRepository.recordSectionSynced(courseId, sectionKey, syncedAtMs)
    }

    suspend fun refreshCourseFiles(courseId: Long): Result<CourseFilesRefreshSummary> {
        return refreshCoursePageAndFiles(courseId).map { summary ->
            CourseFilesRefreshSummary(
                totalCount = summary.filesCount,
                updatedOfflineCount = summary.updatedOfflineFilesCount,
                usedHtmlFallback = summary.usedHtmlFallback,
            )
        }
    }

    /**
     * Loads and caches the full HTML body for a Moodle `mod_page` module on demand.
     */
    suspend fun loadCoursePageModuleContent(
        courseId: Long,
        cmId: Long,
        forceRefresh: Boolean = false,
    ): Result<CoursePageModuleEntity?> = runCatchingCancellable {
        val current = coursePageDao.getModuleByCmIdOnce(courseId, cmId) ?: return@runCatchingCancellable null
        if (!forceRefresh && !current.pageContentHtml.isNullOrBlank()) {
            return@runCatchingCancellable current
        }
        val html = apiClient.fetchModPageContent(
            courseId = courseId,
            cmId = cmId,
            pageContentFileUrl = current.pageContentFileUrl,
            moduleViewUrl = current.moduleViewUrl,
        )
        val nowMs = System.currentTimeMillis()
        coursePageDao.updatePageContentHtml(current.id, html, nowMs)
        current.copy(pageContentHtml = html, lastSyncedAt = nowMs)
    }

    fun observeCourseForums(courseId: Long): Flow<List<CourseForumEntity>> =
        courseForumDao.observeByCourse(courseId)

    fun observeForum(forumId: Long): Flow<CourseForumEntity?> =
        courseForumDao.observeById(forumId)

    fun observeForumDiscussions(forumId: Long): Flow<List<ForumDiscussionEntity>> =
        forumDiscussionDao.observeByForum(forumId)

    fun observeForumDiscussion(discussionId: Long): Flow<ForumDiscussionEntity?> =
        forumDiscussionDao.observeById(discussionId)

    fun observeWatchedForumActivity(): Flow<List<ForumDiscussionEntity>> =
        forumDiscussionDao.observeWatchedActivity()

    fun observeUnreadWatchedForumCount(): Flow<Int> =
        forumDiscussionDao.observeUnreadWatchedActivityCount()

    suspend fun hasWatchedForumsOrThreads(): Boolean {
        return courseForumDao.getWatchedForumCount() > 0 || forumDiscussionDao.getWatchedThreadCount() > 0
    }

    /**
     * Fetches 1 shared `mod_forum_get_forums_by_courses` batch covering both Announcements courses and watched forums.
     */
    suspend fun fetchSharedForumsBatch(
        includeAnnouncementsScope: AnnouncementNotificationScope?,
        selectedIds: Set<Long> = emptySet(),
        includeWatchedForums: Boolean,
    ): Map<Long, List<ParsedForumInfo>>? {
        val courseIds = linkedSetOf<Long>()
        if (includeAnnouncementsScope != null) {
            resolveCoursesForAnnouncementScope(includeAnnouncementsScope, selectedIds).forEach { courseIds += it.id }
        }
        if (includeWatchedForums) {
            courseForumDao.getWatchedForumsOnce().forEach { courseIds += it.courseId }
        }
        if (courseIds.isEmpty()) return emptyMap()
        return apiClient.fetchAllForumsBatch(courseIds.toList())
    }

    /**
     * Manual refresh of all non-news forums for a course.
     * When a course has exactly 1 forum, also fetches its first page of discussions so the inline view is ready immediately.
     */
    suspend fun refreshCourseForums(courseId: Long): Result<CourseForumsRefreshSummary> {
        return runCatchingCancellable {
            val courseName = courseDao.getCourseById(courseId)?.fullname.orEmpty()
            val fetchResult = apiClient.fetchCourseForums(courseId)
            val existing = courseForumDao.getByCourseOnce(courseId)
            val nowMs = System.currentTimeMillis()
            val mergedForums = ForumSyncRules.mergeForums(
                courseId = courseId,
                courseName = courseName,
                remoteForums = fetchResult.forums,
                existingForums = existing,
                nowMs = nowMs,
            )
            if (mergedForums.isNotEmpty()) {
                courseForumDao.upsertAll(mergedForums)
                courseForumDao.deleteMissingForCourse(courseId, mergedForums.map { it.forumId })
            } else {
                courseForumDao.deleteAllForCourse(courseId)
            }

            var singleForumHasMore = false
            if (mergedForums.size == 1) {
                val single = mergedForums.first()
                val page0 = refreshForumDiscussions(
                    forumId = single.forumId,
                    page = 0,
                    perPage = FORUM_PAGE_SIZE,
                    syncChangedReplies = true,
                ).getOrNull()
                singleForumHasMore = page0?.hasMore ?: false
            }

            recordSectionSynced(courseId, "forums", nowMs)
            CourseForumsRefreshSummary(
                forumCount = mergedForums.size,
                singleForumHasMore = singleForumHasMore,
                usedHtmlFallback = fetchResult.usedHtmlFallback,
            )
        }
    }

    suspend fun refreshForumDiscussions(
        forumId: Long,
        page: Int = 0,
        perPage: Int = FORUM_PAGE_SIZE,
        isBackgroundSync: Boolean = false,
        isSeedOnly: Boolean = false,
        syncChangedReplies: Boolean = false,
    ): Result<ForumDiscussionsRefreshSummary> {
        return runCatchingCancellable {
            val forum = courseForumDao.getById(forumId)
                ?: throw IllegalStateException("Forum not found locally; refresh course forums first")
            val result = apiClient.fetchForumDiscussionsPage(
                courseId = forum.courseId,
                forumId = forum.forumId,
                forumCmId = forum.cmId,
                page = page,
                perPage = perPage,
            )
            val existing = forumDiscussionDao.getByForumOnce(forumId)
            val nowMs = System.currentTimeMillis()
            val merge = ForumSyncRules.mergeDiscussions(
                forum = forum,
                fetched = result.discussions,
                existing = existing,
                nowMs = nowMs,
                isBackgroundSync = isBackgroundSync,
                isSeedOnly = isSeedOnly,
            )
            if (merge.mergedEntities.isNotEmpty()) {
                forumDiscussionDao.upsertAll(merge.mergedEntities)
            }
            if (page == 0 && result.discussions.isNotEmpty()) {
                courseForumDao.updateMeta(
                    forumId = forum.forumId,
                    numDiscussions = maxOf(forum.numDiscussions, result.discussions.size),
                    timeModifiedSec = forum.timeModifiedSec,
                    lastSyncedAt = nowMs,
                )
            }

            // Smart reply sync: only re-fetch threads that ALREADY had locally cached replies
            // (i.e. opened before) and had their cache invalidated by new replies — never prefetch
            // all 25 unseen threads on a cold-start forum load (which triggers Akamai WAF 403 bursts).
            var refreshedRepliesCount = 0
            if (syncChangedReplies && merge.mergedEntities.isNotEmpty() && existing.isNotEmpty()) {
                val existingById = existing.associateBy { it.discussionId }
                val threadsNeedingReplies = merge.mergedEntities.filter { entity ->
                    val prev = existingById[entity.discussionId]
                    prev != null &&
                        !prev.repliesJson.isNullOrBlank() &&
                        entity.replyCount > 0 &&
                        entity.repliesJson.isNullOrBlank()
                }.take(5)
                for (thread in threadsNeedingReplies) {
                    val res = loadForumDiscussionDetail(
                        discussionId = thread.discussionId,
                        forceRefresh = false,
                        markAsRead = false,
                    )
                    if (res.isSuccess) {
                        refreshedRepliesCount++
                    } else if ((res.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                        break
                    }
                }
            }

            ForumDiscussionsRefreshSummary(
                loadedCount = result.discussions.size,
                hasMore = result.hasMore,
                usedHtmlFallback = result.usedHtmlFallback,
                events = merge.events,
                refreshedReplyThreadsCount = refreshedRepliesCount,
            )
        }
    }

    suspend fun loadForumDiscussionDetail(
        discussionId: Long,
        forceRefresh: Boolean = false,
        markAsRead: Boolean = true,
    ): Result<ForumDiscussionEntity?> {
        return runCatchingCancellable {
            val current = forumDiscussionDao.getById(discussionId) ?: return@runCatchingCancellable null
            val needsBody = forceRefresh || current.bodyHtml.isNullOrBlank()
            val needsReplies = forceRefresh || (current.replyCount > 0 && current.repliesJson.isNullOrBlank())
            if (!needsBody && !needsReplies) {
                if (markAsRead && current.hasUnreadActivity) {
                    forumDiscussionDao.markActivityRead(discussionId)
                }
                return@runCatchingCancellable if (markAsRead) current.copy(hasUnreadActivity = false) else current
            }

            val detail = apiClient.fetchAnnouncementDetail(
                discussionId = discussionId,
                needsBodyHtml = needsBody,
                hasReplies = forceRefresh || current.replyCount > 0,
            )
            // Use the exact reply count returned from server (never latch a stale higher count)
            val updatedReplyCount = detail.replies.size
            val latestReplyMs = detail.replies.maxOfOrNull { it.createdAtEpochMs } ?: 0L
            val updatedModMs = maxOf(current.modifiedAtEpochMs, latestReplyMs)

            val updated = current.copy(
                bodyHtml = detail.bodyHtml?.takeIf { it.isNotBlank() } ?: current.bodyHtml,
                bodyPreview = detail.bodyPreview.takeIf { it.isNotBlank() } ?: current.bodyPreview,
                attachmentsJson = if (detail.attachments.isNotEmpty()) {
                    json.encodeToString(detail.attachments)
                } else {
                    current.attachmentsJson
                },
                repliesJson = json.encodeToString(detail.replies),
                replyCount = updatedReplyCount,
                modifiedAtEpochMs = updatedModMs,
                hasUnreadActivity = if (markAsRead) false else current.hasUnreadActivity,
                lastNotifiedReplyCount = if (markAsRead) updatedReplyCount else current.lastNotifiedReplyCount,
                lastNotifiedModifiedAtMs = if (markAsRead) updatedModMs else current.lastNotifiedModifiedAtMs,
                lastSyncedAt = System.currentTimeMillis(),
            )
            forumDiscussionDao.upsert(updated)
            updated
        }
    }

    suspend fun setForumNotifyMode(forumId: Long, mode: String) {
        courseForumDao.updateNotifyMode(forumId, mode)
        if (mode != ForumNotifyMode.OFF) {
            // Seed existing discussions silently so turning on notifications never floods old posts
            val existing = forumDiscussionDao.getByForumOnce(forumId)
            if (existing.isEmpty()) {
                runCatchingCancellable {
                    refreshForumDiscussions(
                        forumId = forumId,
                        page = 0,
                        perPage = 15,
                        isBackgroundSync = false,
                        isSeedOnly = true,
                    )
                }
            }
        }
    }

    suspend fun setThreadWatchReplies(discussionId: Long, watch: Boolean) {
        val current = forumDiscussionDao.getById(discussionId) ?: return
        forumDiscussionDao.updateWatchReplies(
            discussionId = discussionId,
            watchReplies = watch,
            baselineReplyCount = current.replyCount,
            baselineModifiedAtMs = current.modifiedAtEpochMs,
        )
    }

    suspend fun markWatchedForumActivityRead(discussionId: Long) {
        forumDiscussionDao.markActivityRead(discussionId)
    }

    suspend fun markAllWatchedForumActivityRead() {
        forumDiscussionDao.markAllWatchedActivityRead()
    }

    /**
     * Efficiently syncs watched forums & watched threads:
     * - `NEW_TOPICS` forums: 0 idle requests (checked via shared batch `numDiscussions`); 1 request only if changed.
     * - `TOPICS_AND_REPLIES` forums: 1 `mod_forum_get_forum_discussions` call per watched forum.
     * - Individually watched threads: 1 `mod_forum_get_discussion_posts` call per watched thread
     *   (automatically skipped if its parent forum already ran in `TOPICS_AND_REPLIES` mode).
     */
    suspend fun refreshWatchedForumsAndThreads(
        preFetchedAllForums: Map<Long, List<ParsedForumInfo>>? = null,
        isBackgroundSync: Boolean = true,
    ): Result<List<ForumNotificationEvent>> = runCatchingCancellable {
        val watchedForums = courseForumDao.getWatchedForumsOnce()
        val watchedThreads = forumDiscussionDao.getWatchedThreadsOnce()
        if (watchedForums.isEmpty() && watchedThreads.isEmpty()) return@runCatchingCancellable emptyList()

        val events = mutableListOf<ForumNotificationEvent>()
        val syncedReplyForumIds = mutableSetOf<Long>()

        val batchByForumId: Map<Long, ParsedForumInfo> = preFetchedAllForums
            ?.values
            ?.flatten()
            ?.associateBy { it.forumId }
            ?: if (watchedForums.any { it.notifyMode == ForumNotifyMode.NEW_TOPICS }) {
                apiClient.fetchAllForumsBatch(watchedForums.map { it.courseId }.distinct())
                    ?.values
                    ?.flatten()
                    ?.associateBy { it.forumId }
                    .orEmpty()
            } else {
                emptyMap()
            }

        val semaphore = Semaphore(permits = 2)
        val rateLimited = AtomicBoolean(false)
        val forumEvents = coroutineScope {
            watchedForums.map { forum ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (rateLimited.get()) return@withPermit emptyList()
                        val remoteMeta = batchByForumId[forum.forumId]
                        val shouldFetch = when (forum.notifyMode) {
                            ForumNotifyMode.TOPICS_AND_REPLIES -> {
                                syncedReplyForumIds += forum.forumId
                                true
                            }
                            ForumNotifyMode.NEW_TOPICS -> {
                                val existingEmpty = forumDiscussionDao.getByForumOnce(forum.forumId).isEmpty()
                                existingEmpty ||
                                    remoteMeta == null ||
                                    remoteMeta.numDiscussions != forum.numDiscussions
                            }
                            else -> false
                        }

                        if (!shouldFetch) return@withPermit emptyList()

                        val res = refreshForumDiscussions(
                            forumId = forum.forumId,
                            page = 0,
                            perPage = 15,
                            isBackgroundSync = isBackgroundSync,
                        )
                        if ((res.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                            rateLimited.set(true)
                            return@withPermit emptyList()
                        }
                        val summary = res.getOrNull()

                        if (remoteMeta != null) {
                            courseForumDao.updateMeta(
                                forumId = forum.forumId,
                                numDiscussions = remoteMeta.numDiscussions,
                                timeModifiedSec = remoteMeta.timeModifiedSec,
                                lastSyncedAt = System.currentTimeMillis(),
                            )
                        }
                        summary?.events.orEmpty()
                    }
                }
            }.awaitAll().flatten()
        }
        events += forumEvents

        // Individually watched threads not already covered by a TOPICS_AND_REPLIES forum check
        val remainingThreads = watchedThreads.filter { it.forumId !in syncedReplyForumIds }
        val threadEvents = if (rateLimited.get()) {
            emptyList()
        } else {
            coroutineScope {
                remainingThreads.map { thread ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            if (rateLimited.get()) return@withPermit null
                            val res = runCatchingCancellable {
                                val detail = apiClient.fetchAnnouncementDetail(
                                    discussionId = thread.discussionId,
                                    needsBodyHtml = thread.bodyHtml.isNullOrBlank(),
                                    hasReplies = true,
                                )
                                val newCount = detail.replies.size
                                val baseline = thread.lastNotifiedReplyCount
                                val delta = (newCount - baseline).coerceAtLeast(0)
                                val latestReplyMs = detail.replies.maxOfOrNull { it.createdAtEpochMs } ?: thread.modifiedAtEpochMs
                                if (delta > 0) {
                                    val updated = thread.copy(
                                        replyCount = maxOf(thread.replyCount, newCount),
                                        modifiedAtEpochMs = maxOf(thread.modifiedAtEpochMs, latestReplyMs),
                                        repliesJson = json.encodeToString(detail.replies),
                                        hasUnreadActivity = true,
                                        lastNotifiedReplyCount = newCount,
                                        lastNotifiedModifiedAtMs = maxOf(thread.modifiedAtEpochMs, latestReplyMs),
                                        lastSyncedAt = System.currentTimeMillis(),
                                    )
                                    forumDiscussionDao.upsert(updated)
                                    ForumNotificationEvent.NewReplies(updated, newReplyDelta = delta)
                                } else {
                                    null
                                }
                            }
                            if ((res.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                                rateLimited.set(true)
                            }
                            res.getOrNull()
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        }
        events += threadEvents

        events
    }

    /**
     * Refreshes assignments for a course (1 batch call) and optionally refreshes submission statuses
     * with bounded concurrency (3).
     */
    suspend fun refreshCourseAssignments(
        courseId: Long,
        refreshStatuses: Boolean = true,
        forceAllStatuses: Boolean = false,
    ): Result<CourseAssignmentsRefreshSummary> = runCatchingCancellable {
        val course = courseDao.getCourseById(courseId)
        val courseName = course?.fullname.orEmpty()
        val fetched = apiClient.fetchCourseAssignments(courseId = courseId, courseName = courseName)
        val now = System.currentTimeMillis()
        val merged = replaceCourseAssignments(courseId, courseName, fetched.assignments, now, fetched.usedHtmlFallback)

        if (refreshStatuses && merged.isNotEmpty()) {
            val candidates = merged.filter { item ->
                forceAllStatuses ||
                    item.statusSyncedAt <= 0L ||
                    !item.isGraded ||
                    item.effectiveDueDateMs > now - 14L * 24L * 60L * 60L * 1000L
            }.sortedWith(
                compareBy<AssignmentEntity>(
                    { it.isGraded },
                    { it.effectiveDueDateMs == 0L || it.effectiveDueDateMs < now - 14L * 24L * 60L * 60L * 1000L },
                    { if (it.effectiveDueDateMs > 0L) it.effectiveDueDateMs else Long.MAX_VALUE },
                ),
            )
            val toRefresh = if (forceAllStatuses) candidates else candidates.take(10)
            refreshAssignmentStatusesBounded(toRefresh)
        }

        CourseAssignmentsRefreshSummary(
            totalCount = merged.size,
            usedHtmlFallback = fetched.usedHtmlFallback,
        )
    }

    /**
     * Refreshes submission status, extensions, submitted files, grade, and TA feedback for one assignment.
     */
    suspend fun refreshAssignmentDetail(assignId: Long): Result<AssignmentEntity> = runCatchingCancellable {
        val current = assignmentDao.getById(assignId)
            ?: throw IllegalStateException("Assignment #$assignId not found in cache")
        val status = apiClient.fetchAssignmentSubmissionStatus(
            assignId = current.assignId,
            cmId = current.cmId,
        )
        val now = System.currentTimeMillis()
        val updated = applyAssignmentStatus(current, status, now)
        assignmentDao.upsert(updated)
        updated
    }

    /**
     * Batch-fetches assignments across multiple courses in 1 Mobile REST call (used by global Upcoming Deadlines).
     */
    suspend fun refreshAllAssignmentsBatch(
        courseIds: List<Long>,
        refreshOpenStatuses: Boolean = true,
    ): Result<DeadlineBatchSummary> = runCatchingCancellable {
        if (courseIds.isEmpty()) return@runCatchingCancellable DeadlineBatchSummary(0, 0)
        val coursesById = courseDao.getAllCoursesOnce().associateBy { it.id }
        val batch = apiClient.fetchAssignmentsBatch(courseIds)
            ?: throw IllegalStateException("Failed to fetch assignments from Moodle Mobile API")
        val now = System.currentTimeMillis()
        // A missing key is an unverified course. Never prune it or advance its sync time.
        val allMerged = batch.flatMap { (cid, items) ->
            replaceCourseAssignments(cid, coursesById[cid]?.fullname.orEmpty(), items, now)
        }

        if (refreshOpenStatuses && allMerged.isNotEmpty()) {
            // Prioritize upcoming / recently-due / never-synced assignments for status checks
            val statusTargets = allMerged.filter { item ->
                !item.isGraded && (
                    item.statusSyncedAt <= 0L ||
                        item.effectiveDueDateMs == 0L ||
                        item.effectiveDueDateMs >= now - 10L * 24L * 60L * 60L * 1000L
                    )
            }.sortedWith(
                compareBy<AssignmentEntity>(
                    { it.effectiveDueDateMs == 0L || it.effectiveDueDateMs < now - 10L * 24L * 60L * 60L * 1000L },
                    { if (it.effectiveDueDateMs > 0L) it.effectiveDueDateMs else Long.MAX_VALUE },
                ),
            ).take(12)
            refreshAssignmentStatusesBounded(statusTargets)
        }
        DeadlineBatchSummary(allMerged.size, courseIds.distinct().size - batch.size)
    }

    private suspend fun replaceCourseAssignments(
        courseId: Long,
        courseName: String,
        items: List<ParsedAssignment>,
        now: Long,
        fromHtml: Boolean = false,
    ): List<AssignmentEntity> = database.withTransaction {
        val existing = assignmentDao.getByCourseOnce(courseId)
        val byId = existing.associateBy { it.assignId }
        val byModule = existing.filter { it.cmId > 0L }.associateBy { it.cmId }
        if (fromHtml) {
            requireHtmlCoverage(existing.map { it.cmId }, items.map { it.cmId })
        }
        val merged = items.map { parsed ->
            val prev = if (fromHtml) byModule[parsed.cmId] else byId[parsed.assignId] ?: byModule[parsed.cmId]
            // HTML provides module IDs only. Retain the REST identity and local state when available.
            val row = if (fromHtml && prev != null) parsed.copy(assignId = prev.assignId) else parsed
            mergeAssignmentEntity(row, prev, courseName, now)
        }
        if (merged.isEmpty()) {
            assignmentDao.deleteAllForCourse(courseId)
        } else {
            assignmentDao.upsertAll(merged)
            assignmentDao.deleteMissingForCourse(courseId, merged.map { it.assignId })
        }
        recordSectionSynced(courseId, "assignments", now)
        merged
    }

    private suspend fun refreshAssignmentStatusesBounded(items: List<AssignmentEntity>) = coroutineScope {
        if (items.isEmpty()) return@coroutineScope
        val sem = Semaphore(permits = 2)
        val rateLimited = AtomicBoolean(false)
        val now = System.currentTimeMillis()
        val updated = items.map { item ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    if (rateLimited.get()) return@withPermit null
                    val res = runCatchingCancellable {
                        val status = apiClient.fetchAssignmentSubmissionStatus(
                            assignId = item.assignId,
                            cmId = item.cmId,
                        )
                        applyAssignmentStatus(item, status, now)
                    }
                    if ((res.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                        rateLimited.set(true)
                    }
                    res.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
        if (updated.isNotEmpty()) {
            assignmentDao.upsertAll(updated)
        }
    }

    /**
     * Refreshes detailed grade items & categories for a course (`gradereport_user_get_grade_items`)
     * and updates its `CourseGradeSummaryEntity` from the `itemtype == "course"` row.
     * Also computes any newly published/updated grades or new feedback compared to cached Room state.
     */
    suspend fun refreshCourseGrades(courseId: Long): Result<CourseGradesRefreshSummary> = runCatchingCancellable {
        val course = courseDao.getCourseById(courseId)
        val courseName = course?.fullname.orEmpty()
        val fetched = apiClient.fetchCourseGrades(courseId = courseId, courseName = courseName)
        val now = System.currentTimeMillis()

        CourseGradesRefreshWriter.replaceAtomically(
            store = courseGradesRefreshStore,
            courseId = courseId,
            courseName = courseName,
            fetchedItems = fetched.items,
            usedHtmlFallback = fetched.usedHtmlFallback,
            nowMs = now,
        )
    }

    private val courseGradesRefreshStore = object : CourseGradesRefreshStore {
        override suspend fun <T> runInTransaction(block: suspend () -> T): T =
            database.withTransaction { block() }

        override suspend fun getGradeItemsByCourseOnce(courseId: Long): List<CourseGradeItemEntity> =
            courseGradeDao.getItemsByCourseOnce(courseId)

        override suspend fun getSectionLastSyncedAt(courseId: Long, sectionKey: String): Long =
            this@MoodleRepository.getSectionLastSyncedAt(courseId, sectionKey)

        override suspend fun deleteItemsForCourse(courseId: Long) =
            courseGradeDao.deleteItemsForCourse(courseId)

        override suspend fun upsertItems(items: List<CourseGradeItemEntity>) =
            courseGradeDao.upsertItems(items)

        override suspend fun upsertSummary(summary: CourseGradeSummaryEntity) =
            courseGradeDao.upsertSummary(summary)

        override suspend fun deleteSummaryForCourse(courseId: Long) =
            courseGradeDao.deleteSummaryForCourse(courseId)

        override suspend fun recordSectionSynced(courseId: Long, sectionKey: String, syncedAtMs: Long) =
            this@MoodleRepository.recordSectionSynced(courseId, sectionKey, syncedAtMs)
    }

    /**
     * Background grade check across monitored courses with bounded concurrency (2) and Akamai WAF
     * circuit-breaker short-circuiting. First sync per course seeds silently (0 notifications).
     */
    suspend fun refreshMultipleCoursesGradesForNotifications(
        scope: AnnouncementNotificationScope? = null,
    ): Result<List<GradeNotificationEvent>> = runCatchingCancellable {
        val courses = resolveCoursesForAnnouncementScope(scope)
        if (courses.isEmpty()) return@runCatchingCancellable emptyList()

        val semaphore = Semaphore(permits = 2)
        val rateLimited = AtomicBoolean(false)
        coroutineScope {
            courses.map { course ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (rateLimited.get()) return@withPermit emptyList()
                        val res = refreshCourseGrades(course.id)
                        if ((res.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                            rateLimited.set(true)
                            return@withPermit emptyList()
                        }
                        res.getOrNull()?.notificationEvents.orEmpty()
                    }
                }
            }.awaitAll().flatten()
        }
    }

    /**
     * Fetches final course grades across all enrolled courses in 1 batch Mobile REST call.
     */
    suspend fun refreshOverviewGrades(): Result<Int> = runCatchingCancellable {
        val overview = apiClient.fetchOverviewCourseGrades()
        val coursesById = courseDao.getAllCoursesOnce().associateBy { it.id }
        val now = System.currentTimeMillis()
        val summaries = overview.map { item ->
            CourseGradeSummaryEntity(
                courseId = item.courseId,
                courseName = coursesById[item.courseId]?.fullname ?: "Course #${item.courseId}",
                gradeFormatted = item.gradeFormatted.ifBlank { "-" },
                rawGrade = item.rawGrade,
                rank = item.rank,
                lastSyncedAt = now,
            )
        }
        if (summaries.isNotEmpty()) {
            courseGradeDao.upsertSummaries(summaries)
        }
        summaries.size
    }

    private fun mergeAssignmentEntity(
        parsed: ParsedAssignment,
        prev: AssignmentEntity?,
        fallbackCourseName: String,
        nowMs: Long,
    ): AssignmentEntity {
        val introAttachmentsJson = if (parsed.introAttachments.isNotEmpty()) {
            json.encodeToString(parsed.introAttachments)
        } else {
            prev?.introAttachmentsJson
        }
        return AssignmentEntity(
            assignId = parsed.assignId,
            cmId = parsed.cmId.takeIf { it > 0L } ?: (prev?.cmId ?: 0L),
            courseId = parsed.courseId,
            courseName = parsed.courseName.ifBlank { fallbackCourseName.ifBlank { prev?.courseName.orEmpty() } },
            name = parsed.name,
            introHtml = parsed.introHtml.ifBlank { prev?.introHtml.orEmpty() },
            activityHtml = parsed.activityHtml.ifBlank { prev?.activityHtml.orEmpty() },
            dueDateMs = parsed.dueDateMs.takeIf { it > 0L } ?: (prev?.dueDateMs ?: 0L),
            allowSubmissionsFromMs = parsed.allowSubmissionsFromMs.takeIf { it > 0L }
                ?: (prev?.allowSubmissionsFromMs ?: 0L),
            cutoffDateMs = parsed.cutoffDateMs.takeIf { it > 0L } ?: (prev?.cutoffDateMs ?: 0L),
            extensionDueDateMs = prev?.extensionDueDateMs ?: 0L,
            maxGrade = parsed.maxGrade.takeIf { it != 0 } ?: (prev?.maxGrade ?: 0),
            isTeamSubmission = parsed.isTeamSubmission || (prev?.isTeamSubmission ?: false),
            noSubmissions = parsed.noSubmissions,
            introAttachmentsJson = introAttachmentsJson,
            submissionStatus = prev?.submissionStatus ?: "unknown",
            gradingStatus = prev?.gradingStatus ?: "notgraded",
            isGraded = prev?.isGraded ?: false,
            isLocked = prev?.isLocked ?: false,
            submittedAtMs = prev?.submittedAtMs ?: 0L,
            submittedFilesJson = prev?.submittedFilesJson,
            submittedTextHtml = prev?.submittedTextHtml.orEmpty(),
            gradeForDisplay = prev?.gradeForDisplay.orEmpty(),
            gradedAtMs = prev?.gradedAtMs ?: 0L,
            feedbackCommentHtml = prev?.feedbackCommentHtml.orEmpty(),
            feedbackFilesJson = prev?.feedbackFilesJson,
            assignUrl = parsed.assignUrl.ifBlank { prev?.assignUrl.orEmpty() },
            statusSyncedAt = prev?.statusSyncedAt ?: 0L,
            lastSyncedAt = nowMs,
            lastRemindedDueMs = prev?.lastRemindedDueMs ?: 0L,
            isMuted = prev?.isMuted ?: false,
        )
    }

    private fun applyAssignmentStatus(
        current: AssignmentEntity,
        status: ParsedAssignmentStatus,
        nowMs: Long,
    ): AssignmentEntity {
        val mergedIntroAtts = if (status.extraIntroAttachments.isNotEmpty()) {
            val existing = decodeAttachments(current.introAttachmentsJson)
            val seen = LinkedHashSet<String>()
            val combined = (existing + status.extraIntroAttachments).filter { att ->
                seen.add(att.fileUrl.substringBefore('?') + "|" + att.filename)
            }
            json.encodeToString(combined)
        } else {
            current.introAttachmentsJson
        }
        return current.copy(
            activityHtml = status.activityHtml.ifBlank { current.activityHtml },
            introAttachmentsJson = mergedIntroAtts,
            submissionStatus = status.submissionStatus,
            gradingStatus = status.gradingStatus,
            isGraded = status.isGraded,
            isLocked = status.isLocked,
            extensionDueDateMs = status.extensionDueDateMs,
            submittedAtMs = status.submittedAtMs,
            submittedFilesJson = if (status.submittedFiles.isNotEmpty()) {
                json.encodeToString(status.submittedFiles)
            } else {
                null
            },
            submittedTextHtml = status.submittedTextHtml,
            gradeForDisplay = status.gradeForDisplay,
            gradedAtMs = status.gradedAtMs,
            feedbackCommentHtml = status.feedbackCommentHtml,
            feedbackFilesJson = if (status.feedbackFiles.isNotEmpty()) {
                json.encodeToString(status.feedbackFiles)
            } else {
                null
            },
            statusSyncedAt = nowMs,
            lastSyncedAt = nowMs,
        )
    }

    private fun decodeAttachments(raw: String?): List<AnnouncementAttachment> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatchingCancellable { json.decodeFromString<List<AnnouncementAttachment>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * Refreshes all visible quizzes for a course (`mod_quiz_get_quizzes_by_courses`, HTML fallback)
     * and optionally updates student attempt/grade statuses with bounded concurrency (2) & WAF protection.
     */
    suspend fun refreshCourseQuizzes(
        courseId: Long,
        refreshStatuses: Boolean = true,
        forceAllStatuses: Boolean = false,
    ): Result<CourseQuizzesRefreshSummary> = runCatchingCancellable {
        val course = courseDao.getCourseById(courseId)
        val courseName = course?.fullname.orEmpty()
        val fetched = apiClient.fetchCourseQuizzes(courseId = courseId, courseName = courseName)
        val now = System.currentTimeMillis()
        val merged = replaceCourseQuizzes(courseId, courseName, fetched.quizzes, now, fetched.usedHtmlFallback)

        if (refreshStatuses && merged.isNotEmpty()) {
            val candidates = merged.filter { item ->
                forceAllStatuses ||
                    item.statusSyncedAt <= 0L ||
                    item.hasInProgressAttempt ||
                    item.bestGradeRaw == null ||
                    item.timeCloseMs == 0L ||
                    item.timeCloseMs > now - 14L * 24L * 60L * 60L * 1000L
            }.sortedWith(
                compareBy<QuizEntity>(
                    { !it.hasInProgressAttempt },
                    { it.bestGradeRaw != null },
                    { it.timeCloseMs == 0L || it.timeCloseMs < now - 14L * 24L * 60L * 60L * 1000L },
                    { if (it.timeCloseMs > 0L) it.timeCloseMs else Long.MAX_VALUE },
                ),
            )
            val toRefresh = if (forceAllStatuses) candidates else candidates.take(8)
            refreshQuizStatusesBounded(toRefresh)
        }

        CourseQuizzesRefreshSummary(
            totalCount = merged.size,
            usedHtmlFallback = fetched.usedHtmlFallback,
        )
    }

    /**
     * Batch-fetches quizzes across multiple courses in 1 Mobile REST call (used by global Deadlines).
     */
    suspend fun refreshAllQuizzesBatch(
        courseIds: List<Long>,
        refreshOpenStatuses: Boolean = true,
    ): Result<DeadlineBatchSummary> = runCatchingCancellable {
        if (courseIds.isEmpty()) return@runCatchingCancellable DeadlineBatchSummary(0, 0)
        val coursesById = courseDao.getAllCoursesOnce().associateBy { it.id }
        val courseNamesById = coursesById.mapValues { it.value.fullname }
        val batch = apiClient.fetchQuizzesBatch(courseIds, courseNamesById)
            ?: throw IllegalStateException("Failed to fetch quizzes from Moodle Mobile API")
        val now = System.currentTimeMillis()
        // A missing key is an unverified course. Never prune it or advance its sync time.
        val allMerged = batch.flatMap { (cid, items) ->
            replaceCourseQuizzes(cid, coursesById[cid]?.fullname.orEmpty(), items, now)
        }

        if (refreshOpenStatuses && allMerged.isNotEmpty()) {
            val statusTargets = allMerged.filter { item ->
                item.hasInProgressAttempt ||
                    item.statusSyncedAt <= 0L ||
                    (item.bestGradeRaw == null && (item.timeCloseMs == 0L || item.timeCloseMs >= now - 10L * 24L * 60L * 60L * 1000L))
            }.sortedWith(
                compareBy<QuizEntity>(
                    { !it.hasInProgressAttempt },
                    { it.timeCloseMs == 0L || it.timeCloseMs < now - 10L * 24L * 60L * 60L * 1000L },
                    { if (it.timeCloseMs > 0L) it.timeCloseMs else Long.MAX_VALUE },
                ),
            ).take(10)
            refreshQuizStatusesBounded(statusTargets)
        }
        DeadlineBatchSummary(allMerged.size, courseIds.distinct().size - batch.size)
    }

    private suspend fun replaceCourseQuizzes(
        courseId: Long,
        courseName: String,
        items: List<ParsedQuiz>,
        now: Long,
        fromHtml: Boolean = false,
    ): List<QuizEntity> = database.withTransaction {
        val existing = quizDao.getByCourseOnce(courseId)
        val byId = existing.associateBy { it.quizId }
        val byModule = existing.filter { it.cmId > 0L }.associateBy { it.cmId }
        if (fromHtml) {
            requireHtmlCoverage(existing.map { it.cmId }, items.map { it.cmId })
        }
        val merged = items.map { parsed ->
            val prev = if (fromHtml) byModule[parsed.cmId] else byId[parsed.quizId] ?: byModule[parsed.cmId]
            // A new HTML placeholder uses a module ID, which can collide with a real quiz ID.
            if (fromHtml && prev == null && quizDao.getById(parsed.quizId) != null) {
                throw IncompleteDeadlineResponse("html_id_collision")
            }
            // HTML provides module IDs only. Retain the REST identity and local state when available.
            val row = if (fromHtml && prev != null) parsed.copy(quizId = prev.quizId) else parsed
            mergeQuizEntity(row, prev, courseName, now)
        }
        if (merged.isEmpty()) {
            quizDao.deleteAllForCourse(courseId)
        } else {
            quizDao.upsertAll(merged)
            quizDao.deleteMissingForCourse(courseId, merged.map { it.quizId })
        }
        recordSectionSynced(courseId, "quizzes", now)
        merged
    }

    /**
     * On-demand detail refresh for a single quiz: fetches attempts, best grade, AND access rules.
     * If the quiz is not yet cached (e.g., opened straight from Course Page), syncs the course's quizzes first.
     */
    suspend fun refreshQuizDetail(
        quizId: Long,
        courseIdHint: Long = -1L,
    ): Result<QuizEntity> = runCatchingCancellable {
        var current = quizDao.getById(quizId) ?: quizDao.getByCmId(quizId)
        if (current == null && courseIdHint > 0L) {
            refreshCourseQuizzes(courseId = courseIdHint, refreshStatuses = false).getOrThrow()
            current = quizDao.getById(quizId) ?: quizDao.getByCmId(quizId)
        }
        val entity = current ?: throw IllegalStateException("Quiz #$quizId not found in cache")
        val status = apiClient.fetchQuizStatus(
            quizId = entity.quizId,
            cmId = entity.cmId,
            maxGrade = entity.maxGrade,
            sumGrades = entity.sumGrades,
            includeAccessInfo = true,
        )
        val now = System.currentTimeMillis()
        val updated = applyQuizStatus(entity, status, now)
        quizDao.upsert(updated)
        updated
    }

    /**
     * Strictly read-only: fetches questions for an ALREADY EXISTING attempt (in-progress or finished review)
     * and caches the parsed questions in Room for offline viewing. Never starts or submits an attempt.
     */
    suspend fun loadQuizAttemptQuestions(
        quizId: Long,
        attemptId: Long,
        isReview: Boolean,
        forceRefresh: Boolean = false,
    ): Result<QuizAttemptDetailEntity> = runCatchingCancellable {
        val cached = quizDao.getAttemptDetail(attemptId)
        if (!forceRefresh && cached != null && cached.isReview && isReview && cached.questionsJson.isNotBlank()) {
            return@runCatchingCancellable cached
        }
        val quiz = quizDao.getById(quizId)
        val payload = apiClient.fetchQuizAttemptQuestions(
            attemptId = attemptId,
            isReview = isReview,
            maxGrade = quiz?.maxGrade ?: 0.0,
        )
        val now = System.currentTimeMillis()
        val detail = QuizAttemptDetailEntity(
            attemptId = attemptId,
            quizId = quiz?.quizId ?: quizId,
            courseId = quiz?.courseId ?: 0L,
            attemptNumber = payload.attemptNumber,
            state = payload.state,
            isReview = isReview,
            gradeFormatted = payload.gradeFormatted,
            overallFeedbackHtml = payload.overallFeedbackHtml,
            questionsJson = MoodleQuizParsers.encodeQuestions(payload.questions),
            lastSyncedAt = now,
        )
        quizDao.upsertAttemptDetail(detail)
        detail
    }

    private suspend fun refreshQuizStatusesBounded(items: List<QuizEntity>) = coroutineScope {
        if (items.isEmpty()) return@coroutineScope
        val sem = Semaphore(permits = 2)
        val rateLimited = AtomicBoolean(false)
        val now = System.currentTimeMillis()
        val updated = items.map { item ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    if (rateLimited.get()) return@withPermit null
                    val res = runCatchingCancellable {
                        val status = apiClient.fetchQuizStatus(
                            quizId = item.quizId,
                            cmId = item.cmId,
                            maxGrade = item.maxGrade,
                            sumGrades = item.sumGrades,
                            includeAccessInfo = false,
                        )
                        applyQuizStatus(item, status, now)
                    }
                    if ((res.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                        rateLimited.set(true)
                    }
                    res.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
        if (updated.isNotEmpty()) {
            quizDao.upsertAll(updated)
        }
    }

    private fun mergeQuizEntity(
        parsed: ParsedQuiz,
        prev: QuizEntity?,
        fallbackCourseName: String,
        nowMs: Long,
    ): QuizEntity {
        val attachmentsJson = if (parsed.introAttachments.isNotEmpty()) {
            json.encodeToString(parsed.introAttachments)
        } else {
            prev?.introAttachmentsJson
        }
        return QuizEntity(
            quizId = parsed.quizId,
            cmId = if (parsed.cmId > 0L) parsed.cmId else (prev?.cmId ?: 0L),
            courseId = if (parsed.courseId > 0L) parsed.courseId else (prev?.courseId ?: 0L),
            courseName = parsed.courseName.ifBlank { fallbackCourseName.ifBlank { prev?.courseName.orEmpty() } },
            name = parsed.name.ifBlank { prev?.name.orEmpty() },
            introHtml = parsed.introHtml.ifBlank { prev?.introHtml.orEmpty() },
            introAttachmentsJson = attachmentsJson,
            timeOpenMs = if (parsed.timeOpenMs > 0L) parsed.timeOpenMs else (prev?.timeOpenMs ?: 0L),
            timeCloseMs = if (parsed.timeCloseMs > 0L) parsed.timeCloseMs else (prev?.timeCloseMs ?: 0L),
            timeLimitSec = if (parsed.timeLimitSec > 0) parsed.timeLimitSec else (prev?.timeLimitSec ?: 0),
            overdueHandling = parsed.overdueHandling.ifBlank { prev?.overdueHandling.orEmpty() },
            gracePeriodSec = if (parsed.gracePeriodSec > 0) parsed.gracePeriodSec else (prev?.gracePeriodSec ?: 0),
            maxAttempts = parsed.maxAttempts,
            gradeMethod = parsed.gradeMethod,
            maxGrade = if (parsed.maxGrade > 0.0) parsed.maxGrade else (prev?.maxGrade ?: 0.0),
            sumGrades = if (parsed.sumGrades > 0.0) parsed.sumGrades else (prev?.sumGrades ?: 0.0),
            hasQuestions = parsed.hasQuestions,
            hasPassword = parsed.hasPassword || (prev?.hasPassword ?: false),
            attemptCount = prev?.attemptCount ?: 0,
            hasInProgressAttempt = prev?.hasInProgressAttempt ?: false,
            inProgressAttemptId = prev?.inProgressAttemptId ?: 0L,
            inProgressTimeStartMs = prev?.inProgressTimeStartMs ?: 0L,
            bestGradeRaw = prev?.bestGradeRaw,
            bestGradeFormatted = prev?.bestGradeFormatted.orEmpty(),
            latestAttemptState = prev?.latestAttemptState.orEmpty(),
            latestFinishedAtMs = prev?.latestFinishedAtMs ?: 0L,
            attemptsJson = prev?.attemptsJson,
            accessRulesJson = prev?.accessRulesJson,
            preventAccessReasonsJson = prev?.preventAccessReasonsJson,
            canReviewMyAttempts = prev?.canReviewMyAttempts ?: true,
            quizUrl = parsed.quizUrl.ifBlank { prev?.quizUrl.orEmpty() },
            statusSyncedAt = prev?.statusSyncedAt ?: 0L,
            lastSyncedAt = nowMs,
            lastRemindedCloseMs = prev?.lastRemindedCloseMs ?: 0L,
            isMuted = prev?.isMuted ?: false,
        )
    }

    private fun applyQuizStatus(
        current: QuizEntity,
        status: ParsedQuizStatus,
        nowMs: Long,
    ): QuizEntity {
        val inProgress = status.attempts.lastOrNull { it.state == "inprogress" || it.state == "overdue" }
        val latest = status.attempts.lastOrNull()
        val latestFinished = status.attempts.lastOrNull { it.state == "finished" }
        val bestFormatted = status.bestGradeFormatted.ifBlank {
            status.attempts.mapNotNull { it.scaledGradeFormatted.takeIf(String::isNotBlank) }.lastOrNull().orEmpty()
        }
        val access = status.accessInfo
        return current.copy(
            introHtml = current.introHtml.ifBlank { status.introHtmlFallback.orEmpty() },
            attemptCount = status.attempts.size,
            hasInProgressAttempt = inProgress != null,
            inProgressAttemptId = inProgress?.attemptId ?: 0L,
            inProgressTimeStartMs = inProgress?.timeStartMs ?: 0L,
            bestGradeRaw = status.bestGradeRaw ?: current.bestGradeRaw,
            bestGradeFormatted = bestFormatted.ifBlank { current.bestGradeFormatted },
            latestAttemptState = latest?.state.orEmpty(),
            latestFinishedAtMs = latestFinished?.timeFinishMs ?: current.latestFinishedAtMs,
            attemptsJson = MoodleQuizParsers.encodeAttempts(status.attempts),
            accessRulesJson = access?.let { MoodleQuizParsers.encodeStringList(it.accessRules) }
                ?: current.accessRulesJson,
            preventAccessReasonsJson = access?.let { MoodleQuizParsers.encodeStringList(it.preventAccessReasons) }
                ?: current.preventAccessReasonsJson,
            canReviewMyAttempts = access?.canReviewMyAttempts ?: current.canReviewMyAttempts,
            statusSyncedAt = nowMs,
            lastSyncedAt = maxOf(current.lastSyncedAt, nowMs),
        )
    }

    /**
     * Discovers all `mod_zoom` activities on the course page (syncing Course Page first if requested
     * or not yet cached/stale), fetches each `/mod/zoom/view.php?id=<cmId>` page with bounded
     * concurrency (2), and caches the parsed upcoming meetings in Room.
     */
    suspend fun refreshCourseZoomLinks(
        courseId: Long,
        forceRefreshCoursePage: Boolean = false,
    ): Result<CourseZoomRefreshSummary> = runCatchingCancellable {
        val now = System.currentTimeMillis()
        val pageSyncedAt = getSectionLastSyncedAt(courseId, "course_page")
        var pageModules = coursePageDao.getModulesByCourseOnce(courseId)
        val shouldSyncPage = forceRefreshCoursePage ||
            pageModules.isEmpty() ||
            CourseSectionSyncRules.isStale(pageSyncedAt, now)

        if (shouldSyncPage) {
            val pageRes = refreshCoursePageAndFiles(courseId)
            if (pageRes.isFailure && pageModules.isEmpty()) {
                throw pageRes.exceptionOrNull() ?: IllegalStateException("Failed to load course modules")
            }
            pageModules = coursePageDao.getModulesByCourseOnce(courseId)
        }

        val zoomActivities = pageModules.filter { it.modName.equals("zoom", ignoreCase = true) && it.cmId > 0L }
        val directZoomCount = pageModules.count { mod ->
            MoodleZoomParsers.isDirectZoomCourseModule(
                modName = mod.modName,
                name = mod.name,
                destinationUrl = mod.destinationUrl,
                moduleViewUrl = mod.moduleViewUrl,
            )
        }

        if (zoomActivities.isEmpty()) {
            zoomMeetingDao.deleteAllForCourse(courseId)
            recordSectionSynced(courseId, "zoom", now)
            return@runCatchingCancellable CourseZoomRefreshSummary(
                zoomActivitiesCount = 0,
                meetingsCount = 0,
                directLinksCount = directZoomCount,
            )
        }

        val sem = Semaphore(permits = 2)
        val fetchResults = coroutineScope {
            zoomActivities.map { mod ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        runCatchingCancellable {
                            apiClient.fetchZoomActivityMeetings(
                                courseId = courseId,
                                cmId = mod.cmId,
                                activityName = mod.name,
                                moduleViewUrl = mod.moduleViewUrl,
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        val failures = fetchResults.mapNotNull { it.exceptionOrNull() }
        if (failures.size == fetchResults.size) {
            throw failures.first()
        }

        val syncedAt = System.currentTimeMillis()
        val entities = fetchResults
            .mapNotNull { it.getOrNull() }
            .flatMap { page ->
                page.meetings.map { m ->
                    ZoomMeetingEntity(
                        id = m.id,
                        courseId = courseId,
                        cmId = m.cmId,
                        activityName = m.activityName,
                        activityUrl = m.activityUrl,
                        topic = m.topic,
                        host = m.host,
                        startTimeText = m.startTimeText,
                        startTimeEpochMs = m.startTimeEpochMs,
                        modeText = m.modeText,
                        durationMinutes = m.durationMinutes,
                        joinUrl = m.joinUrl,
                        sortOrder = m.sortOrder,
                        lastSyncedAt = syncedAt,
                    )
                }
            }

        zoomMeetingDao.deleteAllForCourse(courseId)
        if (entities.isNotEmpty()) {
            zoomMeetingDao.upsertAll(entities)
        }
        recordSectionSynced(courseId, "zoom", syncedAt)

        CourseZoomRefreshSummary(
            zoomActivitiesCount = zoomActivities.size,
            meetingsCount = entities.size,
            directLinksCount = directZoomCount,
        )
    }

    /**
     * Refreshes ALL data for a course with bounded concurrency (2 sections at a time)
     * so Akamai Edge WAF burst thresholds are never tripped:
     * recordings, file index (+ course page & Zoom links), announcements, forums/discussions,
     * assignments, quizzes, and grades.
     */
    suspend fun refreshEverythingForCourse(courseId: Long): Result<CourseFullRefreshSummary> = runCatchingCancellable {
        coroutineScope {
            val sectionSem = Semaphore(permits = 2)
            val lecturesDeferred = async(Dispatchers.IO) {
                sectionSem.withPermit { refreshCourseLectures(courseId) }
            }
            val filesAndZoomDeferred = async(Dispatchers.IO) {
                val filesRes = sectionSem.withPermit { refreshCourseFiles(courseId) }
                val zoomRes = sectionSem.withPermit {
                    refreshCourseZoomLinks(courseId = courseId, forceRefreshCoursePage = false)
                }
                filesRes to zoomRes
            }
            val announcementsDeferred = async(Dispatchers.IO) {
                sectionSem.withPermit {
                    refreshCourseAnnouncements(courseId = courseId, isBackgroundSync = false)
                }
            }
            val forumsDeferred = async(Dispatchers.IO) {
                sectionSem.withPermit {
                    val forumsResult = refreshCourseForums(courseId)
                    val forums = courseForumDao.getByCourseOnce(courseId)
                    var syncedThreads = 0
                    if (forums.size > 1 && forumsResult.isSuccess) {
                        for (forum in forums) {
                            val pageRes = refreshForumDiscussions(
                                forumId = forum.forumId,
                                page = 0,
                                perPage = FORUM_PAGE_SIZE,
                                syncChangedReplies = false,
                            )
                            pageRes.getOrNull()?.let { syncedThreads += it.loadedCount }
                            if ((pageRes.exceptionOrNull() as? MoodleRestException)?.isWafOrRateLimit == true) {
                                break
                            }
                        }
                    } else if (forums.size == 1) {
                        syncedThreads = forumDiscussionDao.getByForumOnce(forums.first().forumId).size
                    }
                    forumsResult.map { it.forumCount to syncedThreads }
                }
            }
            val assignmentsDeferred = async(Dispatchers.IO) {
                sectionSem.withPermit {
                    refreshCourseAssignments(courseId = courseId, refreshStatuses = true)
                }
            }
            val quizzesDeferred = async(Dispatchers.IO) {
                sectionSem.withPermit {
                    refreshCourseQuizzes(courseId = courseId, refreshStatuses = true)
                }
            }
            val gradesDeferred = async(Dispatchers.IO) {
                sectionSem.withPermit {
                    refreshCourseGrades(courseId = courseId)
                }
            }

            val lecturesRes = lecturesDeferred.await()
            val (filesRes, zoomRes) = filesAndZoomDeferred.await()
            val announcementsRes = announcementsDeferred.await()
            val forumsRes = forumsDeferred.await()
            val assignmentsRes = assignmentsDeferred.await()
            val quizzesRes = quizzesDeferred.await()
            val gradesRes = gradesDeferred.await()

            val allResults = listOf(
                lecturesRes,
                filesRes,
                zoomRes,
                announcementsRes,
                forumsRes,
                assignmentsRes,
                quizzesRes,
                gradesRes,
            )
            val failures = allResults.count { it.isFailure }
            if (failures == allResults.size) {
                throw lecturesRes.exceptionOrNull()
                    ?: filesRes.exceptionOrNull()
                    ?: zoomRes.exceptionOrNull()
                    ?: announcementsRes.exceptionOrNull()
                    ?: forumsRes.exceptionOrNull()
                    ?: assignmentsRes.exceptionOrNull()
                    ?: quizzesRes.exceptionOrNull()
                    ?: gradesRes.exceptionOrNull()
                    ?: IllegalStateException("Failed to sync course")
            }

            val (forumCount, threadCount) = forumsRes.getOrDefault(0 to 0)
            CourseFullRefreshSummary(
                lecturesCount = lecturesRes.getOrNull()?.size ?: 0,
                filesCount = filesRes.getOrNull()?.totalCount ?: 0,
                forumsCount = forumCount,
                forumThreadsCount = threadCount,
                assignmentsCount = assignmentsRes.getOrNull()?.totalCount ?: 0,
                quizzesCount = quizzesRes.getOrNull()?.totalCount ?: 0,
                gradesCount = gradesRes.getOrNull()?.itemCount ?: 0,
                zoomMeetingsCount = zoomRes.getOrNull()?.meetingsCount ?: 0,
                partialFailures = failures,
            )
        }
    }

    suspend fun clearAllUserData() {
        courseSnapshotCache.clear()
        database.withTransaction {
            courseDao.clearAll()
            lectureDao.clearAll()
            watchProgressDao.clearAll()
            downloadDao.clearAll()
            announcementDao.clearAll()
            database.apiErrorLogDao().clearAll()
            courseFileDao.clearAll()
            courseForumDao.clearAll()
            forumDiscussionDao.clearAll()
            assignmentDao.clearAll()
            courseGradeDao.clearAllItems()
            courseGradeDao.clearAllSummaries()
            watchlistDao.clearAll()
            courseSectionSyncDao.clearAll()
            coursePageDao.clearAllSections()
            coursePageDao.clearAllModules()
            quizDao.clearAll()
            quizDao.clearAllAttemptDetails()
            zoomMeetingDao.clearAll()
            database.examDao().clearAll()
            database.bgu4uDao().clearSummaries()
            database.bgu4uDao().clearCourses()
            database.bgu4uDao().clearDistributions()
            database.mobittiDao().clearExams()
            database.mobittiDao().clearMessages()
            database.whatIfDao().clearOverrides()
            database.whatIfDao().clearCustomCourses()
            courseSyllabusDao.clearAll()
        }
    }

    companion object {
        const val FORUM_PAGE_SIZE = 25
    }
}

data class SyllabusRefreshOutcome(
    val entity: CourseSyllabusEntity,
    val fallbackNotice: String? = null,
)

data class DeadlineBatchSummary(val itemCount: Int, val skippedCourses: Int)

internal object VideoPageStreamRules {
    /**
     * Computes a deterministic page-scoped provisional `orderIndex` while video pages stream in
     * out of order, ensuring page 0 items stay before page 1 items and page 1 before page 2.
     */
    fun provisionalOrderIndex(pageIndex: Int, indexInPage: Int, pageStride: Int = 100): Int =
        pageIndex.coerceAtLeast(0) * pageStride.coerceAtLeast(1) + indexInPage.coerceAtLeast(0)

    /**
     * Returns `true` when incremental newest-first crawling has reached lectures already present
     * in the local cache (i.e. the oldest item on [pageLectures] is already cached, or the page
     * is empty). Never stops early when [cachedIds] is empty.
     */
    fun shouldStopIncrementalAfterPage(
        pageLectures: List<ParsedLecture>,
        cachedIds: Set<Long>,
    ): Boolean {
        if (cachedIds.isEmpty()) return false
        if (pageLectures.isEmpty()) return true
        return pageLectures.last().id in cachedIds
    }

    /**
     * Merges incrementally fetched newest-first lectures ahead of older cached lectures not
     * covered by the partial crawl, assigning clean contiguous `0..N-1` `orderIndex` values.
     */
    fun mergeIncrementalLectures(
        fetchedNewestFirst: List<ParsedLecture>,
        existingOrdered: List<LectureEntity>,
        courseId: Long,
        syncedAtMs: Long,
    ): List<LectureEntity> {
        val fetchedIds = HashSet<Long>(fetchedNewestFirst.size)
        val merged = ArrayList<LectureEntity>(fetchedNewestFirst.size + existingOrdered.size)
        var index = 0
        for (lecture in fetchedNewestFirst) {
            if (!fetchedIds.add(lecture.id)) continue
            merged += LectureEntity(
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
                orderIndex = index++,
                lastSyncedAt = syncedAtMs,
            )
        }
        for (older in existingOrdered) {
            if (older.id in fetchedIds) continue
            merged += older.copy(orderIndex = index++)
        }
        return merged
    }
}

/** Course HTML may omit hidden sections. Never use a partial page as evidence of removal. */
internal fun requireHtmlCoverage(cachedModuleIds: List<Long>, fetchedModuleIds: List<Long>) {
    val visible = fetchedModuleIds.toSet()
    if (visible.size != fetchedModuleIds.size || visible.any { it <= 0 } || !visible.containsAll(cachedModuleIds)) {
        throw IncompleteDeadlineResponse("html_coverage_mismatch")
    }
}

data class CoursePageAndFilesRefreshSummary(
    val sectionCount: Int,
    val moduleCount: Int,
    val filesCount: Int,
    val updatedOfflineFilesCount: Int,
    val usedHtmlFallback: Boolean,
)

data class CourseFilesRefreshSummary(
    val totalCount: Int,
    val updatedOfflineCount: Int,
    val usedHtmlFallback: Boolean,
)

data class CourseForumsRefreshSummary(
    val forumCount: Int,
    val singleForumHasMore: Boolean,
    val usedHtmlFallback: Boolean,
)

data class ForumDiscussionsRefreshSummary(
    val loadedCount: Int,
    val hasMore: Boolean,
    val usedHtmlFallback: Boolean,
    val events: List<ForumNotificationEvent> = emptyList(),
    val refreshedReplyThreadsCount: Int = 0,
)

data class CourseAssignmentsRefreshSummary(
    val totalCount: Int,
    val usedHtmlFallback: Boolean,
)

data class CourseQuizzesRefreshSummary(
    val totalCount: Int,
    val usedHtmlFallback: Boolean,
)

data class CourseGradesRefreshSummary(
    val itemCount: Int,
    val courseTotalFormatted: String,
    val usedHtmlFallback: Boolean,
    val notificationEvents: List<GradeNotificationEvent> = emptyList(),
)

data class CourseZoomRefreshSummary(
    val zoomActivitiesCount: Int,
    val meetingsCount: Int,
    val directLinksCount: Int,
)

data class CourseFullRefreshSummary(
    val lecturesCount: Int,
    val filesCount: Int,
    val forumsCount: Int,
    val forumThreadsCount: Int,
    val assignmentsCount: Int = 0,
    val quizzesCount: Int = 0,
    val gradesCount: Int = 0,
    val zoomMeetingsCount: Int = 0,
    val partialFailures: Int = 0,
)
