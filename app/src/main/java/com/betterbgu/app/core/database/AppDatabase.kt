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
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun lectureDao(): LectureDao
    abstract fun watchProgressDao(): WatchProgressDao
    abstract fun downloadDao(): DownloadDao
    abstract fun announcementDao(): AnnouncementDao
    abstract fun apiErrorLogDao(): ApiErrorLogDao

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

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "better_bgu.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
