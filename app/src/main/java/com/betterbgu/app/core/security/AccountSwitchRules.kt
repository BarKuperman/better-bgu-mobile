package com.betterbgu.app.core.security

/**
 * Pure-JVM rules determining whether a newly authenticated username represents
 * a different BGU account than the owner of cached local data on this device.
 */
object AccountSwitchRules {

    fun normalizeUsername(username: String?): String? =
        username?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /**
     * Returns `true` only when local data is known to belong to [previousOwnerUsername]
     * and [incomingUsername] refers to a different account (case-insensitive, trimmed).
     */
    fun requiresLocalDataCleanup(
        previousOwnerUsername: String?,
        incomingUsername: String?,
    ): Boolean {
        val previous = normalizeUsername(previousOwnerUsername) ?: return false
        val incoming = normalizeUsername(incomingUsername) ?: return false
        return previous != incoming
    }
}
