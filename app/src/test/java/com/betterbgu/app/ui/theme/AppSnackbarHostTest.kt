package com.betterbgu.app.ui.theme

import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppSnackbarHostTest {

    @Test
    fun infoSnackbarStaysVisibleAndAutoDismissesAfter2200Ms() = runTest {
        val hostState = SnackbarHostState()
        val job = launch {
            hostState.showReplacingSnackbar("Added to Watchlist")
        }
        runCurrent()

        assertEquals("Added to Watchlist", hostState.currentSnackbarData?.visuals?.message)

        advanceTimeBy(2_100L)
        runCurrent()
        assertEquals("Added to Watchlist", hostState.currentSnackbarData?.visuals?.message)

        advanceTimeBy(200L)
        runCurrent()
        assertNull(hostState.currentSnackbarData)
        assertTrue(job.isCompleted)
    }

    @Test
    fun replacingSnackbarImmediatelySwapsAndFirstTimerDoesNotDismissSecond() = runTest {
        val hostState = SnackbarHostState()
        val firstJob = launch {
            hostState.showReplacingSnackbar("First message")
        }
        runCurrent()
        assertEquals("First message", hostState.currentSnackbarData?.visuals?.message)

        advanceTimeBy(1_500L)
        runCurrent()

        val secondJob = launch {
            hostState.showReplacingSnackbar("Second message")
        }
        runCurrent()

        assertTrue(firstJob.isCompleted)
        assertEquals("Second message", hostState.currentSnackbarData?.visuals?.message)

        // Pass the original 2200ms mark of the first snackbar (1500 + 800 = 2300ms)
        advanceTimeBy(800L)
        runCurrent()
        assertEquals("Second message", hostState.currentSnackbarData?.visuals?.message)

        // Second snackbar auto-dismisses after its own 2200ms window
        advanceTimeBy(1_500L)
        runCurrent()
        assertNull(hostState.currentSnackbarData)
        assertTrue(secondJob.isCompleted)
    }

    @Test
    fun actionableSnackbarInvokesUndoCallbackAndDoesNotAutoDismissAt2200Ms() = runTest {
        val hostState = SnackbarHostState()
        var undone = false
        val job = launch {
            hostState.showReplacingSnackbar(
                AppSnackbarEvent(
                    message = "Muted \"HW 1\"",
                    actionLabel = "Undo",
                    onAction = { undone = true },
                ),
            )
        }
        runCurrent()

        assertNotNull(hostState.currentSnackbarData)
        assertEquals("Undo", hostState.currentSnackbarData?.visuals?.actionLabel)

        advanceTimeBy(2_500L)
        runCurrent()
        assertEquals("Muted \"HW 1\"", hostState.currentSnackbarData?.visuals?.message)

        hostState.currentSnackbarData?.performAction()
        runCurrent()
        assertTrue(undone)
        assertNull(hostState.currentSnackbarData)
        assertTrue(job.isCompleted)
    }

    @Test
    fun insetRules_phoneMainTabsNavigationBarProducesZeroDoublePadding() {
        val extra = AppSnackbarInsetRules.computeExtraBottomPx(
            consumedBottomPx = 280, // 80dp NavigationBar + nav bar
            systemBarsBottomPx = 64,
            tappableBottomPx = 0,
            mandatoryGesturesBottomPx = 88,
            imeBottomPx = 0,
            scaffoldHandlesSystemBars = true,
        )
        assertEquals(0, extra)
    }

    @Test
    fun insetRules_phoneMainTabsWithKeyboardLiftsAboveImeWithoutDoubleSubtraction() {
        val extra = AppSnackbarInsetRules.computeExtraBottomPx(
            consumedBottomPx = 280,
            systemBarsBottomPx = 64,
            tappableBottomPx = 0,
            mandatoryGesturesBottomPx = 88,
            imeBottomPx = 900,
            scaffoldHandlesSystemBars = true,
        )
        assertEquals(620, extra) // 280 + 620 == 900
    }

    @Test
    fun insetRules_tabletOneUiPersistentTaskbarHandledByScaffoldAddsZeroDuplicate() {
        val extra = AppSnackbarInsetRules.computeExtraBottomPx(
            consumedBottomPx = 0,
            systemBarsBottomPx = 150,
            tappableBottomPx = 150,
            mandatoryGesturesBottomPx = 150,
            imeBottomPx = 0,
            scaffoldHandlesSystemBars = true,
        )
        assertEquals(0, extra)
    }

    @Test
    fun insetRules_tabletOneUiGestureZoneTallerThanNavBarAddsExactDelta() {
        val extra = AppSnackbarInsetRules.computeExtraBottomPx(
            consumedBottomPx = 0,
            systemBarsBottomPx = 60,
            tappableBottomPx = 0,
            mandatoryGesturesBottomPx = 110,
            imeBottomPx = 0,
            scaffoldHandlesSystemBars = true,
        )
        assertEquals(50, extra) // 60 + 50 == 110
    }

    @Test
    fun insetRules_embeddedTwoPaneDetailRespectsConsumedBottomAndAddsGestureDelta() {
        assertEquals(
            0,
            AppSnackbarInsetRules.computeExtraBottomPx(
                consumedBottomPx = 150,
                systemBarsBottomPx = 150,
                tappableBottomPx = 150,
                mandatoryGesturesBottomPx = 150,
                imeBottomPx = 0,
                scaffoldHandlesSystemBars = false,
            ),
        )
        assertEquals(
            50,
            AppSnackbarInsetRules.computeExtraBottomPx(
                consumedBottomPx = 60,
                systemBarsBottomPx = 60,
                tappableBottomPx = 0,
                mandatoryGesturesBottomPx = 110,
                imeBottomPx = 0,
                scaffoldHandlesSystemBars = false,
            ),
        )
    }

    @Test
    fun insetRules_playerWithoutScaffoldClearsFullOneUiTaskbar() {
        val extra = AppSnackbarInsetRules.computeExtraBottomPx(
            consumedBottomPx = 0,
            systemBarsBottomPx = 60,
            tappableBottomPx = 150,
            mandatoryGesturesBottomPx = 120,
            imeBottomPx = 0,
            scaffoldHandlesSystemBars = false,
        )
        assertEquals(150, extra)
    }
}
