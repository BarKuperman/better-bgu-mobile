package com.betterbgu.app.feature.player

import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import kotlin.math.roundToInt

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

data class PaneRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

data class PlayerTranscriptLayoutBounds(
    val video: PaneRect,
    val divider: PaneRect?,
    val transcript: PaneRect?,
)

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
     * Computes exact non-overlapping pixel bounds for the video pane, optional divider, and
     * optional transcript panel inside a single stable parent container (avoiding `AndroidView`
     * reparenting when toggling the transcript open/closed or rotating).
     */
    fun computePaneBounds(
        totalWidthPx: Int,
        totalHeightPx: Int,
        showTranscript: Boolean,
        panelMode: TranscriptPanelMode,
        dividerPx: Int,
        tabletPanelWidthPx: Int,
    ): PlayerTranscriptLayoutBounds {
        val safeW = totalWidthPx.coerceAtLeast(0)
        val safeH = totalHeightPx.coerceAtLeast(0)
        if (!showTranscript) {
            return PlayerTranscriptLayoutBounds(
                video = PaneRect(0, 0, safeW, safeH),
                divider = null,
                transcript = null,
            )
        }
        return when (panelMode) {
            TranscriptPanelMode.BOTTOM_SHEET -> {
                val videoH = ((safeW * 9f) / 16f).roundToInt().coerceIn(0, safeH)
                val transcriptH = (safeH - videoH).coerceAtLeast(0)
                PlayerTranscriptLayoutBounds(
                    video = PaneRect(0, 0, safeW, videoH),
                    divider = null,
                    transcript = PaneRect(0, videoH, safeW, transcriptH),
                )
            }

            TranscriptPanelMode.COMPACT_SIDE_DRAWER -> {
                val safeDivider = dividerPx.coerceIn(0, safeW)
                val availableW = (safeW - safeDivider).coerceAtLeast(0)
                val videoW = (availableW * COMPACT_VIDEO_WEIGHT).roundToInt().coerceIn(0, availableW)
                val transcriptW = (availableW - videoW).coerceAtLeast(0)
                PlayerTranscriptLayoutBounds(
                    video = PaneRect(0, 0, videoW, safeH),
                    divider = PaneRect(videoW, 0, safeDivider, safeH),
                    transcript = PaneRect(videoW + safeDivider, 0, transcriptW, safeH),
                )
            }

            TranscriptPanelMode.EXPANDED_SIDE_PANEL -> {
                val safeDivider = dividerPx.coerceIn(0, safeW)
                val availableW = (safeW - safeDivider).coerceAtLeast(0)
                val maxPanelW = availableW / 2
                val panelW = tabletPanelWidthPx.coerceIn(0, maxPanelW)
                val videoW = (availableW - panelW).coerceAtLeast(0)
                PlayerTranscriptLayoutBounds(
                    video = PaneRect(0, 0, videoW, safeH),
                    divider = PaneRect(videoW, 0, safeDivider, safeH),
                    transcript = PaneRect(videoW + safeDivider, 0, panelW, safeH),
                )
            }
        }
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
