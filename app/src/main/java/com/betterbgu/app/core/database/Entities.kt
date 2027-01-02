package com.betterbgu.app.core.database

import androidx.room.ColumnInfo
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
    val announcementsForumId: Long? = null,
    val announcementsForumCmId: Long? = null,
    val announcementsNumDiscussions: Int = 0,
    val announcementsLastModified: Long = 0L,
    val accentColorHex: String? = null,
    val iconKey: String? = null,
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

@Entity(
    tableName = "announcements",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["createdAtEpochMs"]),
        Index(value = ["isRead"]),
    ],
)
data class AnnouncementEntity(
    @PrimaryKey val discussionId: Long,
    val courseId: Long,
    val courseName: String,
    val forumId: Long,
    val forumCmId: Long,
    val subject: String,
    val authorName: String,
    val authorAvatarUrl: String?,
    val createdText: String,
    val createdAtEpochMs: Long,
    val modifiedAtEpochMs: Long,
    val replyCount: Int,
    val isPinned: Boolean,
    val isLocked: Boolean,
    val discussionUrl: String,
    val bodyHtml: String?,
    val bodyPreview: String,
    val attachmentsJson: String?,
    val repliesJson: String?,
    val isRead: Boolean,
    val hasNotified: Boolean,
    @ColumnInfo(defaultValue = "0") val latestReplyMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val readReplyCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val readReplyMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val activityVersion: Long = 0,
    @ColumnInfo(defaultValue = "0") val replyAlert: Boolean = false,
    @ColumnInfo(defaultValue = "0") val repliesStale: Boolean = false,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "api_error_logs",
    indices = [Index(value = ["timestampMs"])],
)
data class ApiErrorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val endpoint: String,
    val httpStatus: Int?,
    val errorCode: String?,
    val errorMessage: String,
    val requestSummary: String,
    val responseSnippet: String?,
    val usedFallback: Boolean,
)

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

@Entity(
    tableName = "course_files",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["downloadStatus"]),
    ],
)
data class CourseFileEntity(
    @PrimaryKey val id: String,
    val courseId: Long,
    val courseName: String,
    val sectionIndex: Int,
    val sectionName: String,
    val moduleId: Long,
    val moduleName: String,
    val itemType: String,
    val folderName: String?,
    val folderSubpath: String?,
    val filename: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val remoteUrl: String,
    val moduleViewUrl: String,
    val remoteModifiedAtMs: Long,
    val localPath: String?,
    val downloadedModifiedAtMs: Long,
    val downloadStatus: String,
    val lastSyncedAt: Long,
) {
    val hasRemoteUpdate: Boolean
        get() = downloadStatus == com.betterbgu.app.core.network.CourseFileDownloadStatus.DOWNLOADED &&
            !localPath.isNullOrBlank() &&
            downloadedModifiedAtMs > 0L &&
            remoteModifiedAtMs > downloadedModifiedAtMs
}

object ForumNotifyMode {
    const val OFF = "OFF"
    const val NEW_TOPICS = "NEW_TOPICS"
    const val TOPICS_AND_REPLIES = "TOPICS_AND_REPLIES"
}

@Entity(
    tableName = "course_forums",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["notifyMode"]),
    ],
)
data class CourseForumEntity(
    @PrimaryKey val forumId: Long,
    val courseId: Long,
    val courseName: String,
    val cmId: Long,
    val name: String,
    val type: String,
    val introPreview: String,
    val forumUrl: String,
    val numDiscussions: Int,
    val timeModifiedSec: Long,
    val notifyMode: String = ForumNotifyMode.OFF,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "forum_discussions",
    indices = [
        Index(value = ["forumId"]),
        Index(value = ["courseId"]),
        Index(value = ["modifiedAtEpochMs"]),
        Index(value = ["watchReplies"]),
        Index(value = ["hasUnreadActivity"]),
    ],
)
data class ForumDiscussionEntity(
    @PrimaryKey val discussionId: Long,
    val forumId: Long,
    val forumCmId: Long,
    val forumName: String,
    val courseId: Long,
    val courseName: String,
    val subject: String,
    val authorName: String,
    val authorAvatarUrl: String?,
    val createdText: String,
    val createdAtEpochMs: Long,
    val modifiedAtEpochMs: Long,
    val replyCount: Int,
    val isPinned: Boolean,
    val isLocked: Boolean,
    val discussionUrl: String,
    val bodyHtml: String?,
    val bodyPreview: String,
    val attachmentsJson: String?,
    val repliesJson: String?,
    val watchReplies: Boolean = false,
    val hasUnreadActivity: Boolean = false,
    val lastNotifiedReplyCount: Int = 0,
    val lastNotifiedModifiedAtMs: Long = 0L,
    val hasNotifiedTopic: Boolean = true,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "assignments",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["dueDateMs"]),
    ],
)
data class AssignmentEntity(
    @PrimaryKey val assignId: Long,
    val cmId: Long,
    val courseId: Long,
    val courseName: String,
    val name: String,
    val introHtml: String,
    val activityHtml: String,
    val dueDateMs: Long,
    val allowSubmissionsFromMs: Long,
    val cutoffDateMs: Long,
    val extensionDueDateMs: Long,
    val maxGrade: Int,
    val isTeamSubmission: Boolean,
    val noSubmissions: Boolean,
    val introAttachmentsJson: String?,
    val submissionStatus: String,
    val gradingStatus: String,
    val isGraded: Boolean,
    val isLocked: Boolean,
    val submittedAtMs: Long,
    val submittedFilesJson: String?,
    val submittedTextHtml: String,
    val gradeForDisplay: String,
    val gradedAtMs: Long,
    val feedbackCommentHtml: String,
    val feedbackFilesJson: String?,
    val assignUrl: String,
    val statusSyncedAt: Long,
    val lastSyncedAt: Long,
    val lastRemindedDueMs: Long,
    val isMuted: Boolean = false,
) {
    val effectiveDueDateMs: Long
        get() = if (extensionDueDateMs > 0L) extensionDueDateMs else dueDateMs
}

@Entity(
    tableName = "course_grade_items",
    indices = [
        Index(value = ["courseId"]),
    ],
)
data class CourseGradeItemEntity(
    @PrimaryKey val id: String,
    val gradeItemId: Long,
    val courseId: Long,
    val courseName: String,
    val itemName: String,
    val itemType: String,
    val itemModule: String,
    val cmId: Long,
    val categoryId: Long,
    val categoryName: String,
    val sortOrder: Int,
    val gradeRaw: Double?,
    val gradeFormatted: String,
    val gradeMin: Double?,
    val gradeMax: Double?,
    val rangeFormatted: String,
    val percentageFormatted: String,
    val letterGradeFormatted: String,
    val weightFormatted: String,
    val averageFormatted: String,
    val feedbackHtml: String,
    val isHidden: Boolean,
    val isLocked: Boolean,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "course_grade_summaries",
)
data class CourseGradeSummaryEntity(
    @PrimaryKey val courseId: Long,
    val courseName: String,
    val gradeFormatted: String,
    val rawGrade: String,
    val rank: Int?,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "video_watchlist",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["addedAtMs"]),
    ],
)
data class WatchlistEntity(
    @PrimaryKey val lectureId: Long,
    val courseId: Long,
    val addedAtMs: Long,
)

data class WatchlistVideoItem(
    val lectureId: Long,
    val courseId: Long,
    val lectureTitle: String,
    val courseName: String,
    val courseAccentColorHex: String?,
    val lecturer: String,
    val groupName: String,
    val durationText: String,
    val createdDateText: String,
    val thumbnailUrl: String?,
    val viewUrl: String,
    val isDualStream: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val isWatched: Boolean,
    val addedAtMs: Long,
)

@Entity(
    tableName = "course_section_sync",
)
data class CourseSectionSyncEntity(
    @PrimaryKey val key: String,
    val courseId: Long,
    val sectionKey: String,
    val lastSyncedAtMs: Long,
)

@Entity(
    tableName = "course_page_sections",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["courseId", "sortOrder"]),
    ],
)
data class CoursePageSectionEntity(
    @PrimaryKey val sectionKey: String,
    val courseId: Long,
    val sectionId: Long,
    val sectionNumber: Int,
    val parentSectionKey: String?,
    val sortOrder: Int,
    val name: String,
    val summaryHtml: String,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "course_page_modules",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["sectionKey", "sortOrder"]),
    ],
)
data class CoursePageModuleEntity(
    @PrimaryKey val id: String,
    val courseId: Long,
    val sectionKey: String,
    val cmId: Long,
    val instanceId: Long,
    val modName: String,
    val name: String,
    val descriptionHtml: String,
    val moduleViewUrl: String,
    val destinationUrl: String?,
    val pageContentFileUrl: String?,
    val pageContentHtml: String?,
    val remoteModifiedAtMs: Long,
    val sortOrder: Int,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "quizzes",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["timeCloseMs"]),
    ],
)
data class QuizEntity(
    @PrimaryKey val quizId: Long,
    val cmId: Long,
    val courseId: Long,
    val courseName: String,
    val name: String,
    val introHtml: String,
    val introAttachmentsJson: String?,
    val timeOpenMs: Long,
    val timeCloseMs: Long,
    val timeLimitSec: Int,
    val overdueHandling: String,
    val gracePeriodSec: Int,
    val maxAttempts: Int,
    val gradeMethod: Int,
    val maxGrade: Double,
    val sumGrades: Double,
    val hasQuestions: Boolean,
    val hasPassword: Boolean,
    val attemptCount: Int,
    val hasInProgressAttempt: Boolean,
    val inProgressAttemptId: Long,
    val inProgressTimeStartMs: Long,
    val bestGradeRaw: Double?,
    val bestGradeFormatted: String,
    val latestAttemptState: String,
    val latestFinishedAtMs: Long,
    val attemptsJson: String?,
    val accessRulesJson: String?,
    val preventAccessReasonsJson: String?,
    val canReviewMyAttempts: Boolean,
    val quizUrl: String,
    val statusSyncedAt: Long,
    val lastSyncedAt: Long,
    val lastRemindedCloseMs: Long,
    val isMuted: Boolean = false,
)

@Entity(
    tableName = "quiz_attempt_details",
    indices = [
        Index(value = ["quizId"]),
    ],
)
data class QuizAttemptDetailEntity(
    @PrimaryKey val attemptId: Long,
    val quizId: Long,
    val courseId: Long,
    val attemptNumber: Int,
    val state: String,
    val isReview: Boolean,
    val gradeFormatted: String,
    val overallFeedbackHtml: String,
    val questionsJson: String,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "zoom_meetings",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["courseId", "startTimeEpochMs"]),
    ],
)
data class ZoomMeetingEntity(
    @PrimaryKey val id: String,
    val courseId: Long,
    val cmId: Long,
    val activityName: String,
    val activityUrl: String,
    val topic: String,
    val host: String,
    val startTimeText: String,
    val startTimeEpochMs: Long,
    val modeText: String,
    val durationMinutes: Int,
    val joinUrl: String,
    val sortOrder: Int,
    val lastSyncedAt: Long,
)

object ExamNotebookStatus {
    const val AVAILABLE = "AVAILABLE"
    const val UPCOMING = "UPCOMING"
    const val NOT_SCANNED = "NOT_SCANNED"
    const val LECTURER_VIEWING = "LECTURER_VIEWING"
    const val NONE = "NONE"
}

object ExamGradeStatus {
    const val GRADED = "GRADED"
    const val PENDING = "PENDING"
    const val NOT_REPORTED = "NOT_REPORTED"
}

@Entity(
    tableName = "exam_records",
    indices = [
        Index(value = ["semesterOrder"]),
        Index(value = ["courseNumber"]),
        Index(value = ["examDateEpochDay"]),
    ],
)
data class ExamRecordEntity(
    @PrimaryKey val id: String,
    val semesterOrder: Int,
    val semesterTitle: String,
    val courseNumber: String,
    val courseName: String,
    val groupNumber: String,
    val examPeriod: String,
    val moed: String,
    val examDateText: String,
    val examDateEpochDay: Long?,
    val notebookStatus: String,
    val notebookStatusText: String,
    val scanInputName: String?,
    val scanInputValue: String?,
    val examGradeText: String?,
    val examGradeValue: Double?,
    val finalGradeText: String?,
    val finalGradeValue: Double?,
    val gradeStatus: String,
    val gradeStatusText: String,
    val publishedAtText: String,
    val publishedAtEpochMs: Long,
    val localPdfPath: String?,
    val rowOrder: Int,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "bgu4u_transcript_summary",
)
data class Bgu4uTranscriptSummaryEntity(
    @PrimaryKey val degreeCode: String,
    val degreeTitleHe: String?,
    val degreeTitleEn: String?,
    val departmentName: String?,
    val officialGpa: Double?,
    val officialCredits: Double?,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "bgu4u_course_records",
    indices = [
        Index(value = ["year", "semester"]),
        Index(value = ["courseNumber8"]),
    ],
)
data class Bgu4uCourseRecordEntity(
    @PrimaryKey val id: String,
    val degreeCode: String,
    val year: Int,
    val semester: Int,
    val rowOrder: Int,
    val courseCode: String,
    val courseNumber8: String,
    val groupNumber: String,
    val titleHe: String?,
    val titleEn: String,
    val lecturerHe: String?,
    val lecturerEn: String,
    val courseType: String,
    val gradeRaw: String,
    val numericGrade: Int?,
    val gradeStatus: String,
    val credits: Double,
    val hours: Double,
    val moedGradesJson: String,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "bgu4u_grade_distributions",
    indices = [
        Index(value = ["courseCode", "year", "semester"]),
    ],
)
data class Bgu4uGradeDistributionEntity(
    @PrimaryKey val cacheKey: String,
    val courseCode: String,
    val year: Int,
    val semester: Int,
    val kind: String,
    val source: String,
    val displayTitle: String,
    val sourceSubtitle: String,
    val bucketsJson: String,
    val totalExaminees: Int,
    val mean: Double?,
    val stdDev: Double?,
    val examDate: String?,
    val dataDate: String?,
    val localPdfPath: String?,
    val fetchedAt: Long,
)

@Entity(
    tableName = "mobitti_exams",
    indices = [
        Index(value = ["examDateEpochDay"]),
    ],
)
data class MobittiExamEntity(
    @PrimaryKey val id: String,
    val externalId: String,
    val courseName: String,
    val term: String,
    val examType: String,
    val dateText: String,
    val examDateEpochDay: Long?,
    val startTime: String?,
    val endTime: String?,
    val room: String?,
    val roomRaw: String,
    val building: String?,
    val campus: String?,
    val lastUpdatedText: String,
    val registeredToExam: Boolean,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "mobitti_messages",
    indices = [
        Index(value = ["sentAtEpochMs"]),
        Index(value = ["isRead"]),
    ],
)
data class MobittiMessageEntity(
    @PrimaryKey val messageId: String,
    val sender: String,
    val title: String,
    val timeText: String,
    val sentAtEpochMs: Long,
    val fieldsJson: String,
    val bodyHtml: String,
    val bodyPreview: String,
    val isMobittiMessage: Boolean,
    val isAcademicMessage: Boolean,
    val isPinned: Boolean,
    val isRead: Boolean = false,
    val lastSyncedAt: Long,
)

@Entity(
    tableName = "what_if_course_overrides",
)
data class WhatIfCourseOverrideEntity(
    @PrimaryKey val bgu4uRecordId: String,
    val overrideGrade: Int?,
    val overrideCredits: Double?,
    val isIncluded: Boolean = true,
    val useBreakdown: Boolean = false,
    val componentsJson: String = "[]",
    val updatedAt: Long,
)

@Entity(
    tableName = "what_if_custom_courses",
    indices = [
        Index(value = ["year", "semester"]),
    ],
)
data class WhatIfCustomCourseEntity(
    @PrimaryKey val id: String,
    val source: String,
    val courseCode: String,
    val title: String,
    val year: Int,
    val semester: Int,
    val credits: Double,
    val directGrade: Int?,
    val isIncluded: Boolean = true,
    val useBreakdown: Boolean = false,
    val componentsJson: String = "[]",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "course_syllabi")
data class CourseSyllabusEntity(
    @PrimaryKey val courseId: Long,
    val syllabusId: Long?,
    val syllabusUrl: String?,
    val status: String,
    val activeLanguageState: Int,
    val availableLanguagesJson: String,
    val hebrewPayloadJson: String?,
    val englishPayloadJson: String?,
    val creditsText: String,
    val sectionsCount: Int,
    val lastSyncedAt: Long,
)





