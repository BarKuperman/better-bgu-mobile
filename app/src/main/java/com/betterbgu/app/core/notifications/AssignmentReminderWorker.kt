package com.betterbgu.app.core.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.betterbgu.app.BetterBguApplication
import com.betterbgu.app.MainActivity
import com.betterbgu.app.R
import com.betterbgu.app.core.network.MoodleAssignmentsGradesParsers

/**
 * Purely local WorkManager worker that checks cached Room assignment deadlines
 * and fires due-soon reminders with 0 Moodle network requests.
 */
class AssignmentReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? BetterBguApplication ?: return Result.success()
        val container = app.appContainer
        if (!container.credentialStore.hasCredentials()) {
            return Result.success()
        }
        val settings = container.settingsRepository.currentSettings()
        if (!settings.assignmentRemindersEnabled) {
            return Result.success()
        }
        if (settings.quietHoursEnabled &&
            BackgroundSyncScheduleRules.isWithinQuietHours(java.time.LocalTime.now().hour)
        ) {
            return Result.success()
        }

        val nowMs = System.currentTimeMillis()
        val allCached = container.database.assignmentDao().getAllOnce()
        val dueSoon = AssignmentReminderRules.selectDueSoonToRemind(
            assignments = allCached,
            nowMs = nowMs,
            leadHours = settings.assignmentReminderHoursBefore,
        )
        val allCachedQuizzes = container.database.quizDao().getAllOnce()
        val quizzesDueSoon = AssignmentReminderRules.selectQuizzesDueSoonToRemind(
            quizzes = allCachedQuizzes,
            nowMs = nowMs,
            leadHours = settings.assignmentReminderHoursBefore,
        )
        if (dueSoon.isEmpty() && quizzesDueSoon.isEmpty()) return Result.success()

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

        if (canNotify) {
            val nm = NotificationManagerCompat.from(applicationContext)
            for (item in dueSoon.take(6)) {
                val effectiveDue = item.effectiveDueDateMs
                val countdown = MoodleAssignmentsGradesParsers.formatDueCountdown(
                    dueDateMs = item.dueDateMs,
                    extensionDueDateMs = item.extensionDueDateMs,
                    nowMs = nowMs,
                )
                val dueStr = MoodleAssignmentsGradesParsers.formatDueDate(effectiveDue)
                val intent = Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_ASSIGNMENT_ID, item.assignId)
                }
                val pending = PendingIntent.getActivity(
                    applicationContext,
                    (70_000 + (item.assignId % 20_000L)).toInt(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = NotificationCompat.Builder(applicationContext, ASSIGNMENTS_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("${item.courseName.ifBlank { "Assignment" }} · $countdown")
                    .setContentText("${item.name} ($dueStr)")
                    .setStyle(
                        NotificationCompat.BigTextStyle()
                            .bigText("${item.name}\nDue: $dueStr ($countdown)"),
                    )
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                nm.notify((NOTIFICATION_BASE_ID + (item.assignId % 50_000L)).toInt(), notification)
                container.database.assignmentDao().markReminded(item.assignId, effectiveDue)
            }

            for (quiz in quizzesDueSoon.take(6)) {
                val closeMs = quiz.timeCloseMs
                val countdown = com.betterbgu.app.core.network.MoodleQuizParsers.formatCloseCountdown(
                    timeCloseMs = closeMs,
                    nowMs = nowMs,
                )
                val closeStr = MoodleAssignmentsGradesParsers.formatDueDate(closeMs)
                val intent = Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_QUIZ_ID, quiz.quizId)
                }
                val pending = PendingIntent.getActivity(
                    applicationContext,
                    (90_000 + (quiz.quizId % 20_000L)).toInt(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = NotificationCompat.Builder(applicationContext, ASSIGNMENTS_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("${quiz.courseName.ifBlank { "Quiz" }} · $countdown")
                    .setContentText("${quiz.name} ($closeStr)")
                    .setStyle(
                        NotificationCompat.BigTextStyle()
                            .bigText("${quiz.name}\nCloses: $closeStr ($countdown)"),
                    )
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                nm.notify((QUIZ_NOTIFICATION_BASE_ID + (quiz.quizId % 50_000L)).toInt(), notification)
                container.database.quizDao().markReminded(quiz.quizId, closeMs)
            }
        }
        return Result.success()
    }

    companion object {
        const val ASSIGNMENTS_CHANNEL_ID = "better_bgu_assignments"
        const val EXTRA_OPEN_ASSIGNMENT_ID = "extra_open_assignment_id"
        const val EXTRA_OPEN_QUIZ_ID = "extra_open_quiz_id"
        private const val NOTIFICATION_BASE_ID = 60_000
        private const val QUIZ_NOTIFICATION_BASE_ID = 120_000
    }
}
