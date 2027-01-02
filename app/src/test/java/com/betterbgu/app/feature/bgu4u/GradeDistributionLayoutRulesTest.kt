package com.betterbgu.app.feature.bgu4u

import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeDistributionLayoutRulesTest {

    @Test
    fun breakpoints_matchTabletTwoPaneAndToolbarThresholds() {
        assertFalse(GradeDistributionLayoutRules.supportsTwoPane(839))
        assertTrue(GradeDistributionLayoutRules.supportsTwoPane(840))
        assertTrue(GradeDistributionLayoutRules.supportsTwoPane(1280))

        assertFalse(GradeDistributionLayoutRules.showTopBarActionLabels(959))
        assertTrue(GradeDistributionLayoutRules.showTopBarActionLabels(960))
        assertFalse(GradeDistributionLayoutRules.useSingleRowFilterToolbar(959))
        assertTrue(GradeDistributionLayoutRules.useSingleRowFilterToolbar(960))
    }

    @Test
    fun secondaryPaneWidth_respectsMinPrimaryAndSecondaryGuardrails() {
        listOf(840, 960, 1100, 1280, 1600).forEach { widthDp ->
            val secondary = GradeDistributionLayoutRules.secondaryPaneWidthDp(widthDp)
            val contentWidth = minOf(widthDp, GradeDistributionLayoutRules.WORKSPACE_MAX_WIDTH_DP) - 40
            val primary = contentWidth - secondary - GradeDistributionLayoutRules.PANE_GAP_DP
            assertTrue("Secondary pane must stay >= 320dp at $widthDp", secondary >= AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)
            assertTrue("Secondary pane must stay <= 430dp at $widthDp", secondary <= GradeDistributionLayoutRules.MAX_SECONDARY_PANE_DP)
            assertTrue("Primary pane must stay >= 320dp at $widthDp", primary >= AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)
        }
    }

    @Test
    fun bandSummaries_andBucketMapping_partitionAllTenBuckets() {
        val buckets = listOf(
            GradeDistributionBucket("0-55", 10),
            GradeDistributionBucket("56-59", 5),
            GradeDistributionBucket("60-64", 10),
            GradeDistributionBucket("65-69", 10),
            GradeDistributionBucket("70-74", 15),
            GradeDistributionBucket("75-79", 15),
            GradeDistributionBucket("80-84", 15),
            GradeDistributionBucket("85-89", 10),
            GradeDistributionBucket("90-94", 6),
            GradeDistributionBucket("94<", 4),
        )

        assertEquals(GradeBandFilter.FAIL, GradeDistributionLayoutRules.bandForBucketLabel("0-55"))
        assertEquals(GradeBandFilter.LOW, GradeDistributionLayoutRules.bandForBucketLabel("70-74"))
        assertEquals(GradeBandFilter.MID, GradeDistributionLayoutRules.bandForBucketLabel("80-84"))
        assertEquals(GradeBandFilter.HIGH, GradeDistributionLayoutRules.bandForBucketLabel("94<"))
        assertNull(GradeDistributionLayoutRules.bandForBucketLabel("unknown"))

        val summaries = GradeDistributionLayoutRules.computeBandSummaries(buckets)
        assertEquals(4, summaries.size)
        assertEquals(10, summaries[0].count)
        assertEquals(10f, summaries[0].percent, 0.01f)
        assertEquals(40, summaries[1].count)
        assertEquals(40f, summaries[1].percent, 0.01f)
        assertEquals(40, summaries[2].count)
        assertEquals(40f, summaries[2].percent, 0.01f)
        assertEquals(10, summaries[3].count)
        assertEquals(10f, summaries[3].percent, 0.01f)
    }

    @Test
    fun meanMarkerFraction_mapsMonotonicallyInsideAxisBounds() {
        val low = GradeDistributionLayoutRules.meanMarkerFraction(40.0)
        val mid = GradeDistributionLayoutRules.meanMarkerFraction(74.8)
        val high = GradeDistributionLayoutRules.meanMarkerFraction(96.0)

        assertTrue(low in 0.06f..0.15f)
        assertTrue(mid in 0.45f..0.55f)
        assertTrue(high in 0.90f..0.94f)
        assertTrue(low < mid && mid < high)
    }

    @Test
    fun topCumulativePercent_computesAtOrAboveSelectedBucket() {
        val buckets = listOf(
            GradeDistributionBucket("0-55", 20),
            GradeDistributionBucket("56-59", 10),
            GradeDistributionBucket("60-64", 10),
            GradeDistributionBucket("65-69", 10),
            GradeDistributionBucket("70-74", 10),
            GradeDistributionBucket("75-79", 10),
            GradeDistributionBucket("80-84", 10),
            GradeDistributionBucket("85-89", 10),
            GradeDistributionBucket("90-94", 6),
            GradeDistributionBucket("94<", 4),
        )
        assertEquals(100.0, GradeDistributionLayoutRules.computeTopCumulativePercent(buckets, 0)!!, 0.01)
        assertEquals(10.0, GradeDistributionLayoutRules.computeTopCumulativePercent(buckets, 8)!!, 0.01)
        assertEquals(4.0, GradeDistributionLayoutRules.computeTopCumulativePercent(buckets, 9)!!, 0.01)
        assertNull(GradeDistributionLayoutRules.computeTopCumulativePercent(buckets, 10))
    }
}
