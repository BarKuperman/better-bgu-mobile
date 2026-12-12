package com.betterbgu.app.core.repository

import com.betterbgu.app.core.network.IncompleteDeadlineResponse
import org.junit.Assert.assertThrows
import org.junit.Test

class DeadlineSyncTest {
    @Test
    fun htmlFallbackMustCoverAllCachedModulesBeforeReplacement() {
        val cached = listOf(17L, 24L)
        assertThrows(IncompleteDeadlineResponse::class.java) { requireHtmlCoverage(cached, emptyList()) }
        assertThrows(IncompleteDeadlineResponse::class.java) { requireHtmlCoverage(cached, listOf(17L, 63L)) }
        assertThrows(IncompleteDeadlineResponse::class.java) { requireHtmlCoverage(cached, listOf(17L, 24L, 24L)) }
        assertThrows(IncompleteDeadlineResponse::class.java) { requireHtmlCoverage(listOf(0L), listOf(0L)) }
    }

    @Test
    fun htmlFallbackCanDiscoverNewModulesAndReorderExistingOnes() {
        requireHtmlCoverage(emptyList(), listOf(17L))
        requireHtmlCoverage(listOf(17L, 24L), listOf(24L, 63L, 17L))
    }
}
