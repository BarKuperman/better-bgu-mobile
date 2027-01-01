package com.betterbgu.app.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerGestureRulesTest {

    @Test
    fun verticalDrag_activatesOnlyNearLeftAndRightEdges() {
        // Landscape phone: 800dp x 390dp (1px = 1dp for test)
        // Edge width = min(800 * 0.20 = 160, 120) = 120
        val width = 800f
        val height = 390f
        val maxEdge = 120f
        val maxGuard = 32f

        // Left edge -> BRIGHTNESS
        assertEquals(
            VerticalHudKind.BRIGHTNESS,
            PlayerGestureRules.resolveVerticalDragHudKind(40f, 195f, width, height, maxEdge, maxGuard),
        )
        assertEquals(
            VerticalHudKind.BRIGHTNESS,
            PlayerGestureRules.resolveVerticalDragHudKind(120f, 195f, width, height, maxEdge, maxGuard),
        )

        // Center area -> ignored
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(121f, 195f, width, height, maxEdge, maxGuard),
        )
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(400f, 195f, width, height, maxEdge, maxGuard),
        )
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(679f, 195f, width, height, maxEdge, maxGuard),
        )

        // Right edge -> VOLUME
        assertEquals(
            VerticalHudKind.VOLUME,
            PlayerGestureRules.resolveVerticalDragHudKind(680f, 195f, width, height, maxEdge, maxGuard),
        )
        assertEquals(
            VerticalHudKind.VOLUME,
            PlayerGestureRules.resolveVerticalDragHudKind(780f, 195f, width, height, maxEdge, maxGuard),
        )
    }

    @Test
    fun verticalDrag_usesProportionalEdgeOnCompactPortraitAndRespectsTopBottomGuard() {
        // Portrait phone: 400 x 800 -> edge width = min(400 * 0.20 = 80, 120) = 80
        // Vertical guard = min(800 * 0.10 = 80, 32) = 32
        val width = 400f
        val height = 800f
        val maxEdge = 120f
        val maxGuard = 32f

        assertEquals(
            VerticalHudKind.BRIGHTNESS,
            PlayerGestureRules.resolveVerticalDragHudKind(75f, 400f, width, height, maxEdge, maxGuard),
        )
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(85f, 400f, width, height, maxEdge, maxGuard),
        )
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(315f, 400f, width, height, maxEdge, maxGuard),
        )
        assertEquals(
            VerticalHudKind.VOLUME,
            PlayerGestureRules.resolveVerticalDragHudKind(325f, 400f, width, height, maxEdge, maxGuard),
        )

        // Top and bottom guard bands prevent accidental triggers from system swipe gestures
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(20f, 10f, width, height, maxEdge, maxGuard),
        )
        assertNull(
            PlayerGestureRules.resolveVerticalDragHudKind(380f, 790f, width, height, maxEdge, maxGuard),
        )
    }

    @Test
    fun seekRippleState_preservesNonZeroDisplayedDeltaWhileFadingOut() {
        val initial = SeekRippleState()

        // First right double-tap -> +10s
        val tap1 = initial.onDoubleTap(side = 1)
        assertEquals(1, tap1.activeSide)
        assertEquals(10, tap1.rightDisplayedSeconds)

        // Rapid second right double-tap -> +20s
        val tap2 = tap1.onDoubleTap(side = 1)
        assertEquals(1, tap2.activeSide)
        assertEquals(20, tap2.rightDisplayedSeconds)

        // Timeout hides indicator WITHOUT resetting displayed seconds to 0
        val hidden = tap2.onHide()
        assertEquals(0, hidden.activeSide)
        assertEquals(20, hidden.rightDisplayedSeconds)

        // Fresh right double-tap after hide starts cleanly at +10s again
        val tap3 = hidden.onDoubleTap(side = 1)
        assertEquals(1, tap3.activeSide)
        assertEquals(10, tap3.rightDisplayedSeconds)

        // Switching directly to left double-tap preserves right displayed value during right fade-out
        val leftTap = tap3.onDoubleTap(side = -1)
        assertEquals(-1, leftTap.activeSide)
        assertEquals(-10, leftTap.leftDisplayedSeconds)
        assertEquals(10, leftTap.rightDisplayedSeconds)

        val leftHidden = leftTap.onHide()
        assertEquals(0, leftHidden.activeSide)
        assertEquals(-10, leftHidden.leftDisplayedSeconds)
    }
}
