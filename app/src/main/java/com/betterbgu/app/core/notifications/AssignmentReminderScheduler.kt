package com.betterbgu.app.core.notifications

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules purely local due-date reminder checks over cached Room assignments (0 network calls).
 */
class AssignmentReminderScheduler(
    private val context: Context,
) {
    fun updateSchedule(
        enabled: Boolean,
        triggerImmediateCheck: Boolean = true,
    ) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            wm.cancelUniqueWork(UNIQUE_IMMEDIATE_WORK)
            return
        }
        val periodic = PeriodicWorkRequestBuilder<AssignmentReminderWorker>(3, TimeUnit.HOURS)
            .build()
        wm.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic,
        )
        if (triggerImmediateCheck) {
            triggerLocalCheckNow()
        }
    }

    fun triggerLocalCheckNow() {
        val wm = WorkManager.getInstance(context)
        val oneTime = OneTimeWorkRequestBuilder<AssignmentReminderWorker>().build()
        wm.enqueueUniqueWork(
            UNIQUE_IMMEDIATE_WORK,
            ExistingWorkPolicy.REPLACE,
            oneTime,
        )
    }

    suspend fun cancelAndAwait(timeoutMs: Long = 3_000L) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val wm = WorkManager.getInstance(context)
        val names = listOf(UNIQUE_PERIODIC_WORK, UNIQUE_IMMEDIATE_WORK)
        val ops = names.map { wm.cancelUniqueWork(it) }
        ops.forEach { op ->
            runCatching { op.result.get(timeoutMs, TimeUnit.MILLISECONDS) }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val anyRunning = names.any { name ->
                runCatching {
                    wm.getWorkInfosForUniqueWork(name)
                        .get(500L, TimeUnit.MILLISECONDS)
                        .any { it.state == androidx.work.WorkInfo.State.RUNNING }
                }.getOrDefault(false)
            }
            if (!anyRunning) break
            kotlinx.coroutines.delay(50L)
        }
    }

    companion object {
        private const val UNIQUE_PERIODIC_WORK = "better_bgu_assignment_reminders_periodic"
        private const val UNIQUE_IMMEDIATE_WORK = "better_bgu_assignment_reminders_now"
    }
}
