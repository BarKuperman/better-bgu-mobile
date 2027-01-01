package com.betterbgu.app.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptLayoutRulesTest {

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
