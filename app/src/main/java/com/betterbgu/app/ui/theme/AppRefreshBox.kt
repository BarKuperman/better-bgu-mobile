package com.betterbgu.app.ui.theme

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

enum class RefreshIndicatorMode {
    NONE,
    PULL_SPINNER,
    TOP_BAR_INDETERMINATE,
    TOP_BAR_DETERMINATE,
}

/**
 * Pure-JVM rules deciding which refresh indicator to display:
 * - Manual swipe-to-refresh shows the elastic circular pull-to-refresh spinner attached to the gesture.
 * - Automatic / background refreshes and button-triggered refreshes show a zero-layout-shift 2dp top bar.
 * - Optional determinate [progress] (`0f..1f`) upgrades the top bar to determinate progress.
 */
object RefreshIndicatorRules {
    fun resolve(
        isRefreshing: Boolean,
        isManualPull: Boolean,
        progress: Float? = null,
    ): RefreshIndicatorMode = when {
        isRefreshing && isManualPull -> RefreshIndicatorMode.PULL_SPINNER
        progress != null -> RefreshIndicatorMode.TOP_BAR_DETERMINATE
        isRefreshing -> RefreshIndicatorMode.TOP_BAR_INDETERMINATE
        else -> RefreshIndicatorMode.NONE
    }
}

/**
 * Drop-in replacement for Material 3 `PullToRefreshBox` that follows modern Android refresh UX:
 * - Physical swipe-down triggers the elastic circular pull-to-refresh spinner.
 * - Automatic/background stale refreshes and non-gesture refreshes display a thin 2dp
 *   `LinearProgressIndicator` along the top edge with zero layout shift.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var manualPullInFlight by remember { mutableStateOf(false) }
    var sawRefreshingDuringPull by remember { mutableStateOf(false) }
    var pullGeneration by remember { mutableIntStateOf(0) }

    LaunchedEffect(isRefreshing, manualPullInFlight, pullGeneration) {
        if (manualPullInFlight) {
            if (isRefreshing) {
                sawRefreshingDuringPull = true
            } else if (sawRefreshingDuringPull) {
                manualPullInFlight = false
                sawRefreshingDuringPull = false
            } else {
                // Guard if onRefresh() is a no-op and never flips isRefreshing = true.
                delay(250L)
                if (!isRefreshing) {
                    manualPullInFlight = false
                }
            }
        } else {
            sawRefreshingDuringPull = false
        }
    }

    val mode = RefreshIndicatorRules.resolve(
        isRefreshing = isRefreshing,
        isManualPull = manualPullInFlight,
        progress = progress,
    )

    PullToRefreshBox(
        isRefreshing = mode == RefreshIndicatorMode.PULL_SPINNER,
        onRefresh = {
            manualPullInFlight = true
            sawRefreshingDuringPull = false
            pullGeneration++
            onRefresh()
        },
        modifier = modifier,
    ) {
        content()
        when (mode) {
            RefreshIndicatorMode.TOP_BAR_DETERMINATE -> {
                LinearProgressIndicator(
                    progress = { (progress ?: 0f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.TopCenter),
                )
            }
            RefreshIndicatorMode.TOP_BAR_INDETERMINATE -> {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.TopCenter),
                )
            }
            RefreshIndicatorMode.NONE,
            RefreshIndicatorMode.PULL_SPINNER,
            -> Unit
        }
    }
}
