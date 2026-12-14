package com.betterbgu.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainTabNavigationRulesTest {

    @Test
    fun mainTabsAreInFixedOrder() {
        assertEquals(
            listOf(MainTab.COURSES, MainTab.DEADLINES, MainTab.SAVED, MainTab.SETTINGS),
            MainTab.entries,
        )
    }

    @Test
    fun backFromNonHomeRootTabReturnsToCourses() {
        assertNull(MainTabNavigationRules.backTargetFromRootTab(MainTab.COURSES))
        assertEquals(MainTab.COURSES, MainTabNavigationRules.backTargetFromRootTab(MainTab.DEADLINES))
        assertEquals(MainTab.COURSES, MainTabNavigationRules.backTargetFromRootTab(MainTab.SAVED))
        assertEquals(MainTab.COURSES, MainTabNavigationRules.backTargetFromRootTab(MainTab.SETTINGS))
    }
}
