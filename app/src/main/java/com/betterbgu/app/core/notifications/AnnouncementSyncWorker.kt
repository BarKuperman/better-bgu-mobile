package com.betterbgu.app.core.notifications

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.betterbgu.app.BetterBguApplication
import com.betterbgu.app.MainActivity
import com.betterbgu.app.R
import com.betterbgu.app.core.database.AnnouncementEntity
import com.betterbgu.app.core.repository.ForumNotificationEvent
import com.betterbgu.app.core.repository.GradeDiffRules
import com.betterbgu.app.core.repository.GradeNotificationEvent
import com.betterbgu.app.core.repository.GradeNotificationKind

class AnnouncementSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val appContainer = (applicationContext as BetterBguApplication).appContainer
        if (!appContainer.credentialStore.hasCredentials()) {
            return Result.success()
        }

        val settings = appContainer.settingsRepository.currentSettings()
        if (settings.quietHoursEnabled &&
            BackgroundSyncScheduleRules.isWithinQuietHours(java.time.LocalTime.now().hour)
        ) {
            // Skip Moodle checks completely during Mute at Night (00:00-06:00); next run after 06:00 catches up.
            return Result.success()
        }

        val syncKind = inputData.getString(KEY_SYNC_KIND) ?: KIND_BOTH
        val runAnnouncements = (syncKind == KIND_ANNOUNCEMENTS || syncKind == KIND_BOTH) &&
            settings.announcementNotificationsEnabled
        val hasWatchedForums = if (syncKind == KIND_FORUMS || syncKind == KIND_BOTH) {
            appContainer.repository.hasWatchedForumsOrThreads()
        } else {
            false
        }
        val runForums = (syncKind == KIND_FORUMS || syncKind == KIND_BOTH) &&
            settings.forumNotificationsEnabled &&
            hasWatchedForums
        val runGrades = (syncKind == KIND_GRADES || syncKind == KIND_BOTH) &&
            settings.gradeNotificationsEnabled

        if (!runAnnouncements && !runForums && !runGrades) {
            return Result.success()
        }

        val sharedBatchForums = if (runAnnouncements || runForums) {
            appContainer.repository.fetchSharedForumsBatch(
                selectedIds = settings.selectedAnnouncementCourses.orEmpty(),
                includeAnnouncementsScope = if (runAnnouncements) {
                    settings.announcementNotificationScope
                } else {
                    null
                },
                includeWatchedForums = runForums,
            )
        } else {
            null
        }

        if (runAnnouncements) {
            val result = appContainer.repository.refreshMultipleCoursesAnnouncements(
                scope = settings.announcementNotificationScope,
                selectedIds = settings.selectedAnnouncementCourses.orEmpty(),
                isBackgroundSync = true,
                forceAll = false,
                preFetchedAllForums = sharedBatchForums,
            )

            val newlyDiscovered = result.getOrNull().orEmpty()
            if (newlyDiscovered.isNotEmpty()) {
                postAnnouncementNotifications(newlyDiscovered)
                appContainer.repository.markAnnouncementsNotified(newlyDiscovered.map { it.discussionId })
            }
        }

        if (runForums) {
            val forumEvents = appContainer.repository.refreshWatchedForumsAndThreads(
                preFetchedAllForums = sharedBatchForums,
                isBackgroundSync = true,
            ).getOrNull().orEmpty()

            if (forumEvents.isNotEmpty()) {
                postForumNotifications(forumEvents)
            }
        }

        if (runGrades) {
            val gradeEvents = appContainer.repository.refreshMultipleCoursesGradesForNotifications(
                scope = settings.gradeNotificationScope,
            ).getOrNull().orEmpty()

            if (gradeEvents.isNotEmpty()) {
                postGradeNotifications(gradeEvents)
            }
        }

        return Result.success()
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun postAnnouncementNotifications(items: List<AnnouncementEntity>) {
        if (!hasNotificationPermission()) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return

        if (items.size == 1) {
            val item = items.first()
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_COURSE_ID, item.courseId)
                putExtra(EXTRA_OPEN_ANNOUNCEMENTS_TAB, true)
                putExtra(EXTRA_OPEN_DISCUSSION_ID, item.discussionId)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                item.discussionId.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(applicationContext, ANNOUNCEMENTS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_brand)
                .setContentTitle(item.courseName.ifBlank { "New Course Announcement" })
                .setContentText(item.subject)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(
                            if (item.bodyPreview.isNotBlank()) {
                                "${item.subject}\n${item.bodyPreview}"
                            } else {
                                item.subject
                            },
                        ),
                )
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(NOTIFICATION_BASE_ID + (item.discussionId.hashCode() and 0x7FFF), notification)
        } else {
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_ALL_ANNOUNCEMENTS, true)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                SUMMARY_NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle("${items.size} new course announcements")
            items.take(6).forEach { item ->
                val line = if (item.courseName.isNotBlank()) {
                    "${item.courseName}: ${item.subject}"
                } else {
                    item.subject
                }
                inboxStyle.addLine(line)
            }
            if (items.size > 6) {
                inboxStyle.setSummaryText("+${items.size - 6} more")
            }

            val summary = NotificationCompat.Builder(applicationContext, ANNOUNCEMENTS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_brand)
                .setContentTitle("${items.size} new course announcements")
                .setContentText(items.first().subject)
                .setStyle(inboxStyle)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(SUMMARY_NOTIFICATION_ID, summary)
        }
    }

    private fun postForumNotifications(events: List<ForumNotificationEvent>) {
        if (!hasNotificationPermission()) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return

        if (events.size == 1) {
            val event = events.first()
            val disc = event.discussion
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_FORUM_DISCUSSION_ID, disc.discussionId)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                FORUM_NOTIFICATION_BASE_ID + (disc.discussionId.hashCode() and 0x3FFF),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val title = listOf(disc.courseName, disc.forumName)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "Forum update" }
            val text = when (event) {
                is ForumNotificationEvent.NewTopic -> "New topic: ${disc.subject}"
                is ForumNotificationEvent.NewReplies -> {
                    val plural = if (event.newReplyDelta == 1) "reply" else "replies"
                    "${event.newReplyDelta} new $plural in \"${disc.subject}\""
                }
            }

            val notification = NotificationCompat.Builder(applicationContext, FORUMS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_brand)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        if (event is ForumNotificationEvent.NewTopic && disc.bodyPreview.isNotBlank()) {
                            "$text\n${disc.bodyPreview}"
                        } else {
                            text
                        },
                    ),
                )
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(FORUM_NOTIFICATION_BASE_ID + (disc.discussionId.hashCode() and 0x3FFF), notification)
        } else {
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_WATCHED_FORUMS, true)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                FORUM_SUMMARY_NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle("${events.size} forum updates")
            events.take(6).forEach { event ->
                val disc = event.discussion
                val line = when (event) {
                    is ForumNotificationEvent.NewTopic -> "${disc.forumName}: ${disc.subject}"
                    is ForumNotificationEvent.NewReplies ->
                        "${disc.forumName}: +${event.newReplyDelta} reply in ${disc.subject}"
                }
                inboxStyle.addLine(line)
            }
            if (events.size > 6) {
                inboxStyle.setSummaryText("+${events.size - 6} more")
            }

            val summary = NotificationCompat.Builder(applicationContext, FORUMS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_brand)
                .setContentTitle("${events.size} watched forum updates")
                .setContentText(events.first().discussion.subject)
                .setStyle(inboxStyle)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(FORUM_SUMMARY_NOTIFICATION_ID, summary)
        }
    }

    private fun postGradeNotifications(events: List<GradeNotificationEvent>) {
        if (!hasNotificationPermission()) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return

        val byCourse = events.groupBy { it.courseId }
        for ((courseId, courseEvents) in byCourse) {
            val courseName = courseEvents.first().courseName.ifBlank { "Grade Update" }
            val notifId = GRADE_NOTIFICATION_BASE_ID + (courseId.hashCode() and 0x3FFF)

            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_GRADES_COURSE_ID, courseId)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                notifId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = NotificationCompat.Builder(applicationContext, GRADES_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_brand)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

            if (courseEvents.size == 1) {
                val event = courseEvents.first()
                val summaryLine = GradeDiffRules.formatEventSummaryLine(event)
                val bigText = if (event.kind != GradeNotificationKind.NEW_FEEDBACK && event.feedbackPreview.isNotBlank()) {
                    "$summaryLine\nFeedback: ${event.feedbackPreview}"
                } else {
                    summaryLine
                }
                builder
                    .setContentTitle(courseName)
                    .setContentText(summaryLine)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            } else {
                val inboxStyle = NotificationCompat.InboxStyle()
                    .setBigContentTitle("$courseName · ${courseEvents.size} grade updates")
                courseEvents.take(6).forEach { event ->
                    inboxStyle.addLine(GradeDiffRules.formatEventSummaryLine(event))
                }
                if (courseEvents.size > 6) {
                    inboxStyle.setSummaryText("+${courseEvents.size - 6} more")
                }
                builder
                    .setContentTitle("$courseName (${courseEvents.size} grade updates)")
                    .setContentText(GradeDiffRules.formatEventSummaryLine(courseEvents.first()))
                    .setStyle(inboxStyle)
            }

            manager.notify(notifId, builder.build())
        }
    }

    companion object {
        const val ANNOUNCEMENTS_CHANNEL_ID = "better_bgu_announcements"
        const val FORUMS_CHANNEL_ID = "better_bgu_forums"
        const val GRADES_CHANNEL_ID = "better_bgu_grades"
        const val WORK_NAME = "better_bgu_announcement_sync"
        const val FORUM_WORK_NAME = "better_bgu_forum_sync"
        const val GRADE_WORK_NAME = "better_bgu_grade_sync"
        const val KEY_SYNC_KIND = "sync_kind"
        const val KIND_ANNOUNCEMENTS = "announcements"
        const val KIND_FORUMS = "forums"
        const val KIND_GRADES = "grades"
        const val KIND_BOTH = "both"
        private const val NOTIFICATION_BASE_ID = 5200
        private const val SUMMARY_NOTIFICATION_ID = 5199
        private const val FORUM_NOTIFICATION_BASE_ID = 6200
        private const val FORUM_SUMMARY_NOTIFICATION_ID = 6199
        private const val GRADE_NOTIFICATION_BASE_ID = 7200

        const val EXTRA_OPEN_ALL_ANNOUNCEMENTS = "extra_open_all_announcements"
        const val EXTRA_OPEN_WATCHED_FORUMS = "extra_open_watched_forums"
        const val EXTRA_OPEN_COURSE_ID = "extra_open_course_id"
        const val EXTRA_OPEN_ANNOUNCEMENTS_TAB = "extra_open_announcements_tab"
        const val EXTRA_OPEN_DISCUSSION_ID = "extra_open_discussion_id"
        const val EXTRA_OPEN_FORUM_DISCUSSION_ID = "extra_open_forum_discussion_id"
        const val EXTRA_OPEN_GRADES_COURSE_ID = "extra_open_grades_course_id"
    }
}
