package com.betterbgu.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class AppRefreshBoxTest {

    @Test
    fun automaticAndBackgroundRefreshesUseThinTopBarInsteadOfPullSpinner() {
        assertEquals(
            RefreshIndicatorMode.TOP_BAR_INDETERMINATE,
            RefreshIndicatorRules.resolve(isRefreshing = true, isManualPull = false, progress = null),
        )
        assertEquals(
            RefreshIndicatorMode.TOP_BAR_DETERMINATE,
            RefreshIndicatorRules.resolve(isRefreshing = true, isManualPull = false, progress = 0.4f),
        )
        assertEquals(
            RefreshIndicatorMode.TOP_BAR_DETERMINATE,
            RefreshIndicatorRules.resolve(isRefreshing = false, isManualPull = false, progress = 0.6f),
        )
    }

    @Test
    fun manualSwipeToRefreshShowsPullSpinnerUntilRefreshEnds() {
        assertEquals(
            RefreshIndicatorMode.PULL_SPINNER,
            RefreshIndicatorRules.resolve(isRefreshing = true, isManualPull = true, progress = null),
        )
        // Once page 0 completes and isRefreshing flips false while progress continues, hands off to 2dp determinate bar.
        assertEquals(
            RefreshIndicatorMode.TOP_BAR_DETERMINATE,
            RefreshIndicatorRules.resolve(isRefreshing = false, isManualPull = true, progress = 0.25f),
        )
        assertEquals(
            RefreshIndicatorMode.NONE,
            RefreshIndicatorRules.resolve(isRefreshing = false, isManualPull = false, progress = null),
        )
    }
}
