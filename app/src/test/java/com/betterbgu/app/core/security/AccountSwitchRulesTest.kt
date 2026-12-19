package com.betterbgu.app.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSwitchRulesTest {

    @Test
    fun `normalizeUsername trims whitespace and lowercases`() {
        assertEquals("student1", AccountSwitchRules.normalizeUsername("  Student1  "))
        assertNull(AccountSwitchRules.normalizeUsername("   "))
        assertNull(AccountSwitchRules.normalizeUsername(null))
    }

    @Test
    fun `same account with different casing or whitespace does not require local cleanup`() {
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup("student1", "student1"))
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup("Student1", "  student1 "))
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup("  USERA ", "usera"))
    }

    @Test
    fun `different username requires local cleanup`() {
        assertTrue(AccountSwitchRules.requiresLocalDataCleanup("student1", "student2"))
        assertTrue(AccountSwitchRules.requiresLocalDataCleanup("Alice", "Bob"))
    }

    @Test
    fun `missing or blank previous owner or incoming username does not trigger cleanup`() {
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup(null, "student1"))
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup("   ", "student1"))
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup("student1", null))
        assertFalse(AccountSwitchRules.requiresLocalDataCleanup("student1", "  "))
    }
}
