package com.betterbgu.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class UnreadBadgeTest {
    @Test fun countUsesAtMostThreeCharacters() {
        assertEquals(listOf(null, "1", "19", "99", "99+"), listOf(0, 1, 19, 99, 100).map(::unreadBadgeLabel))
    }
}
