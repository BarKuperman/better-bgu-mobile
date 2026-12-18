package com.betterbgu.app.feature.videos

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class CourseVideosRefreshCoordinatorTest {

    private class Harness(
        val scope: CoroutineScope,
        val hasCachedLectures: suspend () -> Boolean,
        val refreshLectures: suspend (incrementalIfCached: Boolean, onPageProgress: (Int, Int) -> Unit) -> Result<*>,
    ) {
        val isRefreshing = MutableStateFlow(false)
        val isBackgroundChecking = MutableStateFlow(false)
        val loadingMorePages = MutableStateFlow<Pair<Int, Int>?>(null)
        val showLoadingMoreFooter = MutableStateFlow(false)
        val errorMessage = MutableStateFlow<String?>(null)

        val coordinator = VideoRefreshCoordinator(
            scope = scope,
            isRefreshing = isRefreshing,
            isBackgroundChecking = isBackgroundChecking,
            loadingMorePages = loadingMorePages,
            showLoadingMoreFooter = showLoadingMoreFooter,
            errorMessage = errorMessage,
            hasCachedLectures = hasCachedLectures,
            refreshLectures = refreshLectures,
        )
    }

    @Test
    fun doubleManualTapDuringSuspendedCacheCheckStartsOnlyOneRefresh() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val cacheGate = CompletableDeferred<Boolean>()
            val fetchCalls = AtomicInteger(0)
            val fetchGate = CompletableDeferred<Result<Unit>>()

            val h = Harness(
                scope = scope,
                hasCachedLectures = { cacheGate.await() },
                refreshLectures = { _, _ ->
                    fetchCalls.incrementAndGet()
                    fetchGate.await()
                },
            )

            assertTrue(h.coordinator.startRefresh(isManualFullRefresh = true))
            // Synchronous flag update before cacheGate resumes (eliminates TOCTOU and AppRefreshBox race)
            assertTrue(h.isRefreshing.value)
            assertFalse(h.isBackgroundChecking.value)

            // Second tap while first is still awaiting hasCachedLectures must be skipped
            assertFalse(h.coordinator.startRefresh(isManualFullRefresh = true))
            // Auto stale check while manual refresh is active must also be skipped
            assertFalse(h.coordinator.startRefresh(isManualFullRefresh = false))

            cacheGate.complete(true)
            fetchGate.complete(Result.success(Unit))
            h.coordinator.joinActiveForTest()

            assertEquals(1, fetchCalls.get())
            assertFalse(h.isRefreshing.value)
            assertFalse(h.isBackgroundChecking.value)
            assertNull(h.errorMessage.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun manualPullCancelsActiveIncrementalCheckAndRunsFullRefreshCleanly() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val autoStarted = CompletableDeferred<Unit>()
            val autoHold = CompletableDeferred<Unit>()
            val incrementalFlags = mutableListOf<Boolean>()
            val fullRefreshGate = CompletableDeferred<Result<Unit>>()

            val h = Harness(
                scope = scope,
                hasCachedLectures = { true },
                refreshLectures = { incremental, _ ->
                    incrementalFlags += incremental
                    if (incremental) {
                        autoStarted.complete(Unit)
                        autoHold.await()
                        Result.success(Unit)
                    } else {
                        fullRefreshGate.await()
                    }
                },
            )

            assertTrue(h.coordinator.startRefresh(isManualFullRefresh = false))
            autoStarted.await()
            assertTrue(h.isBackgroundChecking.value)
            assertFalse(h.isRefreshing.value)

            // User pulls to refresh: must supersede incremental check with full refresh
            assertTrue(h.coordinator.startRefresh(isManualFullRefresh = true))
            assertTrue(h.isRefreshing.value)
            assertFalse(h.isBackgroundChecking.value)
            assertNull(h.errorMessage.value)

            fullRefreshGate.complete(Result.success(Unit))
            h.coordinator.joinActiveForTest()

            assertEquals(listOf(true, false), incrementalFlags)
            assertFalse(h.isRefreshing.value)
            assertFalse(h.isBackgroundChecking.value)
            assertNull(h.errorMessage.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun hasCachedLecturesFailureResetsFlagsAndSetsError() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val h = Harness(
                scope = scope,
                hasCachedLectures = { throw IOException("DB busy") },
                refreshLectures = { _, _ -> Result.success(Unit) },
            )

            assertTrue(h.coordinator.startRefresh(isManualFullRefresh = true))
            h.coordinator.joinActiveForTest()

            assertFalse(h.isRefreshing.value)
            assertFalse(h.isBackgroundChecking.value)
            assertNull(h.loadingMorePages.value)
            assertFalse(h.showLoadingMoreFooter.value)
            assertEquals("DB busy", h.errorMessage.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancellationResultIsNotShownAsErrorMessage() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val h = Harness(
                scope = scope,
                hasCachedLectures = { true },
                refreshLectures = { _, _ -> Result.failure<Unit>(CancellationException("superseded")) },
            )

            assertTrue(h.coordinator.startRefresh(isManualFullRefresh = true))
            h.coordinator.joinActiveForTest()

            assertFalse(h.isRefreshing.value)
            assertFalse(h.isBackgroundChecking.value)
            assertNull(h.errorMessage.value)
        } finally {
            scope.cancel()
        }
    }
}
