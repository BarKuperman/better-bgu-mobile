package com.betterbgu.app.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptLayoutRulesTest {

    @Test
    fun computePaneBounds_returnsFullScreenWhenClosedAndNonOverlappingPanesWhenOpen() {
        // Landscape closed -> video fills 100% of container
        val closed = TranscriptLayoutRules.computePaneBounds(
            totalWidthPx = 2400,
            totalHeightPx = 1080,
            showTranscript = false,
            panelMode = TranscriptPanelMode.COMPACT_SIDE_DRAWER,
            dividerPx = 3,
            tabletPanelWidthPx = 1080,
        )
        assertEquals(PaneRect(0, 0, 2400, 1080), closed.video)
        assertNull(closed.divider)
        assertNull(closed.transcript)

        // Landscape phone side drawer -> 60% video + divider + 40% transcript
        val landscapeCompact = TranscriptLayoutRules.computePaneBounds(
            totalWidthPx = 2403,
            totalHeightPx = 1080,
            showTranscript = true,
            panelMode = TranscriptPanelMode.COMPACT_SIDE_DRAWER,
            dividerPx = 3,
            tabletPanelWidthPx = 1080,
        )
        assertEquals(PaneRect(0, 0, 1440, 1080), landscapeCompact.video)
        assertEquals(PaneRect(1440, 0, 3, 1080), landscapeCompact.divider)
        assertEquals(PaneRect(1443, 0, 960, 1080), landscapeCompact.transcript)

        // Tablet / wide landscape side panel -> fixed panel capped at <= 50% width
        val expanded = TranscriptLayoutRules.computePaneBounds(
            totalWidthPx = 2563,
            totalHeightPx = 1600,
            showTranscript = true,
            panelMode = TranscriptPanelMode.EXPANDED_SIDE_PANEL,
            dividerPx = 3,
            tabletPanelWidthPx = 720,
        )
        assertEquals(PaneRect(0, 0, 1840, 1600), expanded.video)
        assertEquals(PaneRect(1840, 0, 3, 1600), expanded.divider)
        assertEquals(PaneRect(1843, 0, 720, 1600), expanded.transcript)

        // Portrait bottom sheet -> 16:9 video on top, transcript fills remainder
        val portrait = TranscriptLayoutRules.computePaneBounds(
            totalWidthPx = 1080,
            totalHeightPx = 2400,
            showTranscript = true,
            panelMode = TranscriptPanelMode.BOTTOM_SHEET,
            dividerPx = 3,
            tabletPanelWidthPx = 720,
        )
        assertEquals(PaneRect(0, 0, 1080, 608), portrait.video)
        assertNull(portrait.divider)
        assertNotNull(portrait.transcript)
        assertEquals(PaneRect(0, 608, 1080, 1792), portrait.transcript)
    }

    @Test
    fun resolvePanelMode_adaptsAcrossPhonePortraitPhoneLandscapeAndTablet() {
        // Phone portrait
        assertEquals(
            TranscriptPanelMode.BOTTOM_SHEET,
            TranscriptLayoutRules.resolvePanelMode(widthDp = 411, heightDp = 915),
        )
        // Medium portrait (foldable/small tablet portrait < 840dp)
        assertEquals(
            TranscriptPanelMode.BOTTOM_SHEET,
            TranscriptLayoutRules.resolvePanelMode(widthDp = 700, heightDp = 1024),
        )
        // Phone landscape (< 840dp wide)
        assertEquals(
            TranscriptPanelMode.COMPACT_SIDE_DRAWER,
            TranscriptLayoutRules.resolvePanelMode(widthDp = 800, heightDp = 390),
        )
        // Expanded tablet landscape (>= 840dp)
        assertEquals(
            TranscriptPanelMode.EXPANDED_SIDE_PANEL,
            TranscriptLayoutRules.resolvePanelMode(widthDp = 1280, heightDp = 800),
        )
        // Expanded tablet portrait (>= 840dp)
        assertEquals(
            TranscriptPanelMode.EXPANDED_SIDE_PANEL,
            TranscriptLayoutRules.resolvePanelMode(widthDp = 840, heightDp = 1180),
        )
    }

    @Test
    fun computeTimelineMatchFractions_clampsDeduplicatesAndCapsMarkers() {
        assertTrue(TranscriptLayoutRules.computeTimelineMatchFractions(emptyList(), 100_000L).isEmpty())
        assertTrue(TranscriptLayoutRules.computeTimelineMatchFractions(listOf(5_000L), 0L).isEmpty())

        val fractions = TranscriptLayoutRules.computeTimelineMatchFractions(
            matchTimestampsMs = listOf(10_000L, 10_200L, 50_000L, 120_000L),
            durationMs = 100_000L,
        )
        // 10_000 and 10_200 collapse into one tick; 120_000 clamps to 1f
        assertEquals(3, fractions.size)
        assertEquals(0.10f, fractions[0], 0.001f)
        assertEquals(0.50f, fractions[1], 0.001f)
        assertEquals(1.0f, fractions[2], 0.001f)
    }
}
