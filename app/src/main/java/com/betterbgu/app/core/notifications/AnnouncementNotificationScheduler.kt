package com.betterbgu.app.core.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

class AnnouncementNotificationScheduler(
    private val context: Context,
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun syncAnnouncementsSchedule(enabled: Boolean, intervalMinutes: Long) {
        if (!enabled) {
            workManager.cancelUniqueWork(AnnouncementSyncWorker.WORK_NAME)
            return
        }
        val clampedMinutes = BackgroundSyncScheduleRules.clampIntervalMinutes(intervalMinutes)
        val request = PeriodicWorkRequestBuilder<AnnouncementSyncWorker>(
            clampedMinutes,
            TimeUnit.MINUTES,
        )
            .setInputData(
                workDataOf(AnnouncementSyncWorker.KEY_SYNC_KIND to AnnouncementSyncWorker.KIND_ANNOUNCEMENTS),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            AnnouncementSyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun syncForumsSchedule(enabled: Boolean, intervalMinutes: Long) {
        if (!enabled) {
            workManager.cancelUniqueWork(AnnouncementSyncWorker.FORUM_WORK_NAME)
            return
        }
        val clampedMinutes = BackgroundSyncScheduleRules.clampIntervalMinutes(intervalMinutes)
        val request = PeriodicWorkRequestBuilder<AnnouncementSyncWorker>(
            clampedMinutes,
            TimeUnit.MINUTES,
        )
            .setInputData(
                workDataOf(AnnouncementSyncWorker.KEY_SYNC_KIND to AnnouncementSyncWorker.KIND_FORUMS),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            AnnouncementSyncWorker.FORUM_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun syncGradesSchedule(enabled: Boolean, intervalMinutes: Long) {
        if (!enabled) {
            workManager.cancelUniqueWork(AnnouncementSyncWorker.GRADE_WORK_NAME)
            return
        }
        val clampedMinutes = BackgroundSyncScheduleRules.clampIntervalMinutes(intervalMinutes)
        val request = PeriodicWorkRequestBuilder<AnnouncementSyncWorker>(
            clampedMinutes,
            TimeUnit.MINUTES,
        )
            .setInputData(
                workDataOf(AnnouncementSyncWorker.KEY_SYNC_KIND to AnnouncementSyncWorker.KIND_GRADES),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            AnnouncementSyncWorker.GRADE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun cancel() {
        workManager.cancelUniqueWork(AnnouncementSyncWorker.WORK_NAME)
        workManager.cancelUniqueWork(AnnouncementSyncWorker.FORUM_WORK_NAME)
        workManager.cancelUniqueWork(AnnouncementSyncWorker.GRADE_WORK_NAME)
    }

    suspend fun cancelAndAwait(timeoutMs: Long = 3_000L) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val names = listOf(
            AnnouncementSyncWorker.WORK_NAME,
            AnnouncementSyncWorker.FORUM_WORK_NAME,
            AnnouncementSyncWorker.GRADE_WORK_NAME,
        )
        val ops = names.map { workManager.cancelUniqueWork(it) }
        ops.forEach { op ->
            runCatching { op.result.get(timeoutMs, TimeUnit.MILLISECONDS) }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val anyRunning = names.any { name ->
                runCatching {
                    workManager.getWorkInfosForUniqueWork(name)
                        .get(500L, TimeUnit.MILLISECONDS)
                        .any { it.state == androidx.work.WorkInfo.State.RUNNING }
                }.getOrDefault(false)
            }
            if (!anyRunning) break
            kotlinx.coroutines.delay(50L)
        }
    }
}
