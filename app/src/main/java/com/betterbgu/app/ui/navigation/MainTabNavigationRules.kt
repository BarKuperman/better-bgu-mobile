package com.betterbgu.app.ui.navigation

/**
 * Top-level navigation destinations in fixed shell order.
 */
enum class MainTab(val label: String) {
    COURSES("Courses"),
    DEADLINES("Deadlines"),
    SAVED("Saved"),
    SETTINGS("Settings"),
}

/**
 * Pure-JVM navigation rules for the 4-tab main shell.
 */
object MainTabNavigationRules {

    /**
     * When pressing Back from a non-home root tab (Deadlines, Saved, Settings), return to
     * [MainTab.COURSES] before exiting the app. Returns `null` when already on [MainTab.COURSES]
     * so the system handles exit normally.
     */
    fun backTargetFromRootTab(current: MainTab): MainTab? =
        if (current == MainTab.COURSES) null else MainTab.COURSES
}
