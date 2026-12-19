package com.betterbgu.app.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class AppWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

data class AppWindowLayoutInfo(
    val widthClass: AppWidthClass = AppWidthClass.COMPACT,
    val widthDp: Int = 400,
    val heightDp: Int = 800,
) {
    val isCompact: Boolean get() = widthClass == AppWidthClass.COMPACT
    val isMedium: Boolean get() = widthClass == AppWidthClass.MEDIUM
    val isExpanded: Boolean get() = widthClass == AppWidthClass.EXPANDED
    val isLandscape: Boolean get() = widthDp > heightDp
    val useNavigationRail: Boolean get() = AdaptiveLayoutRules.supportsNavigationRail(widthDp)
    val useTwoPane: Boolean get() = AdaptiveLayoutRules.supportsTwoPane(widthDp)
    val useCourseWorkspace: Boolean get() = AdaptiveLayoutRules.supportsCourseWorkspace(widthDp)
    val mainTabContentWidthDp: Int
        get() = AdaptiveLayoutRules.mainTabContentWidthDp(widthDp, useNavigationRail)
}

val LocalWindowLayoutInfo = staticCompositionLocalOf { AppWindowLayoutInfo() }

/**
 * Pure Kotlin adaptive layout rules (unit-testable, zero Android dependencies).
 * Breakpoints match Material 3 WindowSizeClass + Better BGU `docs/design.md`.
 */
object AdaptiveLayoutRules {
    const val MEDIUM_MIN_WIDTH_DP = 600
    const val EXPANDED_MIN_WIDTH_DP = 840
    const val WIDE_EXPANDED_MIN_WIDTH_DP = 1100
    const val SPLIT_PLAYER_MIN_WIDTH_DP = 700
    const val MIN_PANE_WIDTH_DP = 320
    const val PANE_DIVIDER_WIDTH_DP = 1
    const val MIN_TWO_PANE_AVAILABLE_WIDTH_DP = MIN_PANE_WIDTH_DP * 2 + PANE_DIVIDER_WIDTH_DP
    const val NAVIGATION_RAIL_WIDTH_DP = 80
    const val NAVIGATION_RAIL_FOOTPRINT_DP = NAVIGATION_RAIL_WIDTH_DP + PANE_DIVIDER_WIDTH_DP

    fun widthClassFor(widthDp: Int): AppWidthClass = when {
        widthDp >= EXPANDED_MIN_WIDTH_DP -> AppWidthClass.EXPANDED
        widthDp >= MEDIUM_MIN_WIDTH_DP -> AppWidthClass.MEDIUM
        else -> AppWidthClass.COMPACT
    }

    fun supportsNavigationRail(widthDp: Int): Boolean = widthDp >= MEDIUM_MIN_WIDTH_DP

    fun supportsTwoPane(widthDp: Int): Boolean = widthDp >= EXPANDED_MIN_WIDTH_DP

    fun supportsCourseWorkspace(widthDp: Int): Boolean = widthDp >= EXPANDED_MIN_WIDTH_DP

    fun mainTabContentWidthDp(windowWidthDp: Int, useNavigationRail: Boolean): Int {
        val railFootprint = if (useNavigationRail) NAVIGATION_RAIL_FOOTPRINT_DP else 0
        return (windowWidthDp - railFootprint).coerceAtLeast(0)
    }

    const val SIDEBAR_COLLAPSED_WIDTH_DP = 72
    const val SIDEBAR_EXPANDED_WIDTH_DP = 260

    /**
     * Returns true only when [availableWidthDp] (measured after any persistent rail or sidebar)
     * can fit both a list pane and a detail pane at >= [MIN_PANE_WIDTH_DP] plus a 1dp divider.
     */
    fun canFitTwoPanes(availableWidthDp: Int): Boolean =
        availableWidthDp >= MIN_TWO_PANE_AVAILABLE_WIDTH_DP

    fun courseWorkspaceWidthDp(
        windowWidthDp: Int,
        useWorkspace: Boolean,
        isSidebarCollapsed: Boolean,
    ): Int {
        val footprint = if (useWorkspace) {
            (if (isSidebarCollapsed) SIDEBAR_COLLAPSED_WIDTH_DP else SIDEBAR_EXPANDED_WIDTH_DP) +
                PANE_DIVIDER_WIDTH_DP
        } else {
            0
        }
        return (windowWidthDp - footprint).coerceAtLeast(0)
    }

    /**
     * Returns true when an explicit item jump (Sidebar "Next assignment" or Course Page activity)
     * can open inside the 2-pane workspace (collapsing an expanded sidebar on 840-901dp if needed).
     */
    fun canOpenItemInTwoPaneWorkspace(
        windowWidthDp: Int,
        useWorkspace: Boolean,
        useTwoPane: Boolean,
        hasDetailPane: Boolean,
    ): Boolean {
        if (!useTwoPane || !hasDetailPane) return false
        val maxAvailableWidthDp = courseWorkspaceWidthDp(
            windowWidthDp = windowWidthDp,
            useWorkspace = useWorkspace,
            isSidebarCollapsed = true,
        )
        return canFitTwoPanes(maxAvailableWidthDp)
    }

    /**
     * Inside a course on 840-1099dp screens, auto-collapse the Course Sidebar to a 72dp rail
     * whenever a 2-pane section (Assignments / Quizzes / Announcements / single-forum) is active
     * so list and detail panes never squeeze below 320dp.
     */
    fun shouldAutoCollapseCourseSidebar(widthDp: Int, isTwoPaneSection: Boolean): Boolean {
        return widthDp in EXPANDED_MIN_WIDTH_DP until WIDE_EXPANDED_MIN_WIDTH_DP && isTwoPaneSection
    }

    fun courseGridColumns(widthDp: Int): Int = when {
        widthDp >= 1000 -> 3
        widthDp >= MEDIUM_MIN_WIDTH_DP -> 2
        else -> 1
    }

    fun videoGridColumns(widthDp: Int): Int = when {
        widthDp >= WIDE_EXPANDED_MIN_WIDTH_DP -> 3
        widthDp >= MEDIUM_MIN_WIDTH_DP -> 2
        else -> 1
    }

    fun courseHubTileColumns(widthDp: Int): Int = if (widthDp >= MEDIUM_MIN_WIDTH_DP) 3 else 2

    fun downloadsGridColumns(widthDp: Int): Int = if (widthDp >= MEDIUM_MIN_WIDTH_DP) 2 else 1

    fun shouldDefaultSplitVideoPlayer(widthDp: Int, isLandscape: Boolean): Boolean {
        return widthDp >= SPLIT_PLAYER_MIN_WIDTH_DP && isLandscape
    }

    fun listPaneWidthDp(availableWidthDp: Int): Int {
        val maxListForDetailMin = (availableWidthDp - PANE_DIVIDER_WIDTH_DP - MIN_PANE_WIDTH_DP)
            .coerceAtLeast(MIN_PANE_WIDTH_DP)
        val upper = minOf(410, maxListForDetailMin)
        val lower = minOf(330, upper)
        return (availableWidthDp * 0.40f).toInt().coerceIn(lower, upper)
    }
}

/**
 * Centers content horizontally and caps its maximum width (default 760dp per `docs/design.md`)
 * so reading, settings, and form screens stay comfortable on tablets without stretching edge-to-edge.
 */
@Composable
fun ReadableWidthContainer(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 760.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = maxWidth),
            content = content,
        )
    }
}
