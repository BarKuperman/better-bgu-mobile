package com.betterbgu.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CourseEntity::class,
        LectureEntity::class,
        WatchProgressEntity::class,
        DownloadEntity::class,
        AnnouncementEntity::class,
        ApiErrorLogEntity::class,
        CourseFileEntity::class,
        CourseForumEntity::class,
        ForumDiscussionEntity::class,
        AssignmentEntity::class,
        CourseGradeItemEntity::class,
        CourseGradeSummaryEntity::class,
        WatchlistEntity::class,
        CourseSectionSyncEntity::class,
        CoursePageSectionEntity::class,
        CoursePageModuleEntity::class,
        QuizEntity::class,
        QuizAttemptDetailEntity::class,
        ZoomMeetingEntity::class,
        ExamRecordEntity::class,
        Bgu4uTranscriptSummaryEntity::class,
        Bgu4uCourseRecordEntity::class,
        Bgu4uGradeDistributionEntity::class,
        MobittiExamEntity::class,
        MobittiMessageEntity::class,
        WhatIfCourseOverrideEntity::class,
        WhatIfCustomCourseEntity::class,
        CourseSyllabusEntity::class,
    ],
    version = 16,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun lectureDao(): LectureDao
    abstract fun watchProgressDao(): WatchProgressDao
    abstract fun downloadDao(): DownloadDao
    abstract fun announcementDao(): AnnouncementDao
    abstract fun apiErrorLogDao(): ApiErrorLogDao
    abstract fun courseFileDao(): CourseFileDao
    abstract fun courseForumDao(): CourseForumDao
    abstract fun forumDiscussionDao(): ForumDiscussionDao
    abstract fun assignmentDao(): AssignmentDao
    abstract fun courseGradeDao(): CourseGradeDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun courseSectionSyncDao(): CourseSectionSyncDao
    abstract fun coursePageDao(): CoursePageDao
    abstract fun quizDao(): QuizDao
    abstract fun zoomMeetingDao(): ZoomMeetingDao
    abstract fun examDao(): ExamDao
    abstract fun bgu4uDao(): Bgu4uDao
    abstract fun mobittiDao(): MobittiDao
    abstract fun whatIfDao(): WhatIfDao
    abstract fun courseSyllabusDao(): CourseSyllabusDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE courses ADD COLUMN announcementsForumId INTEGER")
                db.execSQL("ALTER TABLE courses ADD COLUMN announcementsForumCmId INTEGER")
                db.execSQL("ALTER TABLE courses ADD COLUMN announcementsNumDiscussions INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE courses ADD COLUMN announcementsLastModified INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `announcements` (
                        `discussionId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `forumId` INTEGER NOT NULL,
                        `forumCmId` INTEGER NOT NULL,
                        `subject` TEXT NOT NULL,
                        `authorName` TEXT NOT NULL,
                        `authorAvatarUrl` TEXT,
                        `createdText` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `modifiedAtEpochMs` INTEGER NOT NULL,
                        `replyCount` INTEGER NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `isLocked` INTEGER NOT NULL,
                        `discussionUrl` TEXT NOT NULL,
                        `bodyHtml` TEXT,
                        `bodyPreview` TEXT NOT NULL,
                        `attachmentsJson` TEXT,
                        `repliesJson` TEXT,
                        `isRead` INTEGER NOT NULL,
                        `hasNotified` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`discussionId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_announcements_courseId` ON `announcements` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_announcements_createdAtEpochMs` ON `announcements` (`createdAtEpochMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_announcements_isRead` ON `announcements` (`isRead`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `api_error_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `endpoint` TEXT NOT NULL,
                        `httpStatus` INTEGER,
                        `errorCode` TEXT,
                        `errorMessage` TEXT NOT NULL,
                        `requestSummary` TEXT NOT NULL,
                        `responseSnippet` TEXT,
                        `usedFallback` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_api_error_logs_timestampMs` ON `api_error_logs` (`timestampMs`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_files` (
                        `id` TEXT NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `sectionIndex` INTEGER NOT NULL,
                        `sectionName` TEXT NOT NULL,
                        `moduleId` INTEGER NOT NULL,
                        `moduleName` TEXT NOT NULL,
                        `itemType` TEXT NOT NULL,
                        `folderName` TEXT,
                        `folderSubpath` TEXT,
                        `filename` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `remoteUrl` TEXT NOT NULL,
                        `moduleViewUrl` TEXT NOT NULL,
                        `remoteModifiedAtMs` INTEGER NOT NULL,
                        `localPath` TEXT,
                        `downloadedModifiedAtMs` INTEGER NOT NULL,
                        `downloadStatus` TEXT NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_files_courseId` ON `course_files` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_files_downloadStatus` ON `course_files` (`downloadStatus`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_forums` (
                        `forumId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `cmId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `introPreview` TEXT NOT NULL,
                        `forumUrl` TEXT NOT NULL,
                        `numDiscussions` INTEGER NOT NULL,
                        `timeModifiedSec` INTEGER NOT NULL,
                        `notifyMode` TEXT NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`forumId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_forums_courseId` ON `course_forums` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_forums_notifyMode` ON `course_forums` (`notifyMode`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `forum_discussions` (
                        `discussionId` INTEGER NOT NULL,
                        `forumId` INTEGER NOT NULL,
                        `forumCmId` INTEGER NOT NULL,
                        `forumName` TEXT NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `authorName` TEXT NOT NULL,
                        `authorAvatarUrl` TEXT,
                        `createdText` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `modifiedAtEpochMs` INTEGER NOT NULL,
                        `replyCount` INTEGER NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `isLocked` INTEGER NOT NULL,
                        `discussionUrl` TEXT NOT NULL,
                        `bodyHtml` TEXT,
                        `bodyPreview` TEXT NOT NULL,
                        `attachmentsJson` TEXT,
                        `repliesJson` TEXT,
                        `watchReplies` INTEGER NOT NULL,
                        `hasUnreadActivity` INTEGER NOT NULL,
                        `lastNotifiedReplyCount` INTEGER NOT NULL,
                        `lastNotifiedModifiedAtMs` INTEGER NOT NULL,
                        `hasNotifiedTopic` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`discussionId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_forum_discussions_forumId` ON `forum_discussions` (`forumId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_forum_discussions_courseId` ON `forum_discussions` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_forum_discussions_modifiedAtEpochMs` ON `forum_discussions` (`modifiedAtEpochMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_forum_discussions_watchReplies` ON `forum_discussions` (`watchReplies`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_forum_discussions_hasUnreadActivity` ON `forum_discussions` (`hasUnreadActivity`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `assignments` (
                        `assignId` INTEGER NOT NULL,
                        `cmId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `introHtml` TEXT NOT NULL,
                        `activityHtml` TEXT NOT NULL,
                        `dueDateMs` INTEGER NOT NULL,
                        `allowSubmissionsFromMs` INTEGER NOT NULL,
                        `cutoffDateMs` INTEGER NOT NULL,
                        `extensionDueDateMs` INTEGER NOT NULL,
                        `maxGrade` INTEGER NOT NULL,
                        `isTeamSubmission` INTEGER NOT NULL,
                        `noSubmissions` INTEGER NOT NULL,
                        `introAttachmentsJson` TEXT,
                        `submissionStatus` TEXT NOT NULL,
                        `gradingStatus` TEXT NOT NULL,
                        `isGraded` INTEGER NOT NULL,
                        `isLocked` INTEGER NOT NULL,
                        `submittedAtMs` INTEGER NOT NULL,
                        `submittedFilesJson` TEXT,
                        `submittedTextHtml` TEXT NOT NULL,
                        `gradeForDisplay` TEXT NOT NULL,
                        `gradedAtMs` INTEGER NOT NULL,
                        `feedbackCommentHtml` TEXT NOT NULL,
                        `feedbackFilesJson` TEXT,
                        `assignUrl` TEXT NOT NULL,
                        `statusSyncedAt` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        `lastRemindedDueMs` INTEGER NOT NULL,
                        PRIMARY KEY(`assignId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_assignments_courseId` ON `assignments` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_assignments_dueDateMs` ON `assignments` (`dueDateMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_grade_items` (
                        `id` TEXT NOT NULL,
                        `gradeItemId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `itemType` TEXT NOT NULL,
                        `itemModule` TEXT NOT NULL,
                        `cmId` INTEGER NOT NULL,
                        `categoryId` INTEGER NOT NULL,
                        `categoryName` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `gradeRaw` REAL,
                        `gradeFormatted` TEXT NOT NULL,
                        `gradeMin` REAL,
                        `gradeMax` REAL,
                        `rangeFormatted` TEXT NOT NULL,
                        `percentageFormatted` TEXT NOT NULL,
                        `letterGradeFormatted` TEXT NOT NULL,
                        `weightFormatted` TEXT NOT NULL,
                        `averageFormatted` TEXT NOT NULL,
                        `feedbackHtml` TEXT NOT NULL,
                        `isHidden` INTEGER NOT NULL,
                        `isLocked` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_grade_items_courseId` ON `course_grade_items` (`courseId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_grade_summaries` (
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `gradeFormatted` TEXT NOT NULL,
                        `rawGrade` TEXT NOT NULL,
                        `rank` INTEGER,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`courseId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE courses ADD COLUMN accentColorHex TEXT")
                db.execSQL("ALTER TABLE assignments ADD COLUMN isMuted INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_watchlist` (
                        `lectureId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `addedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`lectureId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_video_watchlist_courseId` ON `video_watchlist` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_video_watchlist_addedAtMs` ON `video_watchlist` (`addedAtMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_section_sync` (
                        `key` TEXT NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `sectionKey` TEXT NOT NULL,
                        `lastSyncedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_page_sections` (
                        `sectionKey` TEXT NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `sectionId` INTEGER NOT NULL,
                        `sectionNumber` INTEGER NOT NULL,
                        `parentSectionKey` TEXT,
                        `sortOrder` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `summaryHtml` TEXT NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`sectionKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_page_sections_courseId` ON `course_page_sections` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_page_sections_courseId_sortOrder` ON `course_page_sections` (`courseId`, `sortOrder`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_page_modules` (
                        `id` TEXT NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `sectionKey` TEXT NOT NULL,
                        `cmId` INTEGER NOT NULL,
                        `instanceId` INTEGER NOT NULL,
                        `modName` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `descriptionHtml` TEXT NOT NULL,
                        `moduleViewUrl` TEXT NOT NULL,
                        `destinationUrl` TEXT,
                        `pageContentFileUrl` TEXT,
                        `pageContentHtml` TEXT,
                        `remoteModifiedAtMs` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_page_modules_courseId` ON `course_page_modules` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_page_modules_sectionKey_sortOrder` ON `course_page_modules` (`sectionKey`, `sortOrder`)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quizzes` (
                        `quizId` INTEGER NOT NULL,
                        `cmId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `introHtml` TEXT NOT NULL,
                        `introAttachmentsJson` TEXT,
                        `timeOpenMs` INTEGER NOT NULL,
                        `timeCloseMs` INTEGER NOT NULL,
                        `timeLimitSec` INTEGER NOT NULL,
                        `overdueHandling` TEXT NOT NULL,
                        `gracePeriodSec` INTEGER NOT NULL,
                        `maxAttempts` INTEGER NOT NULL,
                        `gradeMethod` INTEGER NOT NULL,
                        `maxGrade` REAL NOT NULL,
                        `sumGrades` REAL NOT NULL,
                        `hasQuestions` INTEGER NOT NULL,
                        `hasPassword` INTEGER NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `hasInProgressAttempt` INTEGER NOT NULL,
                        `inProgressAttemptId` INTEGER NOT NULL,
                        `inProgressTimeStartMs` INTEGER NOT NULL,
                        `bestGradeRaw` REAL,
                        `bestGradeFormatted` TEXT NOT NULL,
                        `latestAttemptState` TEXT NOT NULL,
                        `latestFinishedAtMs` INTEGER NOT NULL,
                        `attemptsJson` TEXT,
                        `accessRulesJson` TEXT,
                        `preventAccessReasonsJson` TEXT,
                        `canReviewMyAttempts` INTEGER NOT NULL,
                        `quizUrl` TEXT NOT NULL,
                        `statusSyncedAt` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        `lastRemindedCloseMs` INTEGER NOT NULL,
                        `isMuted` INTEGER NOT NULL,
                        PRIMARY KEY(`quizId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quizzes_courseId` ON `quizzes` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quizzes_timeCloseMs` ON `quizzes` (`timeCloseMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quiz_attempt_details` (
                        `attemptId` INTEGER NOT NULL,
                        `quizId` INTEGER NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `attemptNumber` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `isReview` INTEGER NOT NULL,
                        `gradeFormatted` TEXT NOT NULL,
                        `overallFeedbackHtml` TEXT NOT NULL,
                        `questionsJson` TEXT NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`attemptId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quiz_attempt_details_quizId` ON `quiz_attempt_details` (`quizId`)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `zoom_meetings` (
                        `id` TEXT NOT NULL,
                        `courseId` INTEGER NOT NULL,
                        `cmId` INTEGER NOT NULL,
                        `activityName` TEXT NOT NULL,
                        `activityUrl` TEXT NOT NULL,
                        `topic` TEXT NOT NULL,
                        `host` TEXT NOT NULL,
                        `startTimeText` TEXT NOT NULL,
                        `startTimeEpochMs` INTEGER NOT NULL,
                        `modeText` TEXT NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `joinUrl` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_zoom_meetings_courseId` ON `zoom_meetings` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_zoom_meetings_courseId_startTimeEpochMs` ON `zoom_meetings` (`courseId`, `startTimeEpochMs`)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE courses ADD COLUMN iconKey TEXT")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_records` (
                        `id` TEXT NOT NULL,
                        `semesterOrder` INTEGER NOT NULL,
                        `semesterTitle` TEXT NOT NULL,
                        `courseNumber` TEXT NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `groupNumber` TEXT NOT NULL,
                        `examPeriod` TEXT NOT NULL,
                        `moed` TEXT NOT NULL,
                        `examDateText` TEXT NOT NULL,
                        `examDateEpochDay` INTEGER,
                        `notebookStatus` TEXT NOT NULL,
                        `notebookStatusText` TEXT NOT NULL,
                        `scanInputName` TEXT,
                        `scanInputValue` TEXT,
                        `examGradeText` TEXT,
                        `examGradeValue` REAL,
                        `finalGradeText` TEXT,
                        `finalGradeValue` REAL,
                        `gradeStatus` TEXT NOT NULL,
                        `gradeStatusText` TEXT NOT NULL,
                        `publishedAtText` TEXT NOT NULL,
                        `publishedAtEpochMs` INTEGER NOT NULL,
                        `localPdfPath` TEXT,
                        `rowOrder` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_records_semesterOrder` ON `exam_records` (`semesterOrder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_records_courseNumber` ON `exam_records` (`courseNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_records_examDateEpochDay` ON `exam_records` (`examDateEpochDay`)")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE announcements ADD COLUMN latestReplyMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE announcements ADD COLUMN readReplyCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE announcements ADD COLUMN readReplyMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE announcements ADD COLUMN activityVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE announcements ADD COLUMN replyAlert INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE announcements ADD COLUMN repliesStale INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE announcements SET latestReplyMs = modifiedAtEpochMs WHERE replyCount > 0")
                db.execSQL("UPDATE announcements SET readReplyCount = replyCount, readReplyMs = latestReplyMs, hasNotified = 1")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bgu4u_transcript_summary` (
                        `degreeCode` TEXT NOT NULL,
                        `degreeTitleHe` TEXT,
                        `degreeTitleEn` TEXT,
                        `departmentName` TEXT,
                        `officialGpa` REAL,
                        `officialCredits` REAL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`degreeCode`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bgu4u_course_records` (
                        `id` TEXT NOT NULL,
                        `degreeCode` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `semester` INTEGER NOT NULL,
                        `rowOrder` INTEGER NOT NULL,
                        `courseCode` TEXT NOT NULL,
                        `courseNumber8` TEXT NOT NULL,
                        `groupNumber` TEXT NOT NULL,
                        `titleHe` TEXT,
                        `titleEn` TEXT NOT NULL,
                        `lecturerHe` TEXT,
                        `lecturerEn` TEXT NOT NULL,
                        `courseType` TEXT NOT NULL,
                        `gradeRaw` TEXT NOT NULL,
                        `numericGrade` INTEGER,
                        `gradeStatus` TEXT NOT NULL,
                        `credits` REAL NOT NULL,
                        `hours` REAL NOT NULL,
                        `moedGradesJson` TEXT NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bgu4u_course_records_year_semester` ON `bgu4u_course_records` (`year`, `semester`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bgu4u_course_records_courseNumber8` ON `bgu4u_course_records` (`courseNumber8`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bgu4u_grade_distributions` (
                        `cacheKey` TEXT NOT NULL,
                        `courseCode` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `semester` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `displayTitle` TEXT NOT NULL,
                        `sourceSubtitle` TEXT NOT NULL,
                        `bucketsJson` TEXT NOT NULL,
                        `totalExaminees` INTEGER NOT NULL,
                        `mean` REAL,
                        `stdDev` REAL,
                        `examDate` TEXT,
                        `dataDate` TEXT,
                        `localPdfPath` TEXT,
                        `fetchedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bgu4u_grade_distributions_courseCode_year_semester` ON `bgu4u_grade_distributions` (`courseCode`, `year`, `semester`)")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mobitti_exams` (
                        `id` TEXT NOT NULL,
                        `externalId` TEXT NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `term` TEXT NOT NULL,
                        `examType` TEXT NOT NULL,
                        `dateText` TEXT NOT NULL,
                        `examDateEpochDay` INTEGER,
                        `startTime` TEXT,
                        `endTime` TEXT,
                        `room` TEXT,
                        `roomRaw` TEXT NOT NULL,
                        `building` TEXT,
                        `campus` TEXT,
                        `lastUpdatedText` TEXT NOT NULL,
                        `registeredToExam` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_mobitti_exams_examDateEpochDay` ON `mobitti_exams` (`examDateEpochDay`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mobitti_messages` (
                        `messageId` TEXT NOT NULL,
                        `sender` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `timeText` TEXT NOT NULL,
                        `sentAtEpochMs` INTEGER NOT NULL,
                        `fieldsJson` TEXT NOT NULL,
                        `bodyHtml` TEXT NOT NULL,
                        `bodyPreview` TEXT NOT NULL,
                        `isMobittiMessage` INTEGER NOT NULL,
                        `isAcademicMessage` INTEGER NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`messageId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_mobitti_messages_sentAtEpochMs` ON `mobitti_messages` (`sentAtEpochMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_mobitti_messages_isRead` ON `mobitti_messages` (`isRead`)")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `what_if_course_overrides` (
                        `bgu4uRecordId` TEXT NOT NULL,
                        `overrideGrade` INTEGER,
                        `overrideCredits` REAL,
                        `isIncluded` INTEGER NOT NULL,
                        `useBreakdown` INTEGER NOT NULL,
                        `componentsJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bgu4uRecordId`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `what_if_custom_courses` (
                        `id` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `courseCode` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `semester` INTEGER NOT NULL,
                        `credits` REAL NOT NULL,
                        `directGrade` INTEGER,
                        `isIncluded` INTEGER NOT NULL,
                        `useBreakdown` INTEGER NOT NULL,
                        `componentsJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_what_if_custom_courses_year_semester` ON `what_if_custom_courses` (`year`, `semester`)")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_syllabi` (
                        `courseId` INTEGER NOT NULL,
                        `syllabusId` INTEGER,
                        `syllabusUrl` TEXT,
                        `status` TEXT NOT NULL,
                        `activeLanguageState` INTEGER NOT NULL,
                        `availableLanguagesJson` TEXT NOT NULL,
                        `hebrewPayloadJson` TEXT,
                        `englishPayloadJson` TEXT,
                        `creditsText` TEXT NOT NULL,
                        `sectionsCount` INTEGER NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`courseId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        const val DATABASE_NAME = "better_bgu.db"

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                )
                .build()
        }

        /**
         * Forces SQLite open, Room migrations, and schema integrity verification so any startup
         * Room error can be caught and surfaced cleanly instead of crashing inside a Flow collector.
         */
        fun verifyReadable(database: AppDatabase) {
            val db = database.openHelper.writableDatabase
            db.query("SELECT 1").use { cursor ->
                cursor.moveToFirst()
            }
        }

        /**
         * Deletes the primary Room database file and any SQLite WAL/SHM/journal sidecar files.
         * Only invoked upon explicit user confirmation from the database recovery screen.
         */
        fun deleteDatabaseFiles(context: Context) {
            val appContext = context.applicationContext
            appContext.deleteDatabase(DATABASE_NAME)
            val dbFile = appContext.getDatabasePath(DATABASE_NAME)
            val parent = dbFile.parentFile ?: return
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                runCatching {
                    val candidate = java.io.File(parent, "$DATABASE_NAME$suffix")
                    if (candidate.exists()) {
                        candidate.delete()
                    }
                }
            }
        }
    }
}
