package com.betterbgu.app.core.repository

import com.betterbgu.app.core.database.AppDatabase
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.database.LectureEntity
import com.betterbgu.app.core.database.WatchProgressEntity
import com.betterbgu.app.core.network.CourseClassification
import com.betterbgu.app.core.network.MoodleApiClient
import com.betterbgu.app.core.network.ResolvedVideoSources
import kotlinx.coroutines.flow.Flow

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

class MoodleRepository(
    private val database: AppDatabase,
    private val apiClient: MoodleApiClient,
) {
    private val courseDao = database.courseDao()
    private val lectureDao = database.lectureDao()
    private val watchProgressDao = database.watchProgressDao()
    private val downloadDao = database.downloadDao()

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

    suspend fun clearAllUserData() {
        courseDao.clearAll()
        lectureDao.clearAll()
        watchProgressDao.clearAll()
        downloadDao.clearAll()
    }
}
