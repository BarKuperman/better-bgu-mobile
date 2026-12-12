package com.betterbgu.app.core.notifications

import com.betterbgu.app.core.security.AuthSessionState
import com.betterbgu.app.core.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlertScheduleReconcilerTest {

    private class FakeScheduleTarget : AlertScheduleTarget {
        val announcementsCalls = mutableListOf<Pair<Boolean, Long>>()
        val forumsCalls = mutableListOf<Pair<Boolean, Long>>()
        val gradesCalls = mutableListOf<Pair<Boolean, Long>>()
        val reminderCalls = mutableListOf<Boolean>()

        override fun syncAnnouncementsSchedule(enabled: Boolean, intervalMinutes: Long) {
            announcementsCalls += enabled to intervalMinutes
        }

        override fun syncForumsSchedule(enabled: Boolean, intervalMinutes: Long) {
            forumsCalls += enabled to intervalMinutes
        }

        override fun syncGradesSchedule(enabled: Boolean, intervalMinutes: Long) {
            gradesCalls += enabled to intervalMinutes
        }

        override fun syncAssignmentRemindersSchedule(enabled: Boolean) {
            reminderCalls += enabled
        }

        fun clear() {
            announcementsCalls.clear()
            forumsCalls.clear()
            gradesCalls.clear()
            reminderCalls.clear()
        }
    }

    @Test
    fun `sign out and sign back in reconciles exactly one periodic job per enabled category and skips unwatched forums`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val appScope = CoroutineScope(SupervisorJob() + dispatcher)
            val sessionFlow = MutableStateFlow<AuthSessionState>(AuthSessionState.Authenticated(1L))
            var hasWatchedForums = true
            val persistedSettings = AppSettings(
                announcementNotificationsEnabled = true,
                announcementCheckIntervalMinutes = 30L,
                forumNotificationsEnabled = true,
                forumCheckIntervalMinutes = 45L,
                gradeNotificationsEnabled = true,
                gradeCheckIntervalMinutes = 120L,
                quietHoursEnabled = true,
                assignmentRemindersEnabled = true,
            )
            val target = FakeScheduleTarget()

            AlertScheduleReconciler(
                appScope = appScope,
                sessionStateFlow = sessionFlow,
                readSettings = { persistedSettings },
                hasWatchedForumsOrThreads = { hasWatchedForums },
                target = target,
            )
            advanceUntilIdle()

            // Initial authenticated session reconciles all 4 categories (including watched forums).
            assertEquals(listOf(true to 30L), target.announcementsCalls)
            assertEquals(listOf(true to 45L), target.forumsCalls)
            assertEquals(listOf(true to 120L), target.gradesCalls)
            assertEquals(listOf(true), target.reminderCalls)

            // Sign out wipes Room (no watched forums in fresh sign-in) and transitions to Unauthenticated.
            target.clear()
            hasWatchedForums = false
            sessionFlow.value = AuthSessionState.Unauthenticated(loginSessionId = 1L)
            advanceUntilIdle()
            assertTrue(target.announcementsCalls.isEmpty())
            assertTrue(target.forumsCalls.isEmpty())
            assertTrue(target.gradesCalls.isEmpty())
            assertTrue(target.reminderCalls.isEmpty())

            // Sign back in -> reconciles announcements, grades, and local reminders once,
            // while keeping forums disabled because the fresh account has no watched forums.
            sessionFlow.value = AuthSessionState.Authenticated(2L)
            advanceUntilIdle()

            assertEquals(listOf(true to 30L), target.announcementsCalls)
            assertEquals(listOf(false to 45L), target.forumsCalls)
            assertEquals(listOf(true to 120L), target.gradesCalls)
            assertEquals(listOf(true), target.reminderCalls)
        }

    @Test
    fun `disabled categories stay cancelled and custom intervals are clamped`() = runTest {
        val plan = AlertSchedulePlanner.compute(
            settings = AppSettings(
                announcementNotificationsEnabled = false,
                announcementCheckIntervalMinutes = 5L,
                forumNotificationsEnabled = false,
                forumCheckIntervalMinutes = 20_000L,
                gradeNotificationsEnabled = true,
                gradeCheckIntervalMinutes = 90L,
                assignmentRemindersEnabled = false,
            ),
            hasWatchedForumsOrThreads = true,
        )

        assertFalse(plan.announcementsEnabled)
        assertEquals(BackgroundSyncScheduleRules.MIN_INTERVAL_MINUTES, plan.announcementsIntervalMinutes)
        assertFalse(plan.forumsEnabled)
        assertEquals(BackgroundSyncScheduleRules.MAX_INTERVAL_MINUTES, plan.forumsIntervalMinutes)
        assertTrue(plan.gradesEnabled)
        assertEquals(90L, plan.gradesIntervalMinutes)
        assertFalse(plan.assignmentRemindersEnabled)
    }

    @Test
    fun `reconciler does not reschedule repeatedly for the same authenticated session generation`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val sessionFlow = MutableStateFlow<AuthSessionState>(AuthSessionState.Loading)
        val target = FakeScheduleTarget()

        val reconciler = AlertScheduleReconciler(
            appScope = appScope,
            sessionStateFlow = sessionFlow,
            readSettings = {
                AppSettings(
                    announcementNotificationsEnabled = true,
                    gradeNotificationsEnabled = false,
                    forumNotificationsEnabled = false,
                    assignmentRemindersEnabled = true,
                )
            },
            hasWatchedForumsOrThreads = { false },
            target = target,
        )
        advanceUntilIdle()
        assertTrue(target.announcementsCalls.isEmpty())

        sessionFlow.value = AuthSessionState.Authenticated(1L)
        advanceUntilIdle()
        assertEquals(1, target.announcementsCalls.size)
        assertEquals(1, target.reminderCalls.size)

        // Calling reconcile again for the same session generation is a no-op.
        val repeated = reconciler.reconcileForSession(1L)
        assertEquals(null, repeated)
        assertEquals(1, target.announcementsCalls.size)
        assertEquals(1, target.reminderCalls.size)
    }
}
