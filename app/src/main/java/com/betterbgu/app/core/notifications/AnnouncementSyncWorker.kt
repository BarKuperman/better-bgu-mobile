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
        val hasWatchedForums = appContainer.repository.hasWatchedForumsOrThreads()
        if (!settings.announcementNotificationsEnabled && !hasWatchedForums) {
            return Result.success()
        }

        // Single shared mod_forum_get_forums_by_courses batch call across announcements + watched forums
        val sharedBatchForums = appContainer.repository.fetchSharedForumsBatch(
            includeAnnouncementsScope = if (settings.announcementNotificationsEnabled) {
                settings.announcementNotificationScope
            } else {
                null
            },
            includeWatchedForums = hasWatchedForums,
        )

        if (settings.announcementNotificationsEnabled) {
            val result = appContainer.repository.refreshMultipleCoursesAnnouncements(
                scope = settings.announcementNotificationScope,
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

        if (hasWatchedForums) {
            val forumEvents = appContainer.repository.refreshWatchedForumsAndThreads(
                preFetchedAllForums = sharedBatchForums,
                isBackgroundSync = true,
            ).getOrNull().orEmpty()

            if (forumEvents.isNotEmpty()) {
                postForumNotifications(forumEvents)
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
                .setSmallIcon(R.drawable.ic_notification_download)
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
                .setSmallIcon(R.drawable.ic_notification_download)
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
                .setSmallIcon(R.drawable.ic_notification_download)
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
                .setSmallIcon(R.drawable.ic_notification_download)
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

    companion object {
        const val ANNOUNCEMENTS_CHANNEL_ID = "better_bgu_announcements"
        const val FORUMS_CHANNEL_ID = "better_bgu_forums"
        const val WORK_NAME = "better_bgu_announcement_sync"
        private const val NOTIFICATION_BASE_ID = 5200
        private const val SUMMARY_NOTIFICATION_ID = 5199
        private const val FORUM_NOTIFICATION_BASE_ID = 6200
        private const val FORUM_SUMMARY_NOTIFICATION_ID = 6199

        const val EXTRA_OPEN_ALL_ANNOUNCEMENTS = "extra_open_all_announcements"
        const val EXTRA_OPEN_WATCHED_FORUMS = "extra_open_watched_forums"
        const val EXTRA_OPEN_COURSE_ID = "extra_open_course_id"
        const val EXTRA_OPEN_ANNOUNCEMENTS_TAB = "extra_open_announcements_tab"
        const val EXTRA_OPEN_DISCUSSION_ID = "extra_open_discussion_id"
        const val EXTRA_OPEN_FORUM_DISCUSSION_ID = "extra_open_forum_discussion_id"
    }
}
