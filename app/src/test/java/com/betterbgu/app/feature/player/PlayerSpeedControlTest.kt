package com.betterbgu.app.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSpeedControlTest {

    @Test
    fun `nextCycledSpeed cycles through 1_0 to 2_0 and wraps cleanly`() {
        assertEquals(1.25f, PlayerSpeedPresets.nextCycledSpeed(1.0f), 0.001f)
        assertEquals(1.5f, PlayerSpeedPresets.nextCycledSpeed(1.25f), 0.001f)
        assertEquals(1.75f, PlayerSpeedPresets.nextCycledSpeed(1.5f), 0.001f)
        assertEquals(2.0f, PlayerSpeedPresets.nextCycledSpeed(1.75f), 0.001f)
        assertEquals(1.0f, PlayerSpeedPresets.nextCycledSpeed(2.0f), 0.001f)
    }

    @Test
    fun `nextCycledSpeed jumps from custom speeds to next higher preset or wraps`() {
        assertEquals(1.0f, PlayerSpeedPresets.nextCycledSpeed(0.75f), 0.001f)
        assertEquals(1.25f, PlayerSpeedPresets.nextCycledSpeed(1.10f), 0.001f)
        assertEquals(1.75f, PlayerSpeedPresets.nextCycledSpeed(1.60f), 0.001f)
        assertEquals(1.0f, PlayerSpeedPresets.nextCycledSpeed(2.50f), 0.001f)
    }

    @Test
    fun `stepSpeed steps by 0_05 and clamps within 0_5 to 3_0`() {
        assertEquals(1.05f, PlayerSpeedPresets.stepSpeed(1.0f, 0.05f), 0.001f)
        assertEquals(0.95f, PlayerSpeedPresets.stepSpeed(1.0f, -0.05f), 0.001f)
        assertEquals(0.5f, PlayerSpeedPresets.stepSpeed(0.5f, -0.05f), 0.001f)
        assertEquals(3.0f, PlayerSpeedPresets.stepSpeed(3.0f, 0.05f), 0.001f)
    }

    @Test
    fun `formatSpeedLabel formats integer and fractional speeds cleanly`() {
        assertEquals("1.0×", formatSpeedLabel(1.0f))
        assertEquals("1.25×", formatSpeedLabel(1.25f))
        assertEquals("1.5×", formatSpeedLabel(1.5f))
        assertEquals("2.0×", formatSpeedLabel(2.0f))
    }
}
