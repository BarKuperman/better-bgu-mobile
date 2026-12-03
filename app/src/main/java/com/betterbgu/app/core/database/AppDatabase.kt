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
    ],
    version = 4,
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

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "better_bgu.db",
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
        }
    }
}
