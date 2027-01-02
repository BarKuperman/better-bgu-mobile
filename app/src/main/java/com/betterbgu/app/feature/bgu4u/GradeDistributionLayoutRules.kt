package com.betterbgu.app.feature.bgu4u

import com.betterbgu.app.core.network.bgu4u.GradeDistributionBucket
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules

enum class GradeBandFilter(
    val rangeLabel: String,
    val inspectLabelHe: String,
) {
    FAIL(rangeLabel = "0–55", inspectLabelHe = "0–55 (נכשלים)"),
    LOW(rangeLabel = "56–74", inspectLabelHe = "56–74"),
    MID(rangeLabel = "75–89", inspectLabelHe = "75–89"),
    HIGH(rangeLabel = "90+", inspectLabelHe = "90+ (מצוינים)"),
}

data class GradeBandSummaryItem(
    val filter: GradeBandFilter,
    val count: Int,
    val percent: Float,
)

/**
 * Pure-JVM layout & inspection rules for the adaptive tablet Grade Distribution workspace.
 */
object GradeDistributionLayoutRules {
    const val WORKSPACE_MAX_WIDTH_DP = 1320
    const val COMPACT_MAX_WIDTH_DP = 680
    const val WIDE_TOOLBAR_MIN_WIDTH_DP = 960
    const val MIN_SECONDARY_PANE_DP = 340
    const val MAX_SECONDARY_PANE_DP = 430
    const val TABLET_TERM_DIALOG_MAX_WIDTH_DP = 460
    const val PANE_GAP_DP = 18

    fun supportsTwoPane(windowWidthDp: Int): Boolean =
        AdaptiveLayoutRules.supportsTwoPane(windowWidthDp)

    fun showTopBarActionLabels(windowWidthDp: Int): Boolean =
        windowWidthDp >= WIDE_TOOLBAR_MIN_WIDTH_DP

    fun useSingleRowFilterToolbar(windowWidthDp: Int): Boolean =
        windowWidthDp >= WIDE_TOOLBAR_MIN_WIDTH_DP

    /**
     * Computes the Multi-Year Comparison side-pane width inside the tablet workspace while
     * guaranteeing both the primary histogram pane and the secondary pane stay >= 320dp.
     */
    fun secondaryPaneWidthDp(windowWidthDp: Int): Int {
        val effectiveWidth = minOf(windowWidthDp, WORKSPACE_MAX_WIDTH_DP)
        val contentWidth = (effectiveWidth - 40).coerceAtLeast(AdaptiveLayoutRules.MIN_TWO_PANE_AVAILABLE_WIDTH_DP)
        val maxForPrimaryMin = (contentWidth - PANE_GAP_DP - 420)
            .coerceAtLeast(AdaptiveLayoutRules.MIN_PANE_WIDTH_DP)
        val upper = minOf(MAX_SECONDARY_PANE_DP, maxForPrimaryMin)
        val lower = minOf(MIN_SECONDARY_PANE_DP, upper)
        return (contentWidth * 0.38f).toInt().coerceIn(lower, upper)
    }

    fun bandForBucketLabel(label: String): GradeBandFilter? = when (label) {
        "0-55" -> GradeBandFilter.FAIL
        "56-59", "60-64", "65-69", "70-74" -> GradeBandFilter.LOW
        "75-79", "80-84", "85-89" -> GradeBandFilter.MID
        "90-94", "94<" -> GradeBandFilter.HIGH
        else -> null
    }

    fun computeBandSummaries(
        buckets: List<GradeDistributionBucket>,
        totalExaminees: Int = 0,
    ): List<GradeBandSummaryItem> {
        val bucketTotal = buckets.sumOf { it.count.coerceAtLeast(0) }
        val total = if (bucketTotal > 0) bucketTotal else totalExaminees
        if (total <= 0) return emptyList()

        var fail = 0
        var low = 0
        var mid = 0
        var high = 0
        for (bucket in buckets) {
            val count = bucket.count.coerceAtLeast(0)
            when (bandForBucketLabel(bucket.label)) {
                GradeBandFilter.FAIL -> fail += count
                GradeBandFilter.LOW -> low += count
                GradeBandFilter.MID -> mid += count
                GradeBandFilter.HIGH -> high += count
                null -> Unit
            }
        }

        val denom = total.toFloat()
        return listOf(
            GradeBandSummaryItem(GradeBandFilter.FAIL, fail, (fail * 100f) / denom),
            GradeBandSummaryItem(GradeBandFilter.LOW, low, (low * 100f) / denom),
            GradeBandSummaryItem(GradeBandFilter.MID, mid, (mid * 100f) / denom),
            GradeBandSummaryItem(GradeBandFilter.HIGH, high, (high * 100f) / denom),
        )
    }

    /**
     * Maps a course mean (0..100) onto a normalized `[0.06, 0.94]` horizontal position across
     * the 10-bucket LTR histogram (`0-55`, `56-59`, `60-64`, ..., `95+`).
     */
    fun meanMarkerFraction(mean: Double): Float {
        val clamped = mean.coerceIn(0.0, 100.0)
        val (bucketIdx, lo, hi) = when {
            clamped <= 55.0 -> Triple(0, 0.0, 55.0)
            clamped <= 59.0 -> Triple(1, 56.0, 59.0)
            clamped <= 64.0 -> Triple(2, 60.0, 64.0)
            clamped <= 69.0 -> Triple(3, 65.0, 69.0)
            clamped <= 74.0 -> Triple(4, 70.0, 74.0)
            clamped <= 79.0 -> Triple(5, 75.0, 79.0)
            clamped <= 84.0 -> Triple(6, 80.0, 84.0)
            clamped <= 89.0 -> Triple(7, 85.0, 89.0)
            clamped <= 94.0 -> Triple(8, 90.0, 94.0)
            else -> Triple(9, 95.0, 100.0)
        }
        val span = (hi - lo + 1.0).coerceAtLeast(1.0)
        val withinBucket = ((clamped - lo) / span).coerceIn(0.0, 1.0)
        return ((bucketIdx + withinBucket) / 10.0).toFloat().coerceIn(0.06f, 0.94f)
    }

    /**
     * Percentage of examinees scoring in [selectedBucketIndex] or any higher bucket.
     */
    fun computeTopCumulativePercent(
        buckets: List<GradeDistributionBucket>,
        selectedBucketIndex: Int,
        totalExaminees: Int = 0,
    ): Double? {
        if (selectedBucketIndex !in buckets.indices) return null
        val bucketTotal = buckets.sumOf { it.count.coerceAtLeast(0) }
        val total = if (bucketTotal > 0) bucketTotal else totalExaminees
        if (total <= 0) return null
        val atOrAbove = buckets.drop(selectedBucketIndex).sumOf { it.count.coerceAtLeast(0) }
        return (atOrAbove * 100.0) / total.toDouble()
    }
}
