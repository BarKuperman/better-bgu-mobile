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
        if (!settings.announcementNotificationsEnabled) {
            return Result.success()
        }

        val result = appContainer.repository.refreshMultipleCoursesAnnouncements(
            scope = settings.announcementNotificationScope,
            isBackgroundSync = true,
            forceAll = false,
        )

        val newlyDiscovered = result.getOrNull().orEmpty()
        if (newlyDiscovered.isNotEmpty()) {
            postAnnouncementNotifications(newlyDiscovered)
            appContainer.repository.markAnnouncementsNotified(newlyDiscovered.map { it.discussionId })
        }

        return Result.success()
    }

    private fun postAnnouncementNotifications(items: List<AnnouncementEntity>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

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

    companion object {
        const val ANNOUNCEMENTS_CHANNEL_ID = "better_bgu_announcements"
        const val WORK_NAME = "better_bgu_announcement_sync"
        private const val NOTIFICATION_BASE_ID = 5200
        private const val SUMMARY_NOTIFICATION_ID = 5199

        const val EXTRA_OPEN_ALL_ANNOUNCEMENTS = "extra_open_all_announcements"
        const val EXTRA_OPEN_COURSE_ID = "extra_open_course_id"
        const val EXTRA_OPEN_ANNOUNCEMENTS_TAB = "extra_open_announcements_tab"
        const val EXTRA_OPEN_DISCUSSION_ID = "extra_open_discussion_id"
    }
}
