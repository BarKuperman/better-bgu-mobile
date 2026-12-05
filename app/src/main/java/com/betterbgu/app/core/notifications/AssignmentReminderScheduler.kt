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
    fun updateSchedule(enabled: Boolean) {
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
        triggerLocalCheckNow()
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

    companion object {
        private const val UNIQUE_PERIODIC_WORK = "better_bgu_assignment_reminders_periodic"
        private const val UNIQUE_IMMEDIATE_WORK = "better_bgu_assignment_reminders_now"
    }
}
