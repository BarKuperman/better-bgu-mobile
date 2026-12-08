package com.betterbgu.app.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class AppMotionTest {

    @Test
    fun travelDp_usesShorterDistanceOnTabletsThanPhones() {
        assertEquals(32.dp, AppMotion.travelDp(isTablet = true))
        assertEquals(48.dp, AppMotion.travelDp(isTablet = false))
    }
}
