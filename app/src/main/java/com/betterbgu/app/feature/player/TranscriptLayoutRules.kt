package com.betterbgu.app.feature.player

import com.betterbgu.app.ui.theme.AdaptiveLayoutRules

/**
 * Adaptive layout mode for the in-player searchable transcript panel.
 *
 * - [BOTTOM_SHEET]: Phone portrait — video stays pinned in 16:9 at top, transcript fills below.
 * - [COMPACT_SIDE_DRAWER]: Phone / medium landscape — 40% docked side panel beside 60% video.
 * - [EXPANDED_SIDE_PANEL]: Tablet (`>= 840dp`) — docked 360dp side panel beside dual-stream video.
 */
enum class TranscriptPanelMode {
    BOTTOM_SHEET,
    COMPACT_SIDE_DRAWER,
    EXPANDED_SIDE_PANEL,
}

/**
 * Pure-JVM layout & scrubber-marker rules for the searchable transcript experience.
 */
object TranscriptLayoutRules {
    const val TABLET_PANEL_WIDTH_DP = 360
    const val COMPACT_DRAWER_WEIGHT = 0.40f
    const val COMPACT_VIDEO_WEIGHT = 0.60f

    fun resolvePanelMode(widthDp: Int, heightDp: Int): TranscriptPanelMode = when {
        widthDp >= AdaptiveLayoutRules.EXPANDED_MIN_WIDTH_DP -> TranscriptPanelMode.EXPANDED_SIDE_PANEL
        widthDp > heightDp -> TranscriptPanelMode.COMPACT_SIDE_DRAWER
        else -> TranscriptPanelMode.BOTTOM_SHEET
    }

    /**
     * Converts matching cue timestamps into deduplicated, clamped `[0f, 1f]` timeline fractions
     * for rendering orange hit markers along the player scrubber bar.
     */
    fun computeTimelineMatchFractions(
        matchTimestampsMs: List<Long>,
        durationMs: Long,
        maxMarkers: Int = 80,
    ): List<Float> {
        if (durationMs <= 0L || matchTimestampsMs.isEmpty()) return emptyList()
        val result = ArrayList<Float>(minOf(matchTimestampsMs.size, maxMarkers))
        var lastFraction = -1f
        val minSpacing = 0.008f
        for (ts in matchTimestampsMs) {
            val fraction = (ts.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            if (lastFraction < 0f || (fraction - lastFraction) >= minSpacing) {
                result.add(fraction)
                lastFraction = fraction
                if (result.size >= maxMarkers) break
            }
        }
        return result
    }
}
