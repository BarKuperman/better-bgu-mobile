package com.betterbgu.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutRulesTest {

    @Test
    fun widthClass_matchesMaterial3Breakpoints() {
        assertEquals(AppWidthClass.COMPACT, AdaptiveLayoutRules.widthClassFor(360))
        assertEquals(AppWidthClass.COMPACT, AdaptiveLayoutRules.widthClassFor(599))
        assertEquals(AppWidthClass.MEDIUM, AdaptiveLayoutRules.widthClassFor(600))
        assertEquals(AppWidthClass.MEDIUM, AdaptiveLayoutRules.widthClassFor(839))
        assertEquals(AppWidthClass.EXPANDED, AdaptiveLayoutRules.widthClassFor(840))
        assertEquals(AppWidthClass.EXPANDED, AdaptiveLayoutRules.widthClassFor(1280))
    }

    @Test
    fun navigationRailAndTwoPaneRules_followBreakpoints() {
        assertFalse(AdaptiveLayoutRules.supportsNavigationRail(599))
        assertTrue(AdaptiveLayoutRules.supportsNavigationRail(600))
        assertTrue(AdaptiveLayoutRules.supportsNavigationRail(900))

        assertFalse(AdaptiveLayoutRules.supportsTwoPane(839))
        assertTrue(AdaptiveLayoutRules.supportsTwoPane(840))
        assertFalse(AdaptiveLayoutRules.supportsCourseWorkspace(839))
        assertTrue(AdaptiveLayoutRules.supportsCourseWorkspace(840))
    }

    @Test
    fun courseSidebarAutoCollapse_appliesOnlyToMidTabletsOnTwoPaneSections() {
        // 840-1099dp + 2-pane section -> auto-collapse to 72dp rail
        assertTrue(AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(840, isTwoPaneSection = true))
        assertTrue(AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(1099, isTwoPaneSection = true))

        // 840-1099dp + single-pane section (Videos/Files/Grades) -> keep full 260dp sidebar
        assertFalse(AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(960, isTwoPaneSection = false))

        // Wide tablets (>= 1100dp) -> keep full 260dp sidebar even on 2-pane sections
        assertFalse(AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(1100, isTwoPaneSection = true))
        assertFalse(AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(1280, isTwoPaneSection = true))

        // Below Expanded -> false
        assertFalse(AdaptiveLayoutRules.shouldAutoCollapseCourseSidebar(720, isTwoPaneSection = true))
    }

    @Test
    fun gridColumnCounts_scaleAcrossPhoneMediumAndExpanded() {
        assertEquals(1, AdaptiveLayoutRules.courseGridColumns(412))
        assertEquals(2, AdaptiveLayoutRules.courseGridColumns(600))
        assertEquals(2, AdaptiveLayoutRules.courseGridColumns(999))
        assertEquals(3, AdaptiveLayoutRules.courseGridColumns(1000))

        assertEquals(1, AdaptiveLayoutRules.videoGridColumns(599))
        assertEquals(2, AdaptiveLayoutRules.videoGridColumns(600))
        assertEquals(2, AdaptiveLayoutRules.videoGridColumns(1099))
        assertEquals(3, AdaptiveLayoutRules.videoGridColumns(1100))

        assertEquals(2, AdaptiveLayoutRules.courseHubTileColumns(412))
        assertEquals(3, AdaptiveLayoutRules.courseHubTileColumns(600))

        assertEquals(1, AdaptiveLayoutRules.downloadsGridColumns(599))
        assertEquals(2, AdaptiveLayoutRules.downloadsGridColumns(600))
    }

    @Test
    fun splitVideoPlayerDefault_requiresLandscapeTabletWidth() {
        assertFalse(AdaptiveLayoutRules.shouldDefaultSplitVideoPlayer(widthDp = 640, isLandscape = true))
        assertFalse(AdaptiveLayoutRules.shouldDefaultSplitVideoPlayer(widthDp = 800, isLandscape = false))
        assertTrue(AdaptiveLayoutRules.shouldDefaultSplitVideoPlayer(widthDp = 700, isLandscape = true))
        assertTrue(AdaptiveLayoutRules.shouldDefaultSplitVideoPlayer(widthDp = 1120, isLandscape = true))
    }

    @Test
    fun listPaneWidth_isClampedBetween330And410Dp() {
        assertEquals(330, AdaptiveLayoutRules.listPaneWidthDp(700))
        assertEquals(360, AdaptiveLayoutRules.listPaneWidthDp(900))
        assertEquals(410, AdaptiveLayoutRules.listPaneWidthDp(1300))
    }

    @Test
    fun twoPaneGuardrail_neverSqueezesDetailBelow320Dp() {
        // 840dp window with manually expanded 260dp sidebar + 1dp divider -> 579dp remaining: must stay single-pane.
        val expandedSidebarAvailable = 840 - 260 - 1
        assertFalse(AdaptiveLayoutRules.canFitTwoPanes(expandedSidebarAvailable))

        // 840dp window with collapsed 72dp rail + 1dp divider -> 767dp remaining: fits 2 panes cleanly.
        val collapsedRailAvailable = 840 - 72 - 1
        assertTrue(AdaptiveLayoutRules.canFitTwoPanes(collapsedRailAvailable))
        val listWidth = AdaptiveLayoutRules.listPaneWidthDp(collapsedRailAvailable)
        assertTrue(listWidth >= AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)
        assertTrue(collapsedRailAvailable - listWidth - 1 >= AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)

        // Exact 641dp boundary -> 320dp list + 1dp divider + 320dp detail.
        assertFalse(AdaptiveLayoutRules.canFitTwoPanes(640))
        assertTrue(AdaptiveLayoutRules.canFitTwoPanes(641))
        val boundaryList = AdaptiveLayoutRules.listPaneWidthDp(641)
        assertEquals(320, boundaryList)
        assertEquals(320, 641 - boundaryList - 1)
    }

    @Test
    fun courseItemJump_opensInTwoPaneWhenCollapsedSidebarFits() {
        assertEquals(579, AdaptiveLayoutRules.courseWorkspaceWidthDp(840, useWorkspace = true, isSidebarCollapsed = false))
        assertEquals(767, AdaptiveLayoutRules.courseWorkspaceWidthDp(840, useWorkspace = true, isSidebarCollapsed = true))
        assertEquals(720, AdaptiveLayoutRules.courseWorkspaceWidthDp(720, useWorkspace = false, isSidebarCollapsed = false))

        // On 840-901dp tablets, collapsing the sidebar makes 2-pane fit cleanly.
        assertTrue(
            AdaptiveLayoutRules.canOpenItemInTwoPaneWorkspace(
                windowWidthDp = 840,
                useWorkspace = true,
                useTwoPane = true,
                hasDetailPane = true,
            ),
        )
        // Without a detail pane or on compact/medium windows, fall back to standalone route.
        assertFalse(
            AdaptiveLayoutRules.canOpenItemInTwoPaneWorkspace(
                windowWidthDp = 840,
                useWorkspace = true,
                useTwoPane = true,
                hasDetailPane = false,
            ),
        )
        assertFalse(
            AdaptiveLayoutRules.canOpenItemInTwoPaneWorkspace(
                windowWidthDp = 700,
                useWorkspace = false,
                useTwoPane = false,
                hasDetailPane = true,
            ),
        )
    }

    @Test
    fun mainTabContentWidthDp_subtractsNavigationRailFootprint() {
        assertEquals(412, AdaptiveLayoutRules.mainTabContentWidthDp(412, useNavigationRail = false))
        // 600dp foldable with 80dp NavigationRail + 1dp divider -> 519dp content -> 1 column (not cramped 2-col)
        val foldableContent = AdaptiveLayoutRules.mainTabContentWidthDp(600, useNavigationRail = true)
        assertEquals(519, foldableContent)
        assertEquals(1, AdaptiveLayoutRules.videoGridColumns(foldableContent))
        assertEquals(1, AdaptiveLayoutRules.courseGridColumns(foldableContent))
        assertEquals(1, AdaptiveLayoutRules.downloadsGridColumns(foldableContent))

        // 681dp -> 600dp content -> 2 columns cleanly
        val twoColContent = AdaptiveLayoutRules.mainTabContentWidthDp(681, useNavigationRail = true)
        assertEquals(600, twoColContent)
        assertEquals(2, AdaptiveLayoutRules.videoGridColumns(twoColContent))
        assertEquals(2, AdaptiveLayoutRules.courseGridColumns(twoColContent))
        assertEquals(2, AdaptiveLayoutRules.downloadsGridColumns(twoColContent))
    }
}
