package com.betterbgu.app.core.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactorTest {

    @Test
    fun `redacts query tokens, passwords, sesskeys, cookies, and JSON tokens`() {
        val raw = """
            POST /webservice/rest/server.php?wstoken=deadbeef123456&password=mySecret99&sesskey=Ab12Cd34Ef
            Cookie: MoodleSession=sess_xyz_987; other=ok
            Body: {"token":"tok_super_secret","privatetoken":"priv_secret","error":"invalidtoken"}
        """.trimIndent()

        val redacted = LogRedactor.redact(raw, maxLength = 1000)

        assertFalse(redacted.contains("deadbeef123456"))
        assertFalse(redacted.contains("mySecret99"))
        assertFalse(redacted.contains("Ab12Cd34Ef"))
        assertFalse(redacted.contains("sess_xyz_987"))
        assertFalse(redacted.contains("tok_super_secret"))
        assertFalse(redacted.contains("priv_secret"))
        assertTrue(redacted.contains("wstoken=[REDACTED]"))
        assertTrue(redacted.contains("MoodleSession=[REDACTED]"))
        assertTrue(redacted.contains(""""token":"[REDACTED]""""))
        assertTrue(redacted.contains("other=ok"))
        assertTrue(redacted.contains("invalidtoken"))
    }
}
