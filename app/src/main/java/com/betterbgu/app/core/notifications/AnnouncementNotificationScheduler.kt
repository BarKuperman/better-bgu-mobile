package com.betterbgu.app.core.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class AnnouncementNotificationScheduler(
    private val context: Context,
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun syncSchedule(enabled: Boolean, intervalMinutes: Long) {
        if (!enabled) {
            cancel()
            return
        }
        val clampedMinutes = intervalMinutes.coerceIn(15L, 720L)
        val request = PeriodicWorkRequestBuilder<AnnouncementSyncWorker>(
            clampedMinutes,
            TimeUnit.MINUTES,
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

    fun cancel() {
        workManager.cancelUniqueWork(AnnouncementSyncWorker.WORK_NAME)
    }
}
