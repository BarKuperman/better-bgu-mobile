package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.security.AuthSessionState
import com.betterbgu.app.core.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AlertSchedulePlan(
    val announcementsEnabled: Boolean,
    val announcementsIntervalMinutes: Long,
    val forumsEnabled: Boolean,
    val forumsIntervalMinutes: Long,
    val gradesEnabled: Boolean,
    val gradesIntervalMinutes: Long,
    val assignmentRemindersEnabled: Boolean,
)

/**
 * Pure JVM planner computing the desired unique periodic WorkManager schedules
 * from persisted [AppSettings] and local watched-forum presence.
 */
object AlertSchedulePlanner {
    fun compute(
        settings: AppSettings,
        hasWatchedForumsOrThreads: Boolean,
    ): AlertSchedulePlan {
        return AlertSchedulePlan(
            announcementsEnabled = settings.announcementNotificationsEnabled,
            announcementsIntervalMinutes = BackgroundSyncScheduleRules.clampIntervalMinutes(
                settings.announcementCheckIntervalMinutes,
            ),
            forumsEnabled = settings.forumNotificationsEnabled && hasWatchedForumsOrThreads,
            forumsIntervalMinutes = BackgroundSyncScheduleRules.clampIntervalMinutes(
                settings.forumCheckIntervalMinutes,
            ),
            gradesEnabled = settings.gradeNotificationsEnabled,
            gradesIntervalMinutes = BackgroundSyncScheduleRules.clampIntervalMinutes(
                settings.gradeCheckIntervalMinutes,
            ),
            assignmentRemindersEnabled = settings.assignmentRemindersEnabled,
        )
    }
}

interface AlertScheduleTarget {
    fun syncAnnouncementsSchedule(enabled: Boolean, intervalMinutes: Long)
    fun syncForumsSchedule(enabled: Boolean, intervalMinutes: Long)
    fun syncGradesSchedule(enabled: Boolean, intervalMinutes: Long)
    fun syncAssignmentRemindersSchedule(enabled: Boolean)
}

/**
 * Application-scoped reconciler that restores or cancels unique periodic alert workers
 * once per authenticated [AuthSessionState.Authenticated.sessionGeneration] (both on cold
 * startup when already signed in and after signing back in following a sign-out).
 *
 * Lives outside Compose so recompositions and configuration changes never reschedule work.
 */
class AlertScheduleReconciler(
    appScope: CoroutineScope,
    sessionStateFlow: StateFlow<AuthSessionState>,
    private val readSettings: suspend () -> AppSettings,
    private val hasWatchedForumsOrThreads: suspend () -> Boolean,
    private val target: AlertScheduleTarget,
) {
    private val mutex = Mutex()
    private var lastReconciledGeneration: Long? = null

    init {
        appScope.launch {
            sessionStateFlow.collect { state ->
                when (state) {
                    is AuthSessionState.Authenticated -> {
                        runCatching { reconcileForSession(state.sessionGeneration) }
                    }
                    AuthSessionState.Loading,
                    is AuthSessionState.Unauthenticated,
                    -> {
                        mutex.withLock {
                            lastReconciledGeneration = null
                        }
                    }
                }
            }
        }
    }

    suspend fun reconcileForSession(sessionGeneration: Long): AlertSchedulePlan? = mutex.withLock {
        if (lastReconciledGeneration == sessionGeneration) {
            return@withLock null
        }
        val settings = readSettings()
        val hasWatched = hasWatchedForumsOrThreads()
        val plan = AlertSchedulePlanner.compute(
            settings = settings,
            hasWatchedForumsOrThreads = hasWatched,
        )
        target.syncAnnouncementsSchedule(plan.announcementsEnabled, plan.announcementsIntervalMinutes)
        target.syncForumsSchedule(plan.forumsEnabled, plan.forumsIntervalMinutes)
        target.syncGradesSchedule(plan.gradesEnabled, plan.gradesIntervalMinutes)
        target.syncAssignmentRemindersSchedule(plan.assignmentRemindersEnabled)
        lastReconciledGeneration = sessionGeneration
        plan
    }
}
