package com.betterbgu.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainTabNavigationRulesTest {

    @Test
    fun mainTabsAreInFixedOrder() {
        assertEquals(
            listOf(MainTab.COURSES, MainTab.CALENDAR, MainTab.SAVED, MainTab.MORE),
            MainTab.entries,
        )
        assertEquals("Calendar", MainTab.CALENDAR.label)
    }

    @Test
    fun backFromNonHomeRootTabReturnsToCourses() {
        assertNull(MainTabNavigationRules.backTargetFromRootTab(MainTab.COURSES))
        assertEquals(MainTab.COURSES, MainTabNavigationRules.backTargetFromRootTab(MainTab.CALENDAR))
        assertEquals(MainTab.COURSES, MainTabNavigationRules.backTargetFromRootTab(MainTab.SAVED))
        assertEquals(MainTab.COURSES, MainTabNavigationRules.backTargetFromRootTab(MainTab.MORE))
    }
}
